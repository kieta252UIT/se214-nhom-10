import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  chiSoDo,
  chiSoDoanhThu,
  dinhDangGio,
  dinhDangVnd,
  docJsonThongKe,
  khongCoGiaoDich,
  khongCoTinVaBaoCao,
  kiemTraKy,
  kyMacDinh,
  taiThongKe,
  thamSoDoanhThu,
  thamSoTin,
  trangThaiDichVu,
} from "../src/utils/adminStatistics.ts";

const ky = { tuNgay: "2026-02-01", denNgay: "2026-02-28" };
const doanhThuRong = {
  ...ky,
  tongTienMuaGoiThanhCongVnd: 0,
  tongBoiHoanLienQuanGoiVnd: 0,
  doanhThuSauBoiHoanVnd: 0,
  tongTienNapViVnd: 0,
  chuoiTheoKy: [],
  truyVetBoiHoanLienQuanGoi: [],
};

describe("Bộ lọc thống kê", () => {
  it("tính đầu tháng và hôm nay theo giờ Việt Nam tại biên ngày UTC", () => {
    assert.deepEqual(kyMacDinh(new Date("2026-01-31T17:00:00Z")), {
      tuNgay: "2026-02-01", denNgay: "2026-02-01",
    });
    assert.deepEqual(kyMacDinh(new Date("2026-02-28T16:59:59Z")), ky);
  });

  it("chỉ doanh thu gửi nhomTheo, bỏ tham số ngoài hợp đồng", () => {
    const loc = { ...ky, nhomTheo: "thang", region: "HCM", packageId: "x" };
    assert.deepEqual(thamSoTin(loc), ky);
    assert.deepEqual(thamSoDoanhThu(loc), { ...ky, nhomTheo: "thang" });
    assert.deepEqual(thamSoDoanhThu(ky), { ...ky, nhomTheo: "ngay" });
  });

  it("chặn thiếu ngày hoặc đảo ngày, cho phép xem một ngày", () => {
    assert.ok(kiemTraKy({ ...ky, tuNgay: "" }));
    assert.ok(kiemTraKy({ ...ky, denNgay: "" }));
    assert.ok(kiemTraKy({ ...ky, denNgay: "2026-01-31" }));
    assert.equal(kiemTraKy({ ...ky, denNgay: ky.tuNgay }), null);
  });

  it("giới hạn kỳ 366 ngày như backend, tính cả hai đầu", () => {
    assert.equal(kiemTraKy({ tuNgay: "2025-12-02", denNgay: "2026-12-02" }), null);
    assert.equal(kiemTraKy({ tuNgay: "2025-11-30", denNgay: "2026-12-01" }), "Kỳ thống kê tối đa 366 ngày.");
  });
});

describe("TS3-032..034 — Doanh thu, nạp ví và bồi hoàn", () => {
  it("hiển thị độc lập ba số doanh thu và tiền nạp ví", () => {
    const data = {
      ...doanhThuRong,
      tongTienMuaGoiThanhCongVnd: 179000,
      tongBoiHoanLienQuanGoiVnd: 79000,
      doanhThuSauBoiHoanVnd: 100000,
      tongTienNapViVnd: 500000,
    };
    assert.deepEqual(chiSoDoanhThu(data).map((item) => item.giaTri),
      ["179.000 đ", "79.000 đ", "100.000 đ", "500.000 đ"]);
    // Giá trị đánh dấu để phát hiện UI tự trừ lại thay vì dùng trường server trả.
    assert.equal(chiSoDoanhThu({ ...data, doanhThuSauBoiHoanVnd: -1 })[2].giaTri, "-1 đ");
  });

  it("giữ số âm ở kỳ bồi hoàn và liên kết với lần mua tháng trước", () => {
    const data = docJsonThongKe(`{
      "ky":"2026-02",
      "tongTienMuaGoiThanhCongVnd":0,
      "tongBoiHoanLienQuanGoiVnd":9223372036854775807,
      "doanhThuSauBoiHoanVnd":-9223372036854775807,
      "tongTienNapViVnd":9007199254740993,
      "truyVetBoiHoanLienQuanGoi":[{
        "giaoDichBoiHoanId":"00000000-0000-4000-8000-000000000001",
        "lanMuaGocId":"00000000-0000-4000-8000-000000000002",
        "giaoDichMuaGocId":null,
        "thoiDiemMuaGoc":"2026-01-31T16:59:59Z",
        "thoiDiemGhiNhanBoiHoan":"2026-01-31T17:00:00Z",
        "soTienBoiHoanVnd":9223372036854775807,
        "khacKyMuaVaBoiHoan":true
      }]
    }`);
    const trace = data.truyVetBoiHoanLienQuanGoi[0];
    assert.equal(trace.khacKyMuaVaBoiHoan, true);
    assert.equal(trace.lanMuaGocId, "00000000-0000-4000-8000-000000000002");
    assert.match(dinhDangGio(trace.thoiDiemMuaGoc), /31\/0?1\/2026/);
    assert.match(dinhDangGio(trace.thoiDiemGhiNhanBoiHoan), /1\/0?2\/2026/);
    assert.equal(dinhDangVnd(trace.soTienBoiHoanVnd), "9.223.372.036.854.775.807 đ");
    assert.equal(chiSoDoanhThu(data)[2].giaTri, "-9.223.372.036.854.775.807 đ");
    assert.equal(chiSoDoanhThu(data)[3].giaTri, "9.007.199.254.740.993 đ");
  });

  it("phân biệt kỳ rỗng với kỳ chỉ nạp ví hoặc có truy vết", () => {
    assert.equal(khongCoGiaoDich(doanhThuRong), true);
    assert.equal(khongCoGiaoDich({
      ...doanhThuRong, chuoiTheoKy: [{ ...doanhThuRong, ky: "2026-02" }],
    }), true);
    assert.equal(khongCoGiaoDich({ ...doanhThuRong, tongTienNapViVnd: 1 }), false);
    assert.equal(khongCoGiaoDich({ ...doanhThuRong, truyVetBoiHoanLienQuanGoi: [{}] }), false);
  });
});

