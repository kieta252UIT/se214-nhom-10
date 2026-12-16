import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  buildValidatedDecisionPayload,
  canChangeComplaintSelection,
  canSubmitDecisionDraft,
  createEmptyDecisionDraft,
  reconcileSelectionAndDraft,
  resolveComplaintDetailViewState,
  shouldApplyDebouncedSearch,
} from "../src/utils/adminComplaintDraft.ts";
import {
  clearPendingWalletAdjustIntent,
  clearPendingWalletAdjustIntentIfKeyMatches,
  executePersistentWalletAdjustment,
  listPendingWalletAdjustIntents,
  mapWalletAdjustError,
  MAX_WALLET_ADJUST_VND,
  readPendingWalletAdjustIntent,
  savePendingWalletAdjustIntent,
  validateWalletAdjustAmount,
  walletAdjustPendingStorageKey,
} from "../src/utils/adminWalletAdjustIntent.ts";

function createMemoryStorage() {
  const data = new Map();
  return {
    get length() {
      return data.size;
    },
    key(index) {
      return Array.from(data.keys())[index] ?? null;
    },
    getItem(key) {
      return data.has(key) ? (data.get(key) ?? null) : null;
    },
    setItem(key, value) {
      data.set(key, value);
    },
    removeItem(key) {
      data.delete(key);
    },
    clear() {
      data.clear();
    },
  };
}

function createMockWalletServer(initialBalance = 500_000, adminId = "admin-01") {
  let balance = initialBalance;
  const ledger = [];
  const idemStore = new Map();

  return {
    get balance() {
      return balance;
    },
    get ledger() {
      return ledger;
    },
    commit(targetAccountId, body, idempotencyKey) {
      const idemComposite = `${adminId}:${idempotencyKey}`;
      const existing = idemStore.get(idemComposite);
      if (existing) {
        return existing;
      }
      const before = balance;
      const after =
        body.chieuBienDong === "cong"
          ? before + body.soTienVnd
          : before - body.soTienVnd;
      balance = after;

      const committed = {
        giaoDichId: `tx-${ledger.length + 1}`,
        viId: "vi-01",
        taiKhoanId: targetAccountId,
        chieuBienDong: body.chieuBienDong,
        soTienVnd: body.soTienVnd,
        soDuTruocVnd: before,
        soDuSauVnd: after,
        lyDo: body.lyDo,
        laBuThietHai: Boolean(body.laBuThietHai),
        giaoDichGocId: body.laBuThietHai ? body.giaoDichGocId : null,
        nguoiThucHienId: adminId,
        thoiDiemGhiNhan: "2026-12-15T08:15:00Z",
      };
      ledger.push(committed);
      idemStore.set(idemComposite, committed);
      return committed;
    },
  };
}

