package com.realestates.backend.admin.application;

import com.realestates.backend.admin.domain.ThongKeRepository;
import com.realestates.backend.admin.domain.ThongKeRepository.BoiHoanGoi;
import com.realestates.backend.admin.domain.ThongKeRepository.TongNgay;
import com.realestates.backend.admin.domain.ThongKeRepository.TongTin;
import com.realestates.backend.admin.dto.ChuoiThongKeDoanhThuItemDto;
import com.realestates.backend.admin.dto.ThongKeDoanhThuResponse;
import com.realestates.backend.admin.dto.ThongKeTinVaViPhamResponse;
import com.realestates.backend.admin.dto.TruyVetBoiHoanKhacKyDto;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * UC-19, UC-20 (S3-11, FR-10, AC-10.1..10.3): thống kê doanh thu gói, nạp ví và tin/vi phạm theo kỳ ngày VN.
 * <p>
 * Doanh thu gói có đúng 3 số: tiền mua gói thành công, bồi hoàn liên quan gói, doanh thu sau bồi hoàn = hiệu hai số
 * trên. "Bồi hoàn liên quan gói" là khoản bù thiệt hại ({@code la_bu_thiet_hai}) có giao dịch gốc là lần mua gói, gồm
 * bù từ khiếu nại chấp thuận và Admin điều chỉnh bù. Hoàn tiền nạp ví và điều chỉnh không gắn lần mua gói không trừ
 * vào doanh thu gói. Tiền nạp ví tính riêng (tổng nạp thành công, không trừ khoản hoàn).
 * <p>
 * Mua gói tính theo thời điểm mua, bồi hoàn theo thời điểm ghi nhận. Một khoản bù là "khác kỳ" khi lần mua gốc nằm
 * ngoài khoảng đang xem hoặc rơi vào kỳ (ngày/tháng theo {@code nhomTheo}) khác kỳ ghi nhận bồi hoàn.
 */
@Service
public class ThongKeService {

    public static final ZoneId MUI_GIO = ZoneId.of("Asia/Ho_Chi_Minh");
    static final int SO_NGAY_TOI_DA = 366;
    private static final Pattern DINH_DANG_NGAY = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");

    private final CurrentPermissionAndCsrfService permissionAndCsrfService;
    private final ThongKeRepository thongKeRepository;

    public ThongKeService(CurrentPermissionAndCsrfService permissionAndCsrfService, ThongKeRepository thongKeRepository) {
        this.permissionAndCsrfService = Objects.requireNonNull(permissionAndCsrfService);
        this.thongKeRepository = Objects.requireNonNull(thongKeRepository);
    }

    // =================================================================== GET /api/admin/statistics/revenue
    public ThongKeDoanhThuResponse layDoanhThu(String rawSessionCookie, String rawTuNgay, String rawDenNgay,
                                               String rawNhomTheo) {
        kiemTraQuyen(rawSessionCookie);
        Ky ky = docKy(rawTuNgay, rawDenNgay);
        boolean theoThang = docNhomTheo(rawNhomTheo);

        ThongKeRepository.DuLieuDoanhThu duLieu = thongKeRepository.docDoanhThu(ky.tuLuc(), ky.denLuc());
        List<TongNgay> tongNgay = duLieu.tongTheoNgay();
        List<BoiHoanGoi> boiHoan = duLieu.boiHoanLienQuanGoi();

        Map<String, long[]> chuoi = new LinkedHashMap<>(); // ky -> {mua, boiHoan, nap}
        for (LocalDate ngay = ky.tuNgay(); !ngay.isAfter(ky.denNgay());
             ngay = theoThang ? YearMonth.from(ngay).plusMonths(1).atDay(1) : ngay.plusDays(1)) {
            chuoi.put(nhan(ngay, theoThang), new long[3]);
        }
        long mua = 0, bu = 0, nap = 0;
        for (TongNgay t : tongNgay) {
            long[] o = chuoi.get(nhan(t.ngay(), theoThang));
            o[0] = Math.addExact(o[0], t.tienMuaGoiVnd());
            o[2] = Math.addExact(o[2], t.tienNapViVnd());
            mua = Math.addExact(mua, t.tienMuaGoiVnd());
            nap = Math.addExact(nap, t.tienNapViVnd());
        }
        List<TruyVetBoiHoanKhacKyDto> truyVet = new ArrayList<>(boiHoan.size());
        for (BoiHoanGoi b : boiHoan) {
            String kyBoiHoan = nhan(ngayVn(b.thoiDiemGhiNhanBoiHoan()), theoThang);
            LocalDate ngayMua = ngayVn(b.thoiDiemMuaGoc());
            boolean khacKy = ngayMua.isBefore(ky.tuNgay()) || ngayMua.isAfter(ky.denNgay())
                    || !nhan(ngayMua, theoThang).equals(kyBoiHoan);
            long[] o = chuoi.get(kyBoiHoan);
            o[1] = Math.addExact(o[1], b.soTienVnd());
            bu = Math.addExact(bu, b.soTienVnd());
            truyVet.add(new TruyVetBoiHoanKhacKyDto(b.giaoDichBoiHoanId(), b.lanMuaGocId(), b.giaoDichMuaGocId(),
                    b.thoiDiemMuaGoc(), b.thoiDiemGhiNhanBoiHoan(), b.soTienVnd(), khacKy));
        }
        List<ChuoiThongKeDoanhThuItemDto> items = chuoi.entrySet().stream()
                .map(e -> new ChuoiThongKeDoanhThuItemDto(e.getKey(), e.getValue()[0], e.getValue()[1],
                        Math.subtractExact(e.getValue()[0], e.getValue()[1]), e.getValue()[2]))
                .toList();
        return new ThongKeDoanhThuResponse(ky.tuNgay(), ky.denNgay(), mua, bu, Math.subtractExact(mua, bu), nap,
                items, truyVet);
    }