describe("TS3-036 — Tin, báo cáo và giám sát", () => {
  it("không bỏ sót báo cáo có trạng thái mới hoặc quyết định trên tin cũ", () => {
    const rong = {
      ...ky, soTinMoi: 0, soQuyetDinhPheDuyet: 0, soQuyetDinhTuChoi: 0,
      soTinViPhamDuyNhat: 0, baoCaoTheoTrangThai: {},
    };
    assert.equal(khongCoTinVaBaoCao(rong), true);
    assert.equal(khongCoTinVaBaoCao({ ...rong, soQuyetDinhTuChoi: 1 }), false);
    assert.equal(khongCoTinVaBaoCao({ ...rong, baoCaoTheoTrangThai: { moi: 1 } }), false);
  });

  it("phân biệt chỉ số giám sát bằng 0 với chưa có dữ liệu", () => {
    assert.equal(chiSoDo(null, "ms"), "Chưa có dữ liệu");
    assert.equal(chiSoDo(0, "ms"), "0 ms");
    assert.equal(chiSoDo(0.25, "%"), "0,25 %");
  });

  it("hiển thị nhãn tiếng Việt cho trạng thái dịch vụ, giữ nguyên mã lạ", () => {
    assert.equal(trangThaiDichVu("hoat_dong"), "Hoạt động bình thường");
    assert.equal(trangThaiDichVu("suy_giam"), "Suy giảm");
    assert.equal(trangThaiDichVu("bao_tri"), "bao_tri");
  });
});

describe("Tải thống kê và phân quyền TS3-035", () => {
  it("ưu tiên lỗi trường của bộ lọc do API trả về", async () => {
    const states = [];
    const thongDiep = "Ngày kết thúc không hợp lệ.";
    await taiThongKe(
      () => Promise.reject({ status: 400, message: "Dữ liệu sai", truongLoi: [{ thongDiep }] }),
      new AbortController().signal,
      (state) => states.push(state)
    );
    assert.deepEqual(states.at(-1), { trangThai: "loi", thongDiep, thuLai: false });
  });

  for (const [status, message, retry] of [
    [400, /Bộ lọc không hợp lệ/, false],
    [401, /đăng nhập lại/, false],
    [403, /không có quyền/, false],
    [404, /Chưa lấy được dữ liệu/, true],
    [500, /Chưa lấy được dữ liệu/, true],
    [503, /Chưa lấy được dữ liệu/, true],
  ]) {
    it(`HTTP ${status} — thông báo và khả năng thử lại`, async () => {
      const states = [];
      const update = (state) => states.push(state);
      await taiThongKe(() => Promise.reject({ status }), new AbortController().signal, update);
      assert.deepEqual(states.map((s) => s.trangThai), ["dangTai", "loi"]);
      assert.match(states[1].thongDiep, message);
      assert.equal(states[1].thuLai, retry);
      if (retry) {
        await taiThongKe(async () => doanhThuRong, new AbortController().signal, update);
        assert.deepEqual(states.slice(2), [
          { trangThai: "dangTai" }, { trangThai: "thanhCong", duLieu: doanhThuRong },
        ]);
      }
    });
  }

  for (const loi of [false, true]) {
    it(`bỏ qua ${loi ? "lỗi" : "dữ liệu"} về muộn sau khi đổi bộ lọc`, async () => {
      const states = [];
      const update = (state) => states.push(state);
      const cu = new AbortController();
      const pending = Promise.withResolvers();
      const truoc = taiThongKe((signal) => {
        assert.equal(signal, cu.signal);
        return pending.promise;
      }, cu.signal, update);
      assert.deepEqual(states, [{ trangThai: "dangTai" }]);
      cu.abort();
      await taiThongKe(async () => ky, new AbortController().signal, update);
      // Giả lập transport vẫn trả về dù đã hủy.
      if (loi) pending.reject({ status: 503 });
      else pending.resolve({ ...ky, tuNgay: "2026-01-01" });
      await truoc;
      assert.deepEqual(states, [
        { trangThai: "dangTai" }, { trangThai: "dangTai" }, { trangThai: "thanhCong", duLieu: ky },
      ]);
    });
  }
});
