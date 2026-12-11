package com.realestates.backend.wallet.infrastructure.payment;

import com.realestates.backend.wallet.application.payment.KhoanThuDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.XuatNguonDoiSoatDocLapPort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Adapter xuất nguồn đối soát độc lập của cổng thanh toán sang định dạng JSON chuẩn và CSV (RFC-4180),
 * luôn bảo toàn nhãn {@code [MÔ PHỎNG]}, kỳ {@code [tuLuc, denLuc)}, mốc chốt {@code mocChot},
 * trạng thái nguồn ({@code san_sang}/{@code thieu_nguon}/{@code loi_ket_noi_cong}) và {@code checksumSha256}
 * (S3-02, UC-22, AC-13.1, AC-13.2).
 */
@Component
public class XuatNguonDoiSoatDocLapAdapter implements XuatNguonDoiSoatDocLapPort {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String CSV_HEADER =
            "ma_thu_tien_cong,ma_yeu_cau_nap,ma_phien_cong,so_tien_vnd,don_vi_tien_te,"
                    + "trang_thai_tai_cong,thoi_diem_thanh_toan_utc,da_gui_callback,la_mo_phong,nhan_nguon,ghi_chu";

    @Override
    public String xuatJson(NguonDoiSoatDocLap nguon) {
        Objects.requireNonNull(nguon, "nguon không được null");
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("maNguon", nguon.maNguon());
        root.put("tenNguon", nguon.tenNguon());
        root.put("maNhaCungCap", nguon.maNhaCungCap());
        root.put("cheDo", nguon.cheDo().getMa());
        root.put("laMoPhong", nguon.laMoPhong());
        root.put("nhanMoPhong", nguon.nhanMoPhong());
        root.put("tuLuc", nguon.tuLuc().toString());
        root.put("denLuc", nguon.denLuc().toString());
        root.put("mocChot", nguon.mocChot().toString());
        root.put("trangThaiNguon", nguon.trangThaiNguon().getMa());
        root.put("lyDoThieuNguon", nguon.lyDoThieuNguon());
        root.put("tongSoKhoanThuThanhCong", nguon.tongSoKhoanThuThanhCong());
        root.put("tongSoTienVnd", nguon.tongSoTienVnd().toPlainString());
        root.put("checksumSha256", nguon.checksumSha256());

        List<Map<String, Object>> items = new ArrayList<>(nguon.danhSachKhoanThu().size());
        for (KhoanThuDoiSoatDocLap row : nguon.danhSachKhoanThu()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("maThuTienCong", row.maThuTienCong());
            item.put("maYeuCauNap", row.maYeuCauNap());
            item.put("maPhienCong", row.maPhienCong());
            item.put("soTienVnd", row.soTienVnd().toPlainString());
            item.put("donViTienTe", row.donViTienTe());
            item.put("trangThaiTaiCong", row.trangThaiTaiCong().getMa());
            item.put("thoiDiemThanhToanTaiCong", row.thoiDiemThanhToanTaiCong().toString());
            item.put("daGuiCallback", row.daGuiCallback());
            item.put("laMoPhong", row.laMoPhong());
            item.put("nhanNguon", row.nhanNguon());
            item.put("ghiChu", row.ghiChu());
            items.add(item);
        }
        root.put("danhSachKhoanThu", items);
        return OBJECT_MAPPER.writeValueAsString(root);
    }

    @Override
    public String xuatCsv(NguonDoiSoatDocLap nguon) {
        Objects.requireNonNull(nguon, "nguon không được null");
        StringBuilder sb = new StringBuilder();
        sb.append("# ma_nguon: ").append(nguon.maNguon()).append('\n');
        sb.append("# ten_nguon: ").append(nguon.tenNguon()).append('\n');
        sb.append("# ma_nha_cung_cap: ").append(nguon.maNhaCungCap()).append('\n');
        sb.append("# che_do: ").append(nguon.cheDo().getMa()).append('\n');
        sb.append("# la_mo_phong: ").append(nguon.laMoPhong()).append('\n');
        sb.append("# nhan_mo_phong: ").append(nguon.nhanMoPhong() != null ? nguon.nhanMoPhong() : "").append('\n');
        sb.append("# tu_luc_utc: ").append(nguon.tuLuc()).append('\n');
        sb.append("# den_luc_utc: ").append(nguon.denLuc()).append('\n');
        sb.append("# moc_chot_utc: ").append(nguon.mocChot()).append('\n');
        sb.append("# trang_thai_nguon: ").append(nguon.trangThaiNguon().getMa()).append('\n');
        if (nguon.lyDoThieuNguon() != null && !nguon.lyDoThieuNguon().isBlank()) {
            sb.append("# ly_do_thieu_nguon: ").append(nguon.lyDoThieuNguon().replace('\n', ' ').replace('\r', ' ')).append('\n');
        }
        sb.append("# tong_so_khoan_thu_thanh_cong: ").append(nguon.tongSoKhoanThuThanhCong()).append('\n');
        sb.append("# tong_so_tien_vnd: ").append(nguon.tongSoTienVnd().toPlainString()).append('\n');
        sb.append("# checksum_sha256: ").append(nguon.checksumSha256()).append('\n');
        sb.append(CSV_HEADER).append('\n');

        for (KhoanThuDoiSoatDocLap row : nguon.danhSachKhoanThu()) {
            sb.append(csvCell(row.maThuTienCong())).append(',')
                    .append(csvCell(row.maYeuCauNap())).append(',')
                    .append(csvCell(row.maPhienCong())).append(',')
                    .append(csvCell(row.soTienVnd().toPlainString())).append(',')
                    .append(csvCell(row.donViTienTe())).append(',')
                    .append(csvCell(row.trangThaiTaiCong().getMa())).append(',')
                    .append(csvCell(row.thoiDiemThanhToanTaiCong().toString())).append(',')
                    .append(csvCell(String.valueOf(row.daGuiCallback()))).append(',')
                    .append(csvCell(String.valueOf(row.laMoPhong()))).append(',')
                    .append(csvCell(row.nhanNguon())).append(',')
                    .append(csvCell(row.ghiChu()))
                    .append('\n');
        }
        return sb.toString();
    }

    private static String csvCell(String raw) {
        if (raw == null) {
            return "";
        }
        boolean needsQuotes = raw.contains(",") || raw.contains("\"") || raw.contains("\n") || raw.contains("\r");
        if (!needsQuotes) {
            return raw;
        }
        return "\"" + raw.replace("\"", "\"\"") + "\"";
    }
}
