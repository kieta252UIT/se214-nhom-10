import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { describe, it } from "node:test";
import {
  clearStoredActiveDepositIdIfMatches,
  DepositSessionSyncGuard,
  isRecoveryUsableForSession,
  isSafeCheckoutUrl,
  readStoredActiveDepositId,
  resolveDepositSubmission,
  ServerClockTracker,
  shouldPromoteHistoryDepositToActive,
  writeStoredActiveDepositId,
} from "../src/utils/walletDepositState.ts";
import {
  buildPendingComplaintByTxId,
  canResubmitComplaint,
  reconcilePendingComplaintMapWithObserved,
} from "../src/utils/complaintResubmitState.ts";
import {
  computeFileSha256Hex,
  ContentHashedUploadKeyStore,
} from "../src/utils/fileContentHash.ts";

function createMemoryStorage() {
  const data = new Map();
  return {
    getItem(key) {
      return data.has(key) ? (data.get(key) ?? null) : null;
    },
    setItem(key, value) {
      data.set(key, value);
    },
    removeItem(key) {
      data.delete(key);
    },
  };
}

describe("PR #61 — WalletDepositSection: chống phản hồi cũ, giờ server, lịch sử & bảo mật URL", () => {
  it("P1: phản hồi da_huy đến muộn của phiên A không ghi đè phiên mới B và không xóa ID của B khỏi storage", async () => {
    const storage = createMemoryStorage();
    const userId = "user-01";
    const guard = new DepositSessionSyncGuard(userId);

    guard.switchToSession("dep-A");
    writeStoredActiveDepositId(userId, "dep-A", storage);

    let resolveGetA;
    const getAPromise = new Promise((resolve) => {
      resolveGetA = resolve;
    });

    const tokenA = guard.beginSync("dep-A");
    assert.ok(tokenA, "phải tạo được token sync cho phiên A");

    let activeDepositState = { id: "dep-A", trangThai: "cho_thanh_toan" };

    const syncAFlow = getAPromise.then((lateStatus) => {
      if (!guard.canApplySync(tokenA)) {
        return "ignored_stale";
      }
      activeDepositState = { id: "dep-A", trangThai: lateStatus };
      clearStoredActiveDepositIdIfMatches(tokenA.userId, "dep-A", storage);
      return "applied";
    });

    guard.beginCreate();
    assert.equal(tokenA.controller.signal.aborted, true);
    assert.equal(guard.beginSync("dep-A"), null);

    guard.switchToSession("dep-B");
    activeDepositState = { id: "dep-B", trangThai: "cho_thanh_toan" };
    writeStoredActiveDepositId(userId, "dep-B", storage);

    resolveGetA("da_huy");
    const syncAResult = await syncAFlow;

    assert.equal(syncAResult, "ignored_stale");
    assert.equal(activeDepositState.id, "dep-B");
    assert.equal(activeDepositState.trangThai, "cho_thanh_toan");
    assert.equal(readStoredActiveDepositId(userId, storage), "dep-B");
    assert.equal(
      clearStoredActiveDepositIdIfMatches(userId, "dep-A", storage),
      false
    );
    assert.equal(readStoredActiveDepositId(userId, storage), "dep-B");

    const tokenB = guard.beginSync("dep-B");
    assert.ok(tokenB);
    assert.equal(guard.canApplySync(tokenB), true);
    guard.finishSync(tokenB);
  });

  it("P1: đổi tài khoản giữa chừng phải hủy và chặn phản hồi cũ của tài khoản trước", () => {
    const guard = new DepositSessionSyncGuard("user-A");
    guard.switchToSession("dep-A");
    const tokenA = guard.beginSync("dep-A");
    assert.ok(tokenA);

    assert.equal(guard.setUserId("user-B"), true);
    assert.equal(tokenA.controller.signal.aborted, true);
    assert.equal(guard.canApplySync(tokenA), false);
    assert.equal(guard.getActiveDepositId(), null);
  });

  it("P2: nạp lại cùng số tiền 100.000 sau khi phiên A thiếu link đã hết hạn phải dùng khóa mới, còn retry chưa rõ kết quả giữ khóa cũ", () => {
    let seq = 0;
    const nextKey = () => `dep-key-${++seq}`;
    const nowMs = Date.parse("2026-12-15T08:10:00Z");

    const expiredSessionA = {
      id: "dep-A",
      trangThai: "cho_thanh_toan",
      urlThanhToan: null,
      hanThanhToan: "2026-12-15T08:05:00Z",
    };
    const oldRecoveryA = {
      depositId: "dep-A",
      key: "key-of-expired-A",
      soTienVnd: 100_000,
      urlQuayLaiHienThi: "https://localhost/vi-tien",
      hanThanhToan: expiredSessionA.hanThanhToan,
    };

    assert.equal(
      isRecoveryUsableForSession(oldRecoveryA, expiredSessionA, nowMs),
      false
    );
    assert.equal(
      resolveDepositSubmission({
        mode: { kind: "recover_missing_link" },
        unresolvedIntent: null,
        missingLinkRecovery: oldRecoveryA,
        activeDeposit: expiredSessionA,
        generateKey: nextKey,
        nowMs,
      }),
      null
    );

    const createdB = resolveDepositSubmission({
      mode: {
        kind: "create_new",
        soTienVnd: 100_000,
        urlQuayLaiHienThi: "https://localhost/vi-tien",
      },
      unresolvedIntent: null,
      missingLinkRecovery: oldRecoveryA,
      activeDeposit: expiredSessionA,
      generateKey: nextKey,
      nowMs,
    });
    assert.ok(createdB);
    assert.notEqual(createdB.key, "key-of-expired-A");
    assert.equal(createdB.reusedOldKey, false);

    const activeMissingLinkSession = {
      id: "dep-C",
      trangThai: "cho_thanh_toan",
      urlThanhToan: null,
      hanThanhToan: "2026-12-15T08:14:00Z",
    };
    const recoveryC = {
      depositId: "dep-C",
      key: "key-of-active-C",
      soTienVnd: 100_000,
      urlQuayLaiHienThi: "https://localhost/vi-tien",
      hanThanhToan: activeMissingLinkSession.hanThanhToan,
    };
    const recoveredC = resolveDepositSubmission({
      mode: { kind: "recover_missing_link" },
      unresolvedIntent: null,
      missingLinkRecovery: recoveryC,
      activeDeposit: activeMissingLinkSession,
      generateKey: nextKey,
      nowMs,
    });
    assert.ok(recoveredC);
    assert.equal(recoveredC.key, "key-of-active-C");
    assert.equal(recoveredC.reusedOldKey, true);

    const unresolved = {
      key: "key-unresolved-post",
      soTienVnd: 100_000,
      urlQuayLaiHienThi: "https://localhost/vi-tien",
      createdAtMs: nowMs - 2_000,
    };
    const retried = resolveDepositSubmission({
      mode: { kind: "retry_unresolved" },
      unresolvedIntent: unresolved,
      missingLinkRecovery: null,
      activeDeposit: null,
      generateKey: nextKey,
      nowMs,
    });
    assert.ok(retried);
    assert.equal(retried.key, "key-unresolved-post");
    assert.equal(retried.reusedOldKey, true);
  });

  it("Review Khoa Phạm #2: đồng hồ máy người dùng chạy nhanh hơn server 10 phút vẫn đếm đúng 05:00 theo giờ server", () => {
    const serverNowIso = "2026-12-15T08:00:00Z";
    const hanThanhToanIso = "2026-12-15T08:05:00Z";
    const serverNowMs = Date.parse(serverNowIso);
    // Máy người dùng chạy nhanh hơn server 10 phút (tức đã vượt quá hanThanhToan nếu dùng Date.now() thô)
    const fastClientNowMs = serverNowMs + 10 * 60 * 1000;

    // Nhánh 1: đồng bộ từ header HTTP Date
    const trackerFromHeader = new ServerClockTracker();
    trackerFromHeader.updateFromResponse({
      dateHeader: "Tue, 15 Dec 2026 08:00:00 GMT",
      clientNowMs: fastClientNowMs,
    });
    assert.equal(
      trackerFromHeader.getRemainingSeconds(hanThanhToanIso, fastClientNowMs),
      300
    );
    assert.equal(
      trackerFromHeader.isExpired(hanThanhToanIso, fastClientNowMs),
      false
    );

    // Nhánh 2: fallback sang taoLuc khi HTTP 201 không có header Date
    const trackerFromCreated = new ServerClockTracker();
    trackerFromCreated.updateFromResponse({
      dateHeader: null,
      taoLuc: serverNowIso,
      isNewlyCreated: true,
      clientNowMs: fastClientNowMs,
    });
    assert.equal(
      trackerFromCreated.getRemainingSeconds(hanThanhToanIso, fastClientNowMs),
      300
    );
    assert.equal(
      trackerFromCreated.isExpired(hanThanhToanIso, fastClientNowMs),
      false
    );
  });

  it("Review Khoa Phạm #4: bấm Kiểm tra đơn cũ ở lịch sử không ghi đè phiên cho_thanh_toan còn hạn đang mở", () => {
    const serverNowMs = Date.parse("2026-12-15T08:01:00Z");
    const livePendingB = {
      id: "dep-B",
      trangThai: "cho_thanh_toan",
      hanThanhToan: "2026-12-15T08:05:00Z",
    };
    const oldSuccessA = {
      id: "dep-A",
      trangThai: "thanh_cong",
      hanThanhToan: "2026-12-15T07:05:00Z",
    };
    const otherPendingC = {
      id: "dep-C",
      trangThai: "cho_thanh_toan",
      hanThanhToan: "2026-12-15T08:04:00Z",
    };

    // Đang có phiên B chờ thanh toán -> kiểm tra đơn cũ A hay đơn khác C đều KHÔNG ghi đè B
    assert.equal(
      shouldPromoteHistoryDepositToActive({
        currentActive: livePendingB,
        inspected: oldSuccessA,
        serverNowMs,
      }),
      false
    );
    assert.equal(
      shouldPromoteHistoryDepositToActive({
        currentActive: livePendingB,
        inspected: otherPendingC,
        serverNowMs,
      }),
      false
    );

    // Kiểm tra chính phiên B đang mở -> đồng bộ cập nhật B
    assert.equal(
      shouldPromoteHistoryDepositToActive({
        currentActive: livePendingB,
        inspected: { ...livePendingB, trangThai: "thanh_cong" },
        serverNowMs,
      }),
      true
    );

    // Không có phiên chờ nào đang mở -> kiểm tra đơn cũ thanh_cong vẫn không đẩy lên khung tạo mới
    assert.equal(
      shouldPromoteHistoryDepositToActive({
        currentActive: null,
        inspected: oldSuccessA,
        serverNowMs,
      }),
      false
    );

    // Không có phiên chờ nào đang mở -> kiểm tra đơn đang cho_thanh_toan C thì đưa lên theo dõi
    assert.equal(
      shouldPromoteHistoryDepositToActive({
        currentActive: null,
        inspected: otherPendingC,
        serverNowMs,
      }),
      true
    );
  });

  it("Review Khoa Phạm (nhỏ): isSafeCheckoutUrl chặn //host, http:, javascript: và chỉ nhận /path hoặc https:", () => {
    assert.equal(isSafeCheckoutUrl("/mock-pay/session-1"), true);
    assert.equal(isSafeCheckoutUrl("https://checkout.example.com/pay/1"), true);
    assert.equal(isSafeCheckoutUrl("//evil.example/phish"), false);
    assert.equal(isSafeCheckoutUrl("/\\evil.example/phish"), false);
    assert.equal(isSafeCheckoutUrl("http://insecure.example/pay"), false);
    assert.equal(isSafeCheckoutUrl("javascript:alert(1)"), false);
    assert.equal(isSafeCheckoutUrl(""), false);
    assert.equal(isSafeCheckoutUrl(null), false);
  });

  it("Review Khoa Phạm #1: manage-property.css định nghĩa đầy đủ .mp-modal-backdrop (position: fixed), .wp-loading-inline và .wp-deposit-form", () => {
    const css = readFileSync(
      new URL("../src/pages/user/manage-property.css", import.meta.url),
      "utf8"
    );
    assert.match(css, /\.mp-modal-backdrop\s*\{[^}]*position:\s*fixed/s);
    assert.match(css, /\.wp-loading-inline\s*\{/);
    assert.match(css, /\.wp-deposit-form\s*\{/);
  });

  it("P2 (vòng 2 #1): GET chậm 6 giây không bị nhịp poll 5 giây hay visibilitychange+focus hủy ngang; nhận thanh_cong và làm mới số dư", async (t) => {
    t.mock.timers.enable({ apis: ["setTimeout", "setInterval"] });
    const guard = new DepositSessionSyncGuard("user-01");
    guard.switchToSession("dep-A");

    let apiCallCount = 0;
    let abortedCount = 0;
    let balanceRefreshCount = 0;
    let latestStatus = "cho_thanh_toan";

    const syncOnce = () => {
      const token = guard.beginSync("dep-A");
      if (!token) return null;
      apiCallCount += 1;
      token.controller.signal.addEventListener("abort", () => {
        abortedCount += 1;
      });

      return new Promise((resolve) => {
        setTimeout(() => {
          if (guard.canApplySync(token)) {
            latestStatus = "thanh_cong";
            balanceRefreshCount += 1;
            guard.completeSync(token, "dep-A");
          } else {
            guard.finishSync(token);
          }
          resolve(latestStatus);
        }, 6_000);
      });
    };

    // t = 0: bắt đầu GET chậm 6 giây
    const firstPromise = syncOnce();
    assert.ok(firstPromise);
    assert.equal(guard.isSyncInFlight("dep-A"), true);

    // Lên lịch polling 5 giây/lần giống WalletPage
    const pollId = setInterval(() => {
      void syncOnce();
    }, 5_000);

    // t = 3s: người dùng quay lại tab -> visibilitychange và focus bắn liên tiếp
    t.mock.timers.tick(3_000);
    assert.equal(syncOnce(), null);
    assert.equal(syncOnce(), null);
    assert.equal(abortedCount, 0);

    // t = 5s: nhịp setInterval 5 giây bắn trong khi GET đầu (6s) vẫn đang chờ
    t.mock.timers.tick(2_000);
    assert.equal(apiCallCount, 1, "không gọi chồng hay hủy ngang GET cùng phiên");
    assert.equal(abortedCount, 0);

    // t = 6s: GET đầu hoàn tất và trả thanh_cong -> số dư được làm mới đúng 1 lần
    t.mock.timers.tick(1_000);
    await firstPromise;
    clearInterval(pollId);

    assert.equal(latestStatus, "thanh_cong");
    assert.equal(balanceRefreshCount, 1);
    assert.equal(abortedCount, 0);
    assert.equal(guard.isSyncInFlight("dep-A"), false);
  });

  it("P2 (vòng 2 #2a): phản hồi Kiểm tra từ lịch sử KHÔNG được chen ngang hoặc hạ cờ creating khi đang POST tạo phiên mới B", () => {
    const storage = createMemoryStorage();
    const userId = "user-01";
    const guard = new DepositSessionSyncGuard(userId);
    const serverNowMs = Date.parse("2026-12-15T08:01:00Z");

    // Bắt đầu POST tạo phiên mới B -> guard đặt creating = true
    guard.beginCreate();
    assert.equal(guard.isCreatingSession(), true);

    const historyPendingC = {
      id: "dep-C",
      trangThai: "cho_thanh_toan",
      hanThanhToan: "2026-12-15T08:04:00Z",
    };

    const promote = shouldPromoteHistoryDepositToActive({
      currentActive: null,
      inspected: historyPendingC,
      serverNowMs,
      isCreatingSession: guard.isCreatingSession(),
    });
    assert.equal(promote, false);
    assert.equal(guard.isCreatingSession(), true);
    assert.equal(readStoredActiveDepositId(userId, storage), null);
  });

  it("P2 (vòng 2 #2b): bấm Kiểm tra đơn cho_thanh_toan đã quá hạn 10 phút ở lịch sử KHÔNG đẩy lên activeDeposit", () => {
    const serverNowMs = Date.parse("2026-12-15T08:15:00Z");
    const expiredPendingOld = {
      id: "dep-old-expired",
      trangThai: "cho_thanh_toan",
      hanThanhToan: "2026-12-15T08:05:00Z",
    };
    const stillValidPending = {
      id: "dep-valid",
      trangThai: "cho_thanh_toan",
      hanThanhToan: "2026-12-15T08:18:00Z",
    };

    assert.equal(
      shouldPromoteHistoryDepositToActive({
        currentActive: null,
        inspected: expiredPendingOld,
        serverNowMs,
      }),
      false
    );
    assert.equal(
      shouldPromoteHistoryDepositToActive({
        currentActive: null,
        inspected: stillValidPending,
        serverNowMs,
      }),
      true
    );
  });

  it("P2 (vòng 2 #3): sau khi QTV chuyển phiếu từ cho_giai_quyet sang da_tu_choi và bấm Làm mới, canResubmitComplaint chuyển sang true", () => {
    const pendingBefore = buildPendingComplaintByTxId([
      { id: "cmp-1", giaoDichGocId: "tx-1", trangThai: "cho_giai_quyet" },
    ]);
    const pendingSetBefore = new Set(Object.keys(pendingBefore));

    assert.equal(
      canResubmitComplaint(
        { trangThai: "cho_giai_quyet", giaoDichGocId: "tx-1" },
        pendingSetBefore
      ),
      false
    );

    // QTV đã từ chối cmp-1; khi bấm Làm mới tab Khiếu nại -> danh sách trả cmp-1 ở trạng thái da_tu_choi
    const resolvedItem = {
      id: "cmp-1",
      giaoDichGocId: "tx-1",
      trangThai: "da_tu_choi",
    };
    const reconciled = reconcilePendingComplaintMapWithObserved(pendingBefore, [
      resolvedItem,
    ]);
    assert.equal(reconciled.changed, true);
    assert.equal(reconciled.needsServerRefresh, true);

    const pendingSetAfter = new Set(Object.keys(reconciled.nextMap));
    assert.equal(canResubmitComplaint(resolvedItem, pendingSetAfter), true);

    // Trường hợp biên: nếu giao dịch tx-1 đang có phiếu mới hơn cmp-2 chờ xử lý,
    // nhìn thấy phiếu cũ cmp-1 (da_tu_choi) KHÔNG được gỡ khóa tx-1
    const withNewerPending = buildPendingComplaintByTxId([
      { id: "cmp-2", giaoDichGocId: "tx-1", trangThai: "cho_giai_quyet" },
    ]);
    const kept = reconcilePendingComplaintMapWithObserved(withNewerPending, [
      resolvedItem,
    ]);
    assert.equal(kept.changed, false);
    assert.equal(kept.needsServerRefresh, false);
    assert.equal(
      canResubmitComplaint(resolvedItem, new Set(Object.keys(kept.nextMap))),
      false
    );
  });
});

describe("PR #61 — ComplaintSubmitModal: Idempotency-Key ảnh theo SHA-256 nội dung (TS3-016)", () => {
  it("P2: hai tệp trùng tên, kích thước và lastModified nhưng khác byte nhận hai khóa khác nhau; gửi lại đúng tệp dùng lại cùng khóa", async () => {
    let seq = 0;
    const store = new ContentHashedUploadKeyStore(() => `cimg-key-${++seq}`);

    const sameModified = 1_700_000_000_000;
    const bytes1 = new Uint8Array([
      0xff, 0xd8, 0xff, 0xe0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 0xff, 0xd9,
    ]);
    const bytes2 = new Uint8Array([
      0xff, 0xd8, 0xff, 0xe0, 9, 8, 7, 6, 5, 4, 3, 2, 1, 11, 0xff, 0xd9,
    ]);

    const fileFolderA = new File([bytes1], "bang-chung.jpg", {
      type: "image/jpeg",
      lastModified: sameModified,
    });
    const fileFolderB = new File([bytes2], "bang-chung.jpg", {
      type: "image/jpeg",
      lastModified: sameModified,
    });

    assert.equal(fileFolderA.name, fileFolderB.name);
    assert.equal(fileFolderA.size, fileFolderB.size);
    assert.equal(fileFolderA.lastModified, fileFolderB.lastModified);

    const resA = await store.resolveKeyForFile(fileFolderA);
    const resB = await store.resolveKeyForFile(fileFolderB);

    assert.notEqual(resA.contentHash, resB.contentHash);
    assert.notEqual(resA.idempotencyKey, resB.idempotencyKey);

    const serverByKey = new Map();
    const mockServerUpload = async (file, key) => {
      const sha256 = await computeFileSha256Hex(file);
      const existing = serverByKey.get(key);
      if (existing) {
        if (existing.sha256 !== sha256) {
          throw new Error("409 XUNG_DOT_MA_Y_DINH");
        }
        return { status: 200, id: existing.id };
      }
      const created = { id: `img-${serverByKey.size + 1}`, sha256 };
      serverByKey.set(key, created);
      return { status: 201, id: created.id };
    };

    const upA = await mockServerUpload(fileFolderA, resA.idempotencyKey);
    const upB = await mockServerUpload(fileFolderB, resB.idempotencyKey);
    assert.equal(upA.status, 201);
    assert.equal(upB.status, 201);
    assert.notEqual(upA.id, upB.id);

    const fileFolderARetry = new File(
      [new Uint8Array(bytes1)],
      "bang-chung-copy.jpg",
      {
        type: "image/jpeg",
        lastModified: sameModified + 5_000,
      }
    );
    const retryA = await store.resolveKeyForFile(fileFolderARetry);
    assert.equal(retryA.contentHash, resA.contentHash);
    assert.equal(retryA.idempotencyKey, resA.idempotencyKey);
    assert.equal(retryA.reused, true);

    const replayA = await mockServerUpload(
      fileFolderARetry,
      retryA.idempotencyKey
    );
    assert.equal(replayA.status, 200);
    assert.equal(replayA.id, upA.id);
  });
});