    // =================================================================== GET /api/admin/statistics/listings
    public ThongKeTinVaViPhamResponse layTinVaViPham(String rawSessionCookie, String rawTuNgay, String rawDenNgay) {
        kiemTraQuyen(rawSessionCookie);
        Ky ky = docKy(rawTuNgay, rawDenNgay);
        TongTin t = thongKeRepository.tongTinVaViPham(ky.tuLuc(), ky.denLuc());
        // Đủ 4 trạng thái báo cáo (kể cả 0) để UI không phải đoán trạng thái vắng mặt.
        Map<String, Long> baoCao = new LinkedHashMap<>();
        for (String trangThai : List.of("cho_xu_ly", "da_xac_nhan", "da_bac_bo", "da_dong")) {
            baoCao.put(trangThai, 0L);
        }
        t.baoCaoTheoTrangThai().forEach((k, v) -> baoCao.merge(k, v, Long::sum));
        return new ThongKeTinVaViPhamResponse(ky.tuNgay(), ky.denNgay(), t.soTinMoi(), t.soQuyetDinhPheDuyet(),
                t.soQuyetDinhTuChoi(), t.soTinViPhamDuyNhat(), baoCao);
    }

    // =================================================================== Tiện ích
    private record Ky(LocalDate tuNgay, LocalDate denNgay, Instant tuLuc, Instant denLuc) {
    }

    private void kiemTraQuyen(String rawSessionCookie) {
        permissionAndCsrfService.kiemTraQuyenThaoTac(
                rawSessionCookie, ThaoTacNghiepVu.XEM_THONG_KE_VA_GIAM_SAT_QUAN_TRI, null, null);
    }

    /** Kỳ [tuNgay 00:00, denNgay+1 00:00) giờ Việt Nam, tối đa {@link #SO_NGAY_TOI_DA} ngày. */
    static Ky docKy(String rawTuNgay, String rawDenNgay) {
        LocalDate tuNgay = docNgay("tuNgay", rawTuNgay);
        LocalDate denNgay = docNgay("denNgay", rawDenNgay);
        if (denNgay.isBefore(tuNgay)) {
            throw QuanTriDauVao.loi("denNgay", "denNgay phải từ tuNgay trở đi.");
        }
        if (ChronoUnit.DAYS.between(tuNgay, denNgay) >= SO_NGAY_TOI_DA) {
            throw QuanTriDauVao.loi("denNgay", "Kỳ thống kê tối đa " + SO_NGAY_TOI_DA + " ngày.");
        }
        return new Ky(tuNgay, denNgay, tuNgay.atStartOfDay(MUI_GIO).toInstant(),
                denNgay.plusDays(1).atStartOfDay(MUI_GIO).toInstant());
    }

    private static LocalDate docNgay(String truong, String raw) {
        if (raw == null || raw.isBlank()) {
            throw QuanTriDauVao.loi(truong, truong + " là bắt buộc (yyyy-MM-dd).");
        }
        // LocalDate.parse nhận cả năm có dấu/hơn 4 chữ số (+999999999-12-31) làm tràn miền khi cộng ngày: chỉ nhận yyyy-MM-dd.
        if (!DINH_DANG_NGAY.matcher(raw.trim()).matches()) {
            throw QuanTriDauVao.loi(truong, truong + " phải theo định dạng yyyy-MM-dd.");
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw QuanTriDauVao.loi(truong, truong + " phải theo định dạng yyyy-MM-dd.");
        }
    }

    /** true khi nhóm theo tháng; mặc định nhóm theo ngày. */
    private static boolean docNhomTheo(String raw) {
        if (raw == null || raw.isBlank() || raw.trim().equals("ngay")) {
            return false;
        }
        if (raw.trim().equals("thang")) {
            return true;
        }
        throw QuanTriDauVao.loi("nhomTheo", "nhomTheo phải là ngay hoặc thang.");
    }

    private static String nhan(LocalDate ngay, boolean theoThang) {
        return theoThang ? YearMonth.from(ngay).toString() : ngay.toString();
    }

    private static LocalDate ngayVn(Instant luc) {
        return LocalDate.ofInstant(luc, MUI_GIO);
    }
}