describe("PR #62 — ComplaintResolutionPage: đặt lại bản nháp khi phân trang/lọc/tìm kiếm & chặn gửi nhầm phiếu", () => {
  const draftingA = {
    complaintId: "complaint-A",
    decisionMode: "da_chap_thuan",
    refundAmountInput: "100000",
    decisionReason: "refund A theo biên bản xác minh",
    decisionError: null,
  };

  it("P1: phân trang làm phiếu A biến mất -> tự chọn B và xóa sạch số tiền + lý do của A", () => {
    const res = reconcileSelectionAndDraft({
      currentSelectedId: "complaint-A",
      currentDraft: draftingA,
      nextItems: [{ id: "complaint-B" }, { id: "complaint-C" }],
    });

    assert.equal(res.selectionChanged, true);
    assert.equal(res.nextSelectedId, "complaint-B");
    assert.equal(res.nextDraft.complaintId, "complaint-B");
    assert.equal(res.nextDraft.refundAmountInput, "");
    assert.equal(res.nextDraft.decisionReason, "");
  });

  it("P1: đổi bộ lọc trạng thái làm phiếu A biến mất (hoặc rỗng) -> xóa sạch bản nháp", () => {
    const filteredOther = reconcileSelectionAndDraft({
      currentSelectedId: "complaint-A",
      currentDraft: draftingA,
      nextItems: [{ id: "complaint-D" }],
    });
    assert.equal(filteredOther.nextSelectedId, "complaint-D");
    assert.equal(filteredOther.nextDraft.complaintId, "complaint-D");
    assert.equal(filteredOther.nextDraft.refundAmountInput, "");
    assert.equal(filteredOther.nextDraft.decisionReason, "");

    const filteredEmpty = reconcileSelectionAndDraft({
      currentSelectedId: "complaint-A",
      currentDraft: draftingA,
      nextItems: [],
    });
    assert.equal(filteredEmpty.nextSelectedId, null);
    assert.equal(filteredEmpty.nextDraft.complaintId, null);
    assert.equal(filteredEmpty.nextDraft.refundAmountInput, "");
    assert.equal(filteredEmpty.nextDraft.decisionReason, "");
  });

  it("P1: tìm kiếm từ khóa trả về phiếu khác -> xóa sạch bản nháp của A", () => {
    const searched = reconcileSelectionAndDraft({
      currentSelectedId: "complaint-A",
      currentDraft: draftingA,
      nextItems: [{ id: "complaint-E" }],
    });

    assert.equal(searched.selectionChanged, true);
    assert.equal(searched.nextSelectedId, "complaint-E");
    assert.equal(searched.nextDraft.complaintId, "complaint-E");
    assert.equal(searched.nextDraft.refundAmountInput, "");
    assert.equal(searched.nextDraft.decisionReason, "");
  });

  it("P1: chặn cứng gửi quyết định nếu ID bản nháp (A) khác ID chi tiết (B) kể cả khi B đủ hạn mức", () => {
    const detailB = {
      id: "complaint-B",
      trangThai: "cho_giai_quyet",
      phanThietHaiChuaBuVnd: 500_000,
    };

    const guard = canSubmitDecisionDraft({
      selectedId: "complaint-B",
      detail: detailB,
      draft: draftingA,
    });
    assert.equal(guard.ok, false);

    const built = buildValidatedDecisionPayload({
      selectedId: "complaint-B",
      detail: detailB,
      draft: draftingA,
    });
    assert.equal(built.ok, false);

    const draftB = {
      ...createEmptyDecisionDraft("complaint-B"),
      refundAmountInput: "150000",
      decisionReason: "Bồi hoàn hợp lệ cho phiếu B",
    };
    const validB = buildValidatedDecisionPayload({
      selectedId: "complaint-B",
      detail: detailB,
      draft: draftB,
    });
    assert.equal(validB.ok, true);
    if (validB.ok) {
      assert.equal(validB.complaintId, "complaint-B");
      assert.equal(validB.body.quyetDinh, "da_chap_thuan");
      assert.equal(validB.body.soTienBuVnd, 150_000);
    }
  });

  it("P1 (vòng 3 #1): khi gọi API chi tiết lỗi (detail=null, detailLoading=false, detailError!=null) phải hiển thị nhánh error thay vì kẹt loading", () => {
    assert.equal(
      resolveComplaintDetailViewState({
        selectedId: null,
        detail: null,
        detailLoading: false,
        detailError: null,
      }),
      "empty"
    );

    assert.equal(
      resolveComplaintDetailViewState({
        selectedId: "complaint-A",
        detail: null,
        detailLoading: true,
        detailError: null,
      }),
      "loading"
    );

    // Nhánh lỗi: API trả 404/403/500/mạng -> detail=null, detailLoading=false, detailError có thông điệp
    assert.equal(
      resolveComplaintDetailViewState({
        selectedId: "complaint-A",
        detail: null,
        detailLoading: false,
        detailError: "Không tìm thấy phiếu khiếu nại (404).",
      }),
      "error"
    );

    // Chưa kịp tải chi tiết phiếu mới (detail vẫn là phiếu cũ hoặc null, chưa có lỗi) -> loading
    assert.equal(
      resolveComplaintDetailViewState({
        selectedId: "complaint-B",
        detail: { id: "complaint-A" },
        detailLoading: false,
        detailError: null,
      }),
      "loading"
    );

    // Khớp đúng phiếu đang chọn -> ready
    assert.equal(
      resolveComplaintDetailViewState({
        selectedId: "complaint-B",
        detail: { id: "complaint-B" },
        detailLoading: false,
        detailError: null,
      }),
      "ready"
    );
  });

  it("P2 (vòng 3 #3): chặn đổi phiếu khi đang gửi quyết định và không reset trang khi từ khóa sau trim không đổi", () => {
    assert.equal(
      canChangeComplaintSelection({
        submitting: true,
        currentSelectedId: "complaint-A",
        nextComplaintId: "complaint-B",
      }),
      false
    );
    assert.equal(
      canChangeComplaintSelection({
        submitting: false,
        currentSelectedId: "complaint-A",
        nextComplaintId: "complaint-B",
      }),
      true
    );
    assert.equal(
      canChangeComplaintSelection({
        submitting: false,
        currentSelectedId: "complaint-A",
        nextComplaintId: "complaint-A",
      }),
      false
    );

    // Gõ hoặc xóa khoảng trắng đầu/cuối khi từ khóa sau trim không đổi -> không kích hoạt reset page
    assert.equal(shouldApplyDebouncedSearch("  khieu-nai  ", "khieu-nai"), false);
    assert.equal(shouldApplyDebouncedSearch("   ", ""), false);
    assert.equal(shouldApplyDebouncedSearch("khieu-nai-moi", "khieu-nai"), true);
  });
});

