import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  clearStoredActiveDepositIdIfMatches,
  DepositSessionSyncGuard,
  isRecoveryUsableForSession,
  readStoredActiveDepositId,
  resolveDepositSubmission,
  writeStoredActiveDepositId,
  type MissingLinkRecovery,
  type StorageLike,
  type UnresolvedDepositIntent,
} from "../src/utils/walletDepositState.ts";
import {
  computeFileSha256Hex,
  ContentHashedUploadKeyStore,
} from "../src/utils/fileContentHash.ts";

function createMemoryStorage(): StorageLike {
  const data = new Map<string, string>();
  return {
    getItem(key: string): string | null {
      return data.has(key) ? (data.get(key) ?? null) : null;
    },
    setItem(key: string, value: string): void {
      data.set(key, value);
    },
    removeItem(key: string): void {
      data.delete(key);
    },
  };
}

describe("PR #61 — WalletDepositSection: chống phản hồi cũ & tách khóa tạo mới/khôi phục", () => {
  it("P1: phản hồi da_huy đến muộn của phiên A không ghi đè phiên mới B và không xóa ID của B khỏi storage", async () => {
    const storage = createMemoryStorage();
    const userId = "user-01";
    const guard = new DepositSessionSyncGuard(userId);

    // 1. Phiên A đang hoạt động và hết hạn -> bắt đầu một lượt GET A đang bay (in-flight)
    guard.switchToSession("dep-A");
    writeStoredActiveDepositId(userId, "dep-A", storage);

    let resolveGetA!: (status: "da_huy") => void;
    const getAPromise = new Promise<"da_huy">((resolve) => {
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

    // 2. Trong lúc GET A chưa về, người dùng tạo phiên mới B
    guard.beginCreate();
    assert.equal(
      tokenA.controller.signal.aborted,
      true,
      "phải hủy (abort) yêu cầu GET cũ của A ngay khi tạo B"
    );
    // Polling nền cho A trong lúc POST B đang chạy cũng phải bị chặn
    assert.equal(guard.beginSync("dep-A"), null);

    // POST B thành công -> chuyển sang theo dõi B và lưu B vào sessionStorage
    guard.switchToSession("dep-B");
    activeDepositState = { id: "dep-B", trangThai: "cho_thanh_toan" };
    writeStoredActiveDepositId(userId, "dep-B", storage);

    // 3. Phản hồi muộn `da_huy` của A về sau khi B đã được lưu
    resolveGetA("da_huy");
    const syncAResult = await syncAFlow;

    assert.equal(syncAResult, "ignored_stale");
    assert.equal(activeDepositState.id, "dep-B", "UI phải tiếp tục giữ phiên B");
    assert.equal(activeDepositState.trangThai, "cho_thanh_toan");
    assert.equal(
      readStoredActiveDepositId(userId, storage),
      "dep-B",
      "sessionStorage vẫn phải giữ ID của B để khôi phục khi quay lại từ cổng"
    );

    // Kể cả nếu hàm clear được gọi nhầm với dep-A, nó tuyệt đối không xóa dep-B
    assert.equal(
      clearStoredActiveDepositIdIfMatches(userId, "dep-A", storage),
      false
    );
    assert.equal(readStoredActiveDepositId(userId, storage), "dep-B");

    // 4. B vẫn tiếp tục polling bình thường
    const tokenB = guard.beginSync("dep-B");
    assert.ok(tokenB, "phiên B vẫn phải bắt đầu được lượt polling mới");
    assert.equal(guard.canApplySync(tokenB), true);
    guard.finishSync(tokenB);
  });

  it("P1: đổi tài khoản giữa chừng phải hủy và chặn phản hồi cũ của tài khoản trước", () => {
    const guard = new DepositSessionSyncGuard("user-A");
    guard.switchToSession("dep-A");
    const tokenA = guard.beginSync("dep-A");
    assert.ok(tokenA);

    const switched = guard.setUserId("user-B");
    assert.equal(switched, true);
    assert.equal(tokenA.controller.signal.aborted, true);
    assert.equal(guard.canApplySync(tokenA), false);
    assert.equal(guard.getActiveDepositId(), null);
  });

  it("P2: nạp lại cùng số tiền 100.000 sau khi phiên A thiếu link đã hết hạn phải dùng khóa mới, còn retry chưa rõ kết quả giữ khóa cũ", () => {
    let seq = 0;
    const nextKey = () => `dep-key-${++seq}`;
    const nowMs = Date.parse("2026-12-15T08:10:00Z");

    // Nhánh 1: Phiên A (100.000 đ) không có urlThanhToan và ĐÃ HẾT HẠN
    const expiredSessionA = {
      id: "dep-A",
      trangThai: "cho_thanh_toan" as const,
      urlThanhToan: null,
      hanThanhToan: "2026-12-15T08:05:00Z",
    };
    const oldRecoveryA: MissingLinkRecovery = {
      depositId: "dep-A",
      key: "key-of-expired-A",
      soTienVnd: 100_000,
      urlQuayLaiHienThi: "https://localhost/vi-tien",
      hanThanhToan: expiredSessionA.hanThanhToan,
    };

    // Khôi phục link của A bị từ chối vì A đã hết hạn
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

    // Bấm tạo mới 100.000 đ từ form -> PHẢI sinh khóa MỚI, không phát lại key-of-expired-A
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
    assert.equal(createdB.soTienVnd, 100_000);

    // Nhánh 2: Phiên còn hạn thiếu link -> thao tác khôi phục liên kết giữ đúng khóa cũ
    const activeMissingLinkSession = {
      id: "dep-C",
      trangThai: "cho_thanh_toan" as const,
      urlThanhToan: null,
      hanThanhToan: "2026-12-15T08:14:00Z",
    };
    const recoveryC: MissingLinkRecovery = {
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

    // Nhánh 3: POST lỗi mạng chưa rõ kết quả -> retry giữ đúng khóa cũ
    const unresolved: UnresolvedDepositIntent = {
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
    assert.equal(retried.soTienVnd, 100_000);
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

    // Hai tệp từ hai thư mục khác nhau: cùng name, cùng size (16 byte), cùng lastModified nhưng khác byte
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

    assert.notEqual(
      resA.contentHash,
      resB.contentHash,
      "SHA-256 của hai ảnh khác nội dung byte phải khác nhau"
    );
    assert.notEqual(
      resA.idempotencyKey,
      resB.idempotencyKey,
      "Hai ảnh khác nội dung không được dùng chung Idempotency-Key"
    );
    assert.equal(resA.reused, false);
    assert.equal(resB.reused, false);

    // Giả lập máy chủ kiểm tra SHA-256 theo TS3-016
    const serverByKey = new Map<string, { id: string; sha256: string }>();
    const mockServerUpload = async (file: File, key: string) => {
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

    // Gửi lại đúng tệp A (cùng nội dung byte) -> dùng lại đúng khóa cũ và nhận 200 replay trả về cùng ID ảnh
    const fileFolderARetry = new File([new Uint8Array(bytes1)], "bang-chung-copy.jpg", {
      type: "image/jpeg",
      lastModified: sameModified + 5_000,
    });
    const retryA = await store.resolveKeyForFile(fileFolderARetry);
    assert.equal(retryA.contentHash, resA.contentHash);
    assert.equal(retryA.idempotencyKey, resA.idempotencyKey);
    assert.equal(retryA.reused, true);

    const replayA = await mockServerUpload(fileFolderARetry, retryA.idempotencyKey);
    assert.equal(replayA.status, 200);
    assert.equal(replayA.id, upA.id);
  });
});
