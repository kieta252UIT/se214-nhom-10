import assert from "node:assert/strict";
import test from "node:test";
import { createServer } from "vite";
import { availableBoostPackages } from "../src/utils/boostQuote.ts";

test("UC-18 chỉ gửi thông tin được phép, giữ mã ý định và chuyển cảnh báo gửi lại email", async () => {
  const vite = await createServer({
    server: { middlewareMode: true, hmr: false, watch: null },
    optimizeDeps: { noDiscovery: true, include: [] },
    appType: "custom",
  });
  try {
    const { default: api, setCsrfToken } = await vite.ssrLoadModule("/src/services/api.ts");
    const { taoTaiKhoan } = await vite.ssrLoadModule("/src/services/adminService.ts");
    const key = crypto.randomUUID();
    const profile = { hoTen: "Bảo", email: "bao@example.test", vaiTro: "kiem_duyet_vien" };
    const body = { ...profile, matKhau: crypto.randomUUID() };
    const account = { ...profile, id: crypto.randomUUID(), emailDaXacMinh: false };
    setCsrfToken("test-csrf");
    api.defaults.adapter = async config => {
      assert.equal(config.method, "post");
      assert.equal(config.url, "/admin/accounts");
      assert.equal(config.headers.get("Idempotency-Key"), key);
      assert.equal(config.headers.get("X-CSRF-Token"), "test-csrf");
      assert.deepEqual(JSON.parse(config.data), body);
      return { status: 201, headers: { "x-verification-resend-needed": "true" }, config, data: account };
    };
    const result = await taoTaiKhoan({ ...body, emailDaXacMinh: true, confirm: body.matKhau }, key);
    assert.deepEqual(result, { account, resendNeeded: true });
  } finally {
    await vite.close();
  }
});

const pkg = { maGoi: "G7", tenGoi: "Gói tuần", giaVnd: 73000, thoiLuongNgay: 7 };
const quote = { tinId: "a", duDieuKienMua: true, soDuHienTaiVnd: 0, cacGoiHoTro: [pkg] };

test("Chỉ hiện gói do API trả về cho đúng tin đủ điều kiện", () => {
  assert.deepEqual(availableBoostPackages(quote, "a"), [pkg]);
  assert.deepEqual(availableBoostPackages(quote, "b"), []);
  assert.deepEqual(availableBoostPackages(null, "a"), []);
  for (const change of [{ duDieuKienMua: false }, { soDuHienTaiVnd: null }, { cacGoiHoTro: [] }]) {
    assert.deepEqual(availableBoostPackages({ ...quote, ...change }, "a"), []);
  }
});

test("Bỏ qua báo giá thiếu giá tiền hoặc thời hạn", () => {
  const cacGoiHoTro = [{ ...pkg, giaVnd: null }, { ...pkg, thoiLuongNgay: 0 }, pkg];
  assert.deepEqual(availableBoostPackages({ ...quote, cacGoiHoTro }, "a"), [pkg]);
});

test("Danh sách và xem trước tin của tôi dùng dữ liệu chủ tin, giữ nguyên lỗi API", async () => {
  const vite = await createServer({
    server: { middlewareMode: true, hmr: false, watch: null },
    optimizeDeps: { noDiscovery: true, include: [] },
    appType: "custom",
  });
  try {
    const { default: api } = await vite.ssrLoadModule("/src/services/api.ts");
    const { listingService } = await vite.ssrLoadModule("/src/services/listingService.ts");
    const item = {
      id: "a", trangThai: "bi_tu_choi", lyDoTuChoi: "Thiếu thông tin",
      loaiGiaoDich: "ban", giaGoc: 1234567890, anhIds: [], ngayDang: null,
    };
    const urls = [];
    api.defaults.adapter = async config => {
      urls.push(config.url);
      return { status: 200, headers: {}, config, data: config.url === "/me/listings" ? [item] : item };
    };
    const [row] = await listingService.fetchMyListings();
    assert.equal(row.status, "rejected");
    assert.equal(row.rejectionReason, item.lyDoTuChoi);
    assert.equal(row.priceVnd, item.giaGoc);
    assert.equal(row.date, "—");
    assert.equal(row.image, "/no-photo.svg");
    assert.deepEqual(await listingService.fetchMyListing(item.id), item);
    assert.deepEqual(urls, ["/me/listings", "/me/listings/a"]);
    api.defaults.adapter = async config => {
      throw Object.assign(new Error("Lỗi API"), { config, response: { status: 404, data: {} } });
    };
    await assert.rejects(listingService.fetchMyListing(item.id), { status: 404 });
    await assert.rejects(listingService.fetchMyListings(), { status: 404 });
  } finally {
    await vite.close();
  }
});