describe("PR #62 — DieuChinhViModal: lưu bền khóa ngoài modal, an toàn storage và chống phản hồi cũ xóa/ghi đè", () => {
  it("P1 (vòng 1): mất phản hồi sau commit -> đóng modal -> mở lại -> retry gửi đúng khóa cũ và chỉ ghi đúng 1 bút toán", async () => {
    const storage = createMemoryStorage();
    const adminId = "admin-01";
    const accountId = "user-wallet-01";
    let keySeq = 0;
    const generateKey = () => `adj-key-${++keySeq}`;

    const server = createMockWalletServer(500_000, adminId);
    let dropNextResponseAfterCommit = true;

    const mockAdjustApi = async (targetAccountId, body, idempotencyKey) => {
      const committed = server.commit(targetAccountId, body, idempotencyKey);
      if (dropNextResponseAfterCommit) {
        dropNextResponseAfterCommit = false;
        throw { message: "Network Error (mất phản hồi sau commit)" };
      }
      return committed;
    };

    const requestBody = {
      chieuBienDong: "cong",
      soTienVnd: 100_000,
      lyDo: "Cộng điều chỉnh đối soát phiên 15/12",
      laBuThietHai: false,
    };

    // 1. Mở modal lần 1 -> gửi +100.000 -> server commit xong bị rớt phản hồi
    const firstAttempt = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      accountEmail: "khach@example.com",
      accountName: "Khách A",
      displayedPending: null,
      buildNewBody: () => requestBody,
      generateKey,
      submitApi: mockAdjustApi,
      storage,
    });

    assert.equal(firstAttempt.status, "failed");
    assert.ok(firstAttempt.retainedPending);
    assert.equal(server.ledger.length, 1);
    assert.equal(server.balance, 600_000);

    // 2. Đóng modal -> storage vẫn còn nguyên khóa + payload
    const persistedAfterClose = readPendingWalletAdjustIntent(
      adminId,
      accountId,
      storage
    );
    assert.ok(persistedAfterClose);
    assert.equal(persistedAfterClose.key, firstAttempt.keyUsed);
    assert.equal(persistedAfterClose.body.soTienVnd, 100_000);
    assert.equal(persistedAfterClose.body.lyDo, requestBody.lyDo);

    assert.equal(
      readPendingWalletAdjustIntent("admin-02", accountId, storage),
      null
    );
    assert.equal(listPendingWalletAdjustIntents(adminId, storage).length, 1);

    // 3. Mở lại modal (khôi phục persistedAfterClose vào pendingReq) -> bấm Gửi lại -> giữ đúng khóa cũ
    let buildNewBodyCalledOnRetry = false;
    const retryAttempt = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      accountEmail: "khach@example.com",
      accountName: "Khách A",
      displayedPending: persistedAfterClose,
      buildNewBody: () => {
        buildNewBodyCalledOnRetry = true;
        return requestBody;
      },
      generateKey,
      submitApi: mockAdjustApi,
      storage,
    });

    assert.equal(buildNewBodyCalledOnRetry, false);
    assert.equal(retryAttempt.status, "succeeded");
    assert.equal(retryAttempt.superseded, false);
    assert.equal(retryAttempt.keyUsed, firstAttempt.keyUsed);
    assert.equal(server.ledger.length, 1);
    assert.equal(server.balance, 600_000);
    assert.equal(retryAttempt.result.giaoDichId, "tx-1");

    // 4. Ý định cũ đã được dọn sạch -> lệnh mới sau đó dùng khóa mới
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage),
      null
    );

    const nextNewAttempt = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: null,
      buildNewBody: () => ({
        chieuBienDong: "cong",
        soTienVnd: 50_000,
        lyDo: "Điều chỉnh đợt mới sau khi đã đối soát",
        laBuThietHai: false,
      }),
      generateKey,
      submitApi: mockAdjustApi,
      storage,
    });
    assert.equal(nextNewAttempt.status, "succeeded");
    assert.notEqual(nextNewAttempt.keyUsed, firstAttempt.keyUsed);
    assert.equal(server.ledger.length, 2);
    assert.equal(server.balance, 650_000);
  });

  it("P1 (vòng 1): lỗi 409 SO_DU_KHONG_DU ở lần đầu giải phóng khóa; chủ động bỏ ý định xóa đúng khóa", async () => {
    const storage = createMemoryStorage();
    let keySeq = 0;

    const reject409 = await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-02",
      displayedPending: null,
      buildNewBody: () => ({
        chieuBienDong: "tru",
        soTienVnd: 999_999,
        lyDo: "Thử trừ vượt số dư ví",
        laBuThietHai: false,
      }),
      generateKey: () => `k-${++keySeq}`,
      submitApi: async () => {
        throw { status: 409, code: "SO_DU_KHONG_DU", message: "Số dư không đủ" };
      },
      storage,
    });
    assert.equal(reject409.status, "failed");
    assert.equal(reject409.retainedPending, null);
    assert.equal(
      readPendingWalletAdjustIntent("admin-01", "user-02", storage),
      null
    );

    const timedOut = await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-02",
      displayedPending: null,
      buildNewBody: () => ({
        chieuBienDong: "cong",
        soTienVnd: 20_000,
        lyDo: "Điều chỉnh chờ đối soát",
        laBuThietHai: false,
      }),
      generateKey: () => `k-${++keySeq}`,
      submitApi: async () => {
        throw { message: "Timeout" };
      },
      storage,
    });
    assert.equal(timedOut.status, "failed");
    assert.ok(timedOut.retainedPending);
    assert.equal(
      clearPendingWalletAdjustIntentIfKeyMatches(
        "admin-01",
        "user-02",
        "wrong-key",
        storage
      ),
      false
    );
    assert.ok(readPendingWalletAdjustIntent("admin-01", "user-02", storage));

    assert.equal(
      clearPendingWalletAdjustIntentIfKeyMatches(
        "admin-01",
        "user-02",
        timedOut.keyUsed,
        storage
      ),
      true
    );
    assert.equal(
      readPendingWalletAdjustIntent("admin-01", "user-02", storage),
      null
    );
  });

  it("P1 (vòng 2 #1a): storage bị chặn (null hoặc SecurityError) -> chặn gửi lệnh mới, 0 gọi API và báo lỗi rõ ràng", async () => {
    const server = createMockWalletServer(500_000, "admin-01");
    let apiCalls = 0;
    const submitApi = async (accountId, body, key) => {
      apiCalls += 1;
      return server.commit(accountId, body, key);
    };
    const body = {
      chieuBienDong: "cong",
      soTienVnd: 100_000,
      lyDo: "Kiểm tra khi trình duyệt chặn sessionStorage",
      laBuThietHai: false,
    };

    // Trường hợp 1: storage = null (truy cập window.sessionStorage bị chặn)
    const blockedNull = await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-blocked-1",
      displayedPending: null,
      buildNewBody: () => body,
      generateKey: () => "k-blocked-1",
      submitApi,
      storage: null,
    });
    assert.equal(blockedNull.status, "blocked_storage");
    assert.equal(blockedNull.reason, "storage_unavailable");
    assert.equal(blockedNull.retainedPending, null);
    assert.ok(blockedNull.message.length > 0);
    assert.equal(apiCalls, 0);

    // Trường hợp 2: storage ném SecurityError ở getItem/setItem/length
    const securityBlockedStorage = {
      get length() {
        throw Object.assign(new Error("Access denied"), {
          name: "SecurityError",
        });
      },
      key() {
        throw Object.assign(new Error("Access denied"), {
          name: "SecurityError",
        });
      },
      getItem() {
        throw Object.assign(new Error("Access denied"), {
          name: "SecurityError",
        });
      },
      setItem() {
        throw Object.assign(new Error("Access denied"), {
          name: "SecurityError",
        });
      },
      removeItem() {
        throw Object.assign(new Error("Access denied"), {
          name: "SecurityError",
        });
      },
    };

    // Đọc/liệt kê cũng phải an toàn không crash
    assert.equal(
      readPendingWalletAdjustIntent(
        "admin-01",
        "user-blocked-1",
        securityBlockedStorage
      ),
      null
    );
    assert.deepEqual(
      listPendingWalletAdjustIntents("admin-01", securityBlockedStorage),
      []
    );

    const blockedSec = await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-blocked-1",
      displayedPending: null,
      buildNewBody: () => body,
      generateKey: () => "k-blocked-2",
      submitApi,
      storage: securityBlockedStorage,
    });
    assert.equal(blockedSec.status, "blocked_storage");
    assert.equal(blockedSec.reason, "write_failed");
    assert.equal(blockedSec.retainedPending, null);
    assert.equal(apiCalls, 0);
    assert.equal(server.ledger.length, 0);
    assert.equal(server.balance, 500_000);
  });

  it("P1 (vòng 2 #1b): storage hết dung lượng (QuotaExceededError) -> chặn gửi lệnh mới, bấm gửi 2 lần vẫn 0 bút toán (không thể sinh K1/K2 cộng tiền lần hai)", async () => {
    const server = createMockWalletServer(500_000, "admin-01");
    let apiCalls = 0;
    let keySeq = 0;

    const fullStorage = {
      length: 0,
      key: () => null,
      getItem: () => null,
      setItem() {
        const err = new Error("Storage quota exceeded");
        err.name = "QuotaExceededError";
        err.code = 22;
        throw err;
      },
      removeItem() {},
    };

    const submitApi = async (accountId, body, key) => {
      apiCalls += 1;
      return server.commit(accountId, body, key);
    };
    const body = {
      chieuBienDong: "cong",
      soTienVnd: 100_000,
      lyDo: "Cộng 100k khi sessionStorage hết dung lượng",
      laBuThietHai: false,
    };

    const attempt1 = await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-quota-1",
      displayedPending: null,
      buildNewBody: () => body,
      generateKey: () => `K${++keySeq}`,
      submitApi,
      storage: fullStorage,
    });
    assert.equal(attempt1.status, "blocked_storage");
    assert.equal(attempt1.reason, "quota_exceeded");
    assert.equal(attempt1.retainedPending, null);

    const attempt2 = await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-quota-1",
      displayedPending: null,
      buildNewBody: () => body,
      generateKey: () => `K${++keySeq}`,
      submitApi,
      storage: fullStorage,
    });
    assert.equal(attempt2.status, "blocked_storage");
    assert.equal(attempt2.reason, "quota_exceeded");
    assert.equal(apiCalls, 0);
    assert.equal(server.ledger.length, 0);
    assert.equal(server.balance, 500_000);
  });

  it("P1 (vòng 2 #1c): mất bản ghi storage giữa hai lần gửi -> retry dùng chính yêu cầu đang hiển thị (K1), chặn sinh khóa mới và chỉ ghi 1 bút toán", async () => {
    const storage = createMemoryStorage();
    const adminId = "admin-01";
    const accountId = "user-lost-record";
    let keySeq = 0;
    let generateCalls = 0;
    const generateKey = () => {
      generateCalls += 1;
      return `K${++keySeq}`;
    };

    const server = createMockWalletServer(500_000, adminId);
    let dropFirstResponse = true;
    const keysSentToServer = [];

    const submitApi = async (targetAccountId, body, key) => {
      keysSentToServer.push(key);
      const committed = server.commit(targetAccountId, body, key);
      if (dropFirstResponse) {
        dropFirstResponse = false;
        throw { message: "Network Error sau khi commit" };
      }
      return committed;
    };

    const body = {
      chieuBienDong: "cong",
      soTienVnd: 100_000,
      lyDo: "Cộng 100k thử mất bản ghi storage giữa 2 lần gửi",
      laBuThietHai: false,
    };

    // Lần 1: lưu K1 thành công, server commit +100k rồi rớt phản hồi
    const attempt1 = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: null,
      buildNewBody: () => body,
      generateKey,
      submitApi,
      storage,
    });
    assert.equal(attempt1.status, "failed");
    assert.equal(attempt1.keyUsed, "K1");
    assert.ok(attempt1.retainedPending);
    assert.equal(server.balance, 600_000);
    assert.equal(server.ledger.length, 1);

    // Giữa hai lần gửi: bản ghi trong storage bị xóa mất (nhưng modal vẫn đang giữ pendingReq = K1)
    clearPendingWalletAdjustIntent(adminId, accountId, storage);
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage),
      null
    );

    // Lần 2 (bấm Gửi lại trên modal): phải dùng chính displayedPending (K1), KHÔNG sinh khóa mới
    let buildNewBodyCalled = false;
    const retry = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: attempt1.retainedPending,
      buildNewBody: () => {
        buildNewBodyCalled = true;
        return body;
      },
      generateKey,
      submitApi,
      storage,
    });

    assert.equal(buildNewBodyCalled, false);
    assert.equal(generateCalls, 1, "tuyệt đối không sinh khóa mới khi retry");
    assert.equal(retry.status, "succeeded");
    assert.equal(retry.keyUsed, "K1");
    assert.deepEqual(keysSentToServer, ["K1", "K1"]);
    assert.equal(server.ledger.length, 1);
    assert.equal(server.balance, 600_000);
  });

  it("P1 (vòng 2 #1d): storage bị đổi sang khóa khác trước khi retry -> chặn gửi lại, KHÔNG sinh khóa mới và giữ nguyên khóa mới trong storage", async () => {
    const storage = createMemoryStorage();
    const adminId = "admin-01";
    const accountId = "user-key-mismatch";
    let apiCalls = 0;
    let generateCalls = 0;

    const displayedOldA = {
      key: "K1",
      body: {
        chieuBienDong: "cong",
        soTienVnd: 50_000,
        lyDo: "Lệnh cũ A trên modal",
        laBuThietHai: false,
      },
      accountId,
      savedAt: "2026-12-15T08:00:00Z",
    };

    const newerInStorageB = {
      key: "K2",
      body: {
        chieuBienDong: "cong",
        soTienVnd: 100_000,
        lyDo: "Lệnh mới B đã ghi trong storage",
        laBuThietHai: false,
      },
      accountId,
      savedAt: "2026-12-15T08:05:00Z",
    };
    const saved = savePendingWalletAdjustIntent(
      adminId,
      newerInStorageB,
      storage
    );
    assert.equal(saved.ok, true);

    const outcome = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: displayedOldA,
      buildNewBody: () => displayedOldA.body,
      generateKey: () => {
        generateCalls += 1;
        return "K3";
      },
      submitApi: async () => {
        apiCalls += 1;
        throw new Error("Không được phép gọi API khi lệch khóa");
      },
      storage,
    });

    assert.equal(outcome.status, "blocked_storage");
    assert.equal(outcome.reason, "key_mismatch");
    assert.equal(outcome.retainedPending?.key, "K2");
    assert.equal(apiCalls, 0);
    assert.equal(generateCalls, 0);
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage)?.key,
      "K2"
    );
  });

  it("P1 (vòng 2 #2a): phản hồi THÀNH CÔNG về muộn của A (+50k, K1) không xóa khóa K2 của B (+100k); retry B giữ K2 và tổng sổ là 150k (không phải 250k)", async () => {
    const storage = createMemoryStorage();
    const adminId = "admin-01";
    const accountId = "user-race-success";
    let keySeq = 0;
    const generateKey = () => `K${++keySeq}`;
    const server = createMockWalletServer(0, adminId);

    const bodyA = {
      chieuBienDong: "cong",
      soTienVnd: 50_000,
      lyDo: "Lệnh A cộng 50.000đ",
      laBuThietHai: false,
    };
    const bodyB = {
      chieuBienDong: "cong",
      soTienVnd: 100_000,
      lyDo: "Lệnh B cộng 100.000đ",
      laBuThietHai: false,
    };

    // 1. Lệnh A1 (+50k, K1) commit trên server nhưng phản hồi bị treo (đến muộn)
    let resolveLateA1;
    let committedA1;
    const promiseA1 = executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: null,
      buildNewBody: () => bodyA,
      generateKey,
      submitApi: (targetAccountId, body, key) => {
        committedA1 = server.commit(targetAccountId, body, key);
        return new Promise((resolve) => {
          resolveLateA1 = () => resolve(committedA1);
        });
      },
      storage,
    });

    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage)?.key,
      "K1"
    );

    // 2. Admin chuyển trang, mở lại modal và retry A2 (cùng K1) -> thành công nhanh, dọn K1
    const pendingAFromStorage = readPendingWalletAdjustIntent(
      adminId,
      accountId,
      storage
    );
    const retryA2 = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: pendingAFromStorage,
      buildNewBody: () => bodyA,
      generateKey,
      submitApi: async (targetAccountId, body, key) =>
        server.commit(targetAccountId, body, key),
      storage,
    });
    assert.equal(retryA2.status, "succeeded");
    assert.equal(retryA2.keyUsed, "K1");
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage),
      null
    );
    assert.equal(server.balance, 50_000);
    assert.equal(server.ledger.length, 1);

    // 3. Admin tạo lệnh B (+100k, K2) -> server commit xong bị mất phản hồi -> storage giữ K2
    const attemptB1 = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: null,
      buildNewBody: () => bodyB,
      generateKey,
      submitApi: async (targetAccountId, body, key) => {
        server.commit(targetAccountId, body, key);
        throw { message: "Network Error sau khi commit B" };
      },
      storage,
    });
    assert.equal(attemptB1.status, "failed");
    assert.equal(attemptB1.keyUsed, "K2");
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage)?.key,
      "K2"
    );
    assert.equal(server.balance, 150_000);
    assert.equal(server.ledger.length, 2);

    // 4. Phản hồi THÀNH CÔNG ban đầu của A1 (K1) về muộn -> KHÔNG ĐƯỢC xóa K2 khỏi storage!
    resolveLateA1();
    const lateA1Outcome = await promiseA1;
    assert.equal(lateA1Outcome.status, "succeeded");
    assert.equal(lateA1Outcome.keyUsed, "K1");
    assert.equal(lateA1Outcome.superseded, true);

    const storedAfterLateA1 = readPendingWalletAdjustIntent(
      adminId,
      accountId,
      storage
    );
    assert.ok(storedAfterLateA1, "K2 của lệnh B phải còn nguyên trong storage");
    assert.equal(storedAfterLateA1.key, "K2");

    // 5. Mở lại modal và retry B (đọc K2 từ storage) -> dùng đúng K2 (không sinh K3), tổng sổ đúng 150k
    const retryB2 = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: storedAfterLateA1,
      buildNewBody: () => bodyB,
      generateKey,
      submitApi: async (targetAccountId, body, key) =>
        server.commit(targetAccountId, body, key),
      storage,
    });
    assert.equal(retryB2.status, "succeeded");
    assert.equal(retryB2.keyUsed, "K2");
    assert.equal(keySeq, 2, "tuyệt đối không sinh khóa K3");
    assert.equal(server.ledger.length, 2);
    assert.equal(server.balance, 150_000);
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage),
      null
    );
  });

  it("P1 (vòng 2 #2b): phản hồi LỖI về muộn của A (K1) không ghi đè K2 của B và không khôi phục K1 nếu bản ghi đã bị xóa", async () => {
    const storage = createMemoryStorage();
    const adminId = "admin-01";
    const accountId = "user-race-error";
    let keySeq = 0;
    const generateKey = () => `K${++keySeq}`;
    const server = createMockWalletServer(0, adminId);

    const bodyA = {
      chieuBienDong: "cong",
      soTienVnd: 50_000,
      lyDo: "Lệnh A cộng 50.000đ",
      laBuThietHai: false,
    };
    const bodyB = {
      chieuBienDong: "cong",
      soTienVnd: 100_000,
      lyDo: "Lệnh B cộng 100.000đ",
      laBuThietHai: false,
    };

    // --- Kịch bản 1: A1 về lỗi muộn trong lúc B (K2) đang chờ trong storage ---
    let rejectLateA1;
    const promiseA1 = executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: null,
      buildNewBody: () => bodyA,
      generateKey,
      submitApi: (targetAccountId, body, key) => {
        server.commit(targetAccountId, body, key);
        return new Promise((_, reject) => {
          rejectLateA1 = () =>
            reject({ message: "Timeout muộn của request A1" });
        });
      },
      storage,
    });

    // Retry A2 (K1) thành công -> dọn K1
    const retryA2 = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: readPendingWalletAdjustIntent(
        adminId,
        accountId,
        storage
      ),
      buildNewBody: () => bodyA,
      generateKey,
      submitApi: async (targetAccountId, body, key) =>
        server.commit(targetAccountId, body, key),
      storage,
    });
    assert.equal(retryA2.status, "succeeded");

    // Bắt đầu lệnh B (K2) -> commit +100k rồi rớt phản hồi -> storage giữ K2
    const attemptB1 = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: null,
      buildNewBody: () => bodyB,
      generateKey,
      submitApi: async (targetAccountId, body, key) => {
        server.commit(targetAccountId, body, key);
        throw { message: "Network Error sau khi commit B" };
      },
      storage,
    });
    assert.equal(attemptB1.status, "failed");
    assert.equal(attemptB1.keyUsed, "K2");

    // Lỗi muộn của A1 (K1) trả về -> KHÔNG ĐƯỢC ghi đè K2 bằng K1 hay xóa K2
    rejectLateA1();
    const lateA1Err = await promiseA1;
    assert.equal(lateA1Err.status, "failed");
    assert.equal(lateA1Err.keyUsed, "K1");
    assert.equal(lateA1Err.superseded, true);
    assert.equal(lateA1Err.retainedPending?.key, "K2");

    const storedAfterLateErr = readPendingWalletAdjustIntent(
      adminId,
      accountId,
      storage
    );
    assert.equal(storedAfterLateErr?.key, "K2");
    assert.equal(storedAfterLateErr?.body.soTienVnd, 100_000);

    // Retry B dùng đúng K2 -> tổng sổ đúng 150k (chỉ ghi B đúng 1 lần)
    const retryB2 = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: storedAfterLateErr,
      buildNewBody: () => bodyB,
      generateKey,
      submitApi: async (targetAccountId, body, key) =>
        server.commit(targetAccountId, body, key),
      storage,
    });
    assert.equal(retryB2.status, "succeeded");
    assert.equal(retryB2.keyUsed, "K2");
    assert.equal(server.ledger.length, 2);
    assert.equal(server.balance, 150_000);

    // --- Kịch bản 2: A3 về lỗi muộn SAU KHI bản ghi K3 đã bị xóa sạch khỏi storage (retry xong hoặc đã bỏ) ---
    let rejectLateA3;
    const promiseA3 = executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      displayedPending: null,
      buildNewBody: () => ({
        chieuBienDong: "cong",
        soTienVnd: 30_000,
        lyDo: "Lệnh A3 bị bỏ trước khi lỗi muộn về",
        laBuThietHai: false,
      }),
      generateKey,
      submitApi: () =>
        new Promise((_, reject) => {
          rejectLateA3 = () => reject({ message: "Late timeout A3" });
        }),
      storage,
    });
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage)?.key,
      "K3"
    );

    // Bản ghi K3 đã bị xóa (do Admin chủ động bỏ hoặc nhánh retry khác đã xong)
    clearPendingWalletAdjustIntentIfKeyMatches(adminId, accountId, "K3", storage);
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage),
      null
    );

    // Lỗi muộn của A3 về -> KHÔNG ĐƯỢC khôi phục lại K3 vào storage!
    rejectLateA3();
    const lateA3Err = await promiseA3;
    assert.equal(lateA3Err.status, "failed");
    assert.equal(lateA3Err.superseded, true);
    assert.equal(lateA3Err.retainedPending, null);
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage),
      null
    );
  });

  it("P2 (vòng 3 #2): listPendingWalletAdjustIntents không bỏ sót bản ghi hợp lệ đứng liền sau bản ghi JSON hỏng trong storage", () => {
    const storage = createMemoryStorage();
    const adminId = "admin-01";

    // Đặt 2 bản ghi hỏng (JSON hỏng & sai cấu trúc) đứng NGAY TRƯỚC bản ghi hợp lệ
    const corruptKey1 = walletAdjustPendingStorageKey(adminId, "acc-corrupt-1");
    const corruptKey2 = walletAdjustPendingStorageKey(adminId, "acc-corrupt-2");
    storage.setItem(corruptKey1, "{broken-json");
    storage.setItem(corruptKey2, JSON.stringify({ key: "", accountId: "wrong" }));

    const validIntent = {
      key: "K-valid-after-corrupt",
      body: {
        chieuBienDong: "cong",
        soTienVnd: 250_000,
        lyDo: "Khôi phục sau khi xóa bản ghi hỏng liền trước",
        laBuThietHai: false,
      },
      accountId: "acc-valid-3",
      accountEmail: "valid@example.com",
      accountName: "Người dùng hợp lệ",
      savedAt: "2026-12-15T10:30:00Z",
    };
    const saved = savePendingWalletAdjustIntent(adminId, validIntent, storage);
    assert.equal(saved.ok, true);

    const listed = listPendingWalletAdjustIntents(adminId, storage);
    assert.equal(listed.length, 1);
    assert.equal(listed[0].accountId, "acc-valid-3");
    assert.equal(listed[0].key, "K-valid-after-corrupt");

    // 2 bản ghi hỏng đã bị dọn sạch, còn bản ghi hợp lệ vẫn nguyên vẹn trong storage
    assert.equal(storage.getItem(corruptKey1), null);
    assert.equal(storage.getItem(corruptKey2), null);
    assert.equal(
      readPendingWalletAdjustIntent(adminId, "acc-valid-3", storage)?.key,
      "K-valid-after-corrupt"
    );
  });

  it("Đồng bộ PR #57 (1): kiểm tra trần soTienVnd tối đa 1.000 tỷ VNĐ ở phía giao diện", () => {
    assert.equal(MAX_WALLET_ADJUST_VND, 1_000_000_000_000);

    // Hợp lệ tại biên dưới và biên trên (cả số thường lẫn có dấu chấm ngăn cách nghìn)
    const minOk = validateWalletAdjustAmount("1");
    assert.equal(minOk.ok, true);
    if (minOk.ok) assert.equal(minOk.value, 1);

    const maxPlainOk = validateWalletAdjustAmount("1000000000000");
    assert.equal(maxPlainOk.ok, true);
    if (maxPlainOk.ok) assert.equal(maxPlainOk.value, 1_000_000_000_000);

    const maxGroupedOk = validateWalletAdjustAmount("1.000.000.000.000");
    assert.equal(maxGroupedOk.ok, true);
    if (maxGroupedOk.ok) assert.equal(maxGroupedOk.value, 1_000_000_000_000);

    // Vượt trần 1.000 tỷ (1.000.000.000.001) và số quá lớn vượt MAX_SAFE_INTEGER -> chặn kèm thông báo trần
    const overMax = validateWalletAdjustAmount("1000000000001");
    assert.equal(overMax.ok, false);
    if (!overMax.ok) assert.match(overMax.error, /1\.000\.000\.000\.000|1\.000 tỷ/);

    const huge = validateWalletAdjustAmount("99999999999999999999999");
    assert.equal(huge.ok, false);
    if (!huge.ok) assert.match(huge.error, /1\.000\.000\.000\.000|1\.000 tỷ/);

    // 0, âm, thập phân, chuỗi rỗng -> chặn
    assert.equal(validateWalletAdjustAmount("0").ok, false);
    assert.equal(validateWalletAdjustAmount("-1000").ok, false);
    assert.equal(validateWalletAdjustAmount("100.5").ok, false);
    assert.equal(validateWalletAdjustAmount("").ok, false);
  });

  it("Đồng bộ PR #57 (2): 409 TRANG_THAI_KHONG_HOP_LE hiển thị thông báo riêng và giải phóng khóa chờ để Admin sửa ngay", async () => {
    // 1. Có thông điệp cụ thể từ server (bù thiệt hại cho giao dịch cộng / tràn số dư)
    const fromCreditTx = mapWalletAdjustError({
      status: 409,
      code: "TRANG_THAI_KHONG_HOP_LE",
      message: "Chỉ được bù thiệt hại cho giao dịch đã trừ tiền ví.",
    });
    assert.equal(fromCreditTx.code, "TRANG_THAI_KHONG_HOP_LE");
    assert.equal(fromCreditTx.title, "Trạng thái không hợp lệ");
    assert.equal(
      fromCreditTx.message,
      "Chỉ được bù thiệt hại cho giao dịch đã trừ tiền ví."
    );

    const fromOverflow = mapWalletAdjustError({
      status: 409,
      code: "TRANG_THAI_KHONG_HOP_LE",
      message: "Số dư ví sau điều chỉnh vượt giới hạn cho phép.",
    });
    assert.equal(
      fromOverflow.message,
      "Số dư ví sau điều chỉnh vượt giới hạn cho phép."
    );

    // 2. Fallback riêng khi response chỉ có mã TRANG_THAI_KHONG_HOP_LE (không hiện thông báo replay chung chung)
    const fallbackOnly = mapWalletAdjustError({
      status: 409,
      code: "TRANG_THAI_KHONG_HOP_LE",
    });
    assert.equal(fallbackOnly.title, "Trạng thái không hợp lệ");
    assert.match(fallbackOnly.message, /giao dịch đã trừ tiền ví/);
    assert.doesNotMatch(fallbackOnly.message, /Gửi lại để kiểm tra replay/);

    // 3. Khi executePersistentWalletAdjustment nhận 409 TRANG_THAI_KHONG_HOP_LE -> giải phóng khóa và dọn storage
    const storage = createMemoryStorage();
    const rejected = await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-credit-tx",
      displayedPending: null,
      buildNewBody: () => ({
        chieuBienDong: "cong",
        soTienVnd: 50_000,
        lyDo: "Thử bù thiệt hại trên giao dịch nạp cộng tiền",
        laBuThietHai: true,
        giaoDichGocId: "11111111-1111-1111-1111-111111111111",
      }),
      generateKey: () => "K-credit-tx-1",
      submitApi: async () => {
        throw {
          status: 409,
          code: "TRANG_THAI_KHONG_HOP_LE",
          message: "Chỉ được bù thiệt hại cho giao dịch đã trừ tiền ví.",
        };
      },
      storage,
    });
    assert.equal(rejected.status, "failed");
    assert.equal(rejected.retainedPending, null);
    assert.equal(
      readPendingWalletAdjustIntent("admin-01", "user-credit-tx", storage),
      null
    );
  });
});
