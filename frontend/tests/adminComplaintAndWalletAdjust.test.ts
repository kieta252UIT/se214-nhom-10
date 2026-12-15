import assert from "node:assert/strict";
import { describe, it } from "node:test";
import type {
  DieuChinhViRequest,
  DieuChinhViResponse,
} from "../src/types/adminFinance.ts";
import {
  buildValidatedDecisionPayload,
  canSubmitDecisionDraft,
  createEmptyDecisionDraft,
  reconcileSelectionAndDraft,
  type ComplaintDecisionDraft,
} from "../src/utils/adminComplaintDraft.ts";
import {
  clearPendingWalletAdjustIntent,
  executePersistentWalletAdjustment,
  listPendingWalletAdjustIntents,
  readPendingWalletAdjustIntent,
  type StorageLike,
} from "../src/utils/adminWalletAdjustIntent.ts";

function createMemoryStorage(): StorageLike {
  const data = new Map<string, string>();
  return {
    get length(): number {
      return data.size;
    },
    key(index: number): string | null {
      return Array.from(data.keys())[index] ?? null;
    },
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

describe("PR #62 — ComplaintResolutionPage: đặt lại bản nháp khi phân trang/lọc/tìm kiếm & chặn gửi nhầm phiếu", () => {
  const draftingA: ComplaintDecisionDraft = {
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
      trangThai: "cho_giai_quyet" as const,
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

    // Khi bản nháp đúng thuộc phiếu B và có dữ liệu hợp lệ thì mới cho phép gửi
    const draftB: ComplaintDecisionDraft = {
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
});

describe("PR #62 — DieuChinhViModal: lưu bền khóa Idempotency-Key ngoài modal qua lần đóng/mở lại", () => {
  it("P1: mất phản hồi sau commit -> đóng modal -> mở lại -> retry gửi đúng khóa cũ và chỉ ghi đúng 1 bút toán", async () => {
    const storage = createMemoryStorage();
    const adminId = "admin-01";
    const accountId = "user-wallet-01";
    let keySeq = 0;
    const generateKey = () => `adj-key-${++keySeq}`;

    // Máy chủ giả lập có sổ cái thật + bảng replay Idempotency-Key theo Admin
    let serverBalance = 500_000;
    const serverLedger: DieuChinhViResponse[] = [];
    const serverIdemStore = new Map<string, DieuChinhViResponse>();
    let dropNextResponseAfterCommit = true;

    const mockAdjustApi = async (
      targetAccountId: string,
      body: DieuChinhViRequest,
      idempotencyKey: string
    ): Promise<DieuChinhViResponse> => {
      const idemComposite = `${adminId}:${idempotencyKey}`;
      const existing = serverIdemStore.get(idemComposite);
      if (existing) {
        // Replay cùng khóa: trả lại kết quả cũ, KHÔNG cộng thêm lần 2
        return existing;
      }

      const before = serverBalance;
      const after =
        body.chieuBienDong === "cong"
          ? before + body.soTienVnd
          : before - body.soTienVnd;
      serverBalance = after;

      const committed: DieuChinhViResponse = {
        giaoDichId: `tx-${serverLedger.length + 1}`,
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
      serverLedger.push(committed);
      serverIdemStore.set(idemComposite, committed);

      if (dropNextResponseAfterCommit) {
        dropNextResponseAfterCommit = false;
        // Giả lập rớt mạng sau khi server đã commit
        throw { message: "Network Error (mất phản hồi sau commit)" };
      }

      return committed;
    };

    const requestBody: DieuChinhViRequest = {
      chieuBienDong: "cong",
      soTienVnd: 100_000,
      lyDo: "Cộng điều chỉnh đối soát phiên 15/12",
      laBuThietHai: false,
    };

    // 1. Lần mở modal 1: Admin gửi +100.000 -> server commit xong bị rớt phản hồi
    const firstAttempt = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      accountEmail: "khach@example.com",
      accountName: "Khách A",
      buildNewBody: () => requestBody,
      generateKey,
      submitApi: mockAdjustApi,
      storage,
    });

    assert.equal(firstAttempt.status, "failed");
    assert.ok(
      firstAttempt.retainedPending,
      "phải giữ lại khóa và payload ngoài modal sau khi mất phản hồi"
    );
    assert.equal(serverLedger.length, 1);
    assert.equal(serverBalance, 600_000);

    // 2. Đóng modal (unmount state nội bộ) -> kiểm tra storage ngoài modal vẫn còn nguyên khóa + payload
    const persistedAfterClose = readPendingWalletAdjustIntent(
      adminId,
      accountId,
      storage
    );
    assert.ok(persistedAfterClose);
    assert.equal(persistedAfterClose.key, firstAttempt.keyUsed);
    assert.equal(persistedAfterClose.body.soTienVnd, 100_000);
    assert.equal(persistedAfterClose.body.lyDo, requestBody.lyDo);

    // Admin khác không thấy ý định chờ của admin-01
    assert.equal(
      readPendingWalletAdjustIntent("admin-02", accountId, storage),
      null
    );
    assert.equal(listPendingWalletAdjustIntents(adminId, storage).length, 1);

    // 3. Mở lại modal -> bấm Gửi lại (retry) -> phải dùng ĐÚNG khóa cũ (không tạo khóa mới)
    let buildNewBodyCalledOnRetry = false;
    const retryAttempt = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
      accountEmail: "khach@example.com",
      accountName: "Khách A",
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
    assert.equal(
      retryAttempt.keyUsed,
      firstAttempt.keyUsed,
      "lần gửi lại sau khi đóng/mở modal phải giữ đúng Idempotency-Key ban đầu"
    );

    // 4. Xác nhận server chỉ có ĐÚNG 1 bút toán và số dư chỉ tăng 1 lần (+100.000 -> 600.000)
    assert.equal(serverLedger.length, 1);
    assert.equal(serverBalance, 600_000);
    assert.equal(retryAttempt.result.giaoDichId, "tx-1");
    assert.equal(retryAttempt.result.soDuSauVnd, 600_000);

    // Sau khi replay thành công, ý định chờ được dọn sạch -> lần điều chỉnh tiếp theo dùng khóa mới
    assert.equal(
      readPendingWalletAdjustIntent(adminId, accountId, storage),
      null
    );

    const nextNewAttempt = await executePersistentWalletAdjustment({
      adminUserId: adminId,
      accountId,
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
    assert.equal(serverLedger.length, 2);
    assert.equal(serverBalance, 650_000);
  });

  it("P1: lỗi 409 SO_DU_KHONG_DU ở lần đầu giải phóng khóa; chủ động bỏ ý định xóa sạch storage", async () => {
    const storage = createMemoryStorage();
    let keySeq = 0;

    const reject409 = await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-02",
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

    // Nếu mất phản hồi rồi Admin chủ động bỏ sau khi đã đối soát lịch sử -> storage được dọn sạch
    await executePersistentWalletAdjustment({
      adminUserId: "admin-01",
      accountId: "user-02",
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
    assert.ok(readPendingWalletAdjustIntent("admin-01", "user-02", storage));
    clearPendingWalletAdjustIntent("admin-01", "user-02", storage);
    assert.equal(
      readPendingWalletAdjustIntent("admin-01", "user-02", storage),
      null
    );
  });
});
