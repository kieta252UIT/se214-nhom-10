package com.realestates.backend.notification.application;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.dto.FieldErrorItem;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.notification.domain.ThongBaoRepository;
import com.realestates.backend.notification.dto.ThongBao;
import com.realestates.backend.notification.dto.TrangThongBao;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

@Service
public class ThongBaoService {

    private static final String DU_LIEU_KHONG_HOP_LE = "DU_LIEU_KHONG_HOP_LE";
    private static final int TRANG_TOI_DA = 10_000;
    private static final int KICH_THUOC_MAC_DINH = 20;
    private static final int KICH_THUOC_TOI_DA = 50;

    private final CurrentPermissionAndCsrfService quyen;
    private final ThongBaoRepository repository;

    public ThongBaoService(CurrentPermissionAndCsrfService quyen, ThongBaoRepository repository) {
        this.quyen = quyen;
        this.repository = repository;
    }

    public TrangThongBao danhSach(String cookie, String rawTrang, String rawKichThuoc) {
        UUID nguoiNhanId = quyen.kiemTraQuyenThaoTac(cookie, ThaoTacNghiepVu.XEM_THONG_BAO_CUA_TOI, null, null)
                .getTaiKhoanId();
        int trang = docSo(rawTrang, "trang", 0, 0, TRANG_TOI_DA);
        int kichThuoc = docSo(rawKichThuoc, "kichThuoc", KICH_THUOC_MAC_DINH, 1, KICH_THUOC_TOI_DA);
        List<ThongBao> rows;
        try {
            rows = repository.docCuaNguoiNhan(nguoiNhanId, trang * kichThuoc, kichThuoc + 1);
        } catch (DataAccessException ex) {
            throw new AuthProviderUnavailableException("Không thể tải thông báo lúc này. Vui lòng thử lại sau.", ex);
        }
        boolean coTrangTiep = rows.size() > kichThuoc;
        List<ThongBao> noiDung = coTrangTiep ? rows.subList(0, kichThuoc) : rows;
        return new TrangThongBao(List.copyOf(noiDung), trang, kichThuoc, coTrangTiep && trang < TRANG_TOI_DA);
    }

    private static int docSo(String raw, String truong, int macDinh, int toiThieu, int toiDa) {
        if (raw == null) {
            return macDinh;
        }
        if (raw.matches("[0-9]{1,9}")) {
            int giaTri = Integer.parseInt(raw);
            if (giaTri >= toiThieu && giaTri <= toiDa) {
                return giaTri;
            }
        }
        throw new AuthValidationException(DU_LIEU_KHONG_HOP_LE, "Tham số phân trang không hợp lệ.",
                List.of(new FieldErrorItem(truong, DU_LIEU_KHONG_HOP_LE,
                        "Phải là số nguyên từ " + toiThieu + " đến " + toiDa + ".")));
    }
}
