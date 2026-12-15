package com.realestates.backend.report.application;

import java.util.concurrent.atomic.AtomicReference;
import org.springframework.scheduling.annotation.Scheduled;
import java.time.Instant;
import com.realestates.backend.report.domain.KiemTraDauVaoBaoCao;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.MaTranQuyenSprint2;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.ThaoTacNghiepVu;
import com.realestates.backend.auth.dto.FieldErrorItem;
import com.realestates.backend.auth.exception.AccountLockedException;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.exception.AuthValidationException;
import com.realestates.backend.auth.exception.EmailNotVerifiedException;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.auth.exception.UnauthenticatedSessionException;
import com.realestates.backend.listing.application.AnhDoc;
import com.realestates.backend.listing.application.AnhStoragePort;
import com.realestates.backend.listing.domain.DinhDangAnh;
import com.realestates.backend.listing.domain.KiemTraAnh;
import com.realestates.backend.listing.dto.AnhTamKetQua;
import com.realestates.backend.report.domain.AnhBangChungRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class AnhBangChungService {

    public record TepTaiLen(byte[] noiDung, String mimeKhaiBao) {}

    public static final String TRUONG_TEP = "tep";
    private static final String LOI_DU_LIEU = "DU_LIEU_KHONG_HOP_LE";
    private static final String LOI_KHO_ANH = "Kho ảnh bằng chứng đang tạm gián đoạn. Vui lòng thử lại sau.";
    private static final ThaoTacNghiepVu TAI_ANH = ThaoTacNghiepVu.TAI_ANH_BANG_CHUNG_BAO_CAO;
    private static final Logger log = LoggerFactory.getLogger(AnhBangChungService.class);

    private final CurrentPermissionAndCsrfService quyen;
    private final AnhBangChungRepository repository;
    private final AnhStoragePort storage;

    private static final int LO_DON_ANH = 100;

    public AnhBangChungService(CurrentPermissionAndCsrfService quyen, AnhBangChungRepository repository,
                               AnhBangChungStorage storage) {
        this.quyen = quyen;
        this.repository = repository;
        this.storage = storage.port();
    }

    public AnhTamKetQua taiAnh(String cookie, Supplier<TepTaiLen> docTep) {
        quyen.kiemTraQuyenThaoTac(cookie, TAI_ANH, null, null);
        TepTaiLen tep = docTep.get();
        DinhDangAnh dinhDang = kiemTraTep(tep);
        UUID id = UUID.randomUUID();
        String khoa = "reports/" + id + "." + dinhDang.getDuoiTep();
        // Ghi khóa tệp trước khi gọi kho: xác nhận và xóa bù có cùng lỗi thì tác vụ dọn vẫn biết tệp cần xóa.
        AtomicReference<AnhBangChungRepository.AnhTam> banGhi = new AtomicReference<>();
        ghiCoKiemQuyen(cookie, principal -> {
            var anh = new AnhBangChungRepository.AnhTam(
                    id, principal.getTaiKhoanId(), khoa, dinhDang.getMimeType(), tep.noiDung().length);
            repository.ghiAnhChoTai(anh);
            banGhi.set(anh);
        });
        try {
            storage.luu(khoa, tep.noiDung(), dinhDang.getMimeType());
            ghiCoKiemQuyen(cookie, principal -> {
                if (!repository.xacNhanDaTai(id)) {
                    throw new IllegalStateException("Ảnh đã quá hạn trước khi tải xong.");
                }
            });
        } catch (RuntimeException ex) {
            boAnhChoTai(banGhi.get(), ex);
            throw ex;
        }

        return new AnhTamKetQua(id, MaTranQuyenSprint2.ANH_TAM, dinhDang.getMimeType(),
                tep.noiDung().length, "/api/report-images/" + id + "/content");
    }

    @Scheduled(
            fixedDelayString = "${app.images.cleanup-interval-ms:300000}",
            initialDelayString = "${app.images.cleanup-initial-delay-ms:60000}"
    )
    public void donDepAnhBangChungDinhKy() {
        try {
            donDepAnhQuaHan(Instant.now());
        } catch (RuntimeException ex) {
            log.warn("Lỗi định kỳ khi dọn ảnh bằng chứng: {}", ex.getMessage());
        }
    }

    /** Xóa tệp và bản ghi ảnh chưa gắn đã quá hạn; tệp xóa lỗi thì giữ bản ghi để lần sau thử lại. */
    public int donDepAnhQuaHan(Instant moc) {
        repository.danhDauAnhQuaHanChoDon(moc.minus(KiemTraDauVaoBaoCao.TTL_ANH_TAM));
        int soDaDon = 0;
        int soLoi = 0;
        List<AnhBangChungRepository.AnhChoDon> lo;
        do {
            // Bỏ qua các tệp vừa xóa lỗi để chúng không chặn những ảnh xếp sau.
            lo = repository.layAnhChoDon(LO_DON_ANH, soLoi);
            for (AnhBangChungRepository.AnhChoDon anh : lo) {
                try {
                    storage.xoaNeuTonTai(anh.khoaTep());
                    repository.xoaAnhChoDon(anh.id());
                    soDaDon++;
                } catch (RuntimeException ex) {
                    soLoi++;
                    log.warn("Chưa dọn được ảnh bằng chứng {}: {}", anh.id(), ex.getMessage());
                }
            }
        } while (lo.size() == LO_DON_ANH);
        return soDaDon;
    }

    public Optional<AnhDoc> docAnh(UUID id, String cookie) {
        var principal = quyen.phanGiaiPrincipalTuyChonChoYeuCauCongKhai(cookie);
        if (principal.isEmpty()) {
            return Optional.empty();
        }
        Optional<AnhBangChungRepository.AnhDeDoc> anh;
        try {
            anh = repository.timAnhDeDoc(id);
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(LOI_KHO_ANH, ex);
        }
        return anh.filter(item -> MaTranQuyenSprint2.duocPhepDocAnhBangChungBaoCao(
                        item.quyenTruyCap(), principal.get()))
                .map(item -> new AnhDoc(item.mimeType(), storage.doc(item.khoaTep())));
    }

    private static DinhDangAnh kiemTraTep(TepTaiLen tep) {
        if (tep.noiDung() == null || !KiemTraAnh.kichThuocHopLe(tep.noiDung().length)) {
            throw loiTep("Tệp ảnh phải có kích thước từ 1 đến 10.000.000 byte.");
        }
        DinhDangAnh dinhDang = KiemTraAnh.nhanDang(tep.noiDung())
                .orElseThrow(() -> loiTep("Chỉ chấp nhận ảnh JPEG, PNG hoặc WebP."));
        if (!dinhDang.getMimeType().equalsIgnoreCase(tep.mimeKhaiBao())) {
            throw loiTep("Kiểu MIME của tệp không khớp với nội dung ảnh.");
        }
        if (KiemTraAnh.giaiMaCoGioiHan(tep.noiDung()).isEmpty()) {
            throw loiTep("Ảnh bị lỗi hoặc vượt giới hạn kích thước điểm ảnh.");
        }
        return dinhDang;
    }

    public static AuthValidationException loiTep(String thongDiep) {
        return new AuthValidationException(LOI_DU_LIEU, thongDiep,
                List.of(new FieldErrorItem(TRUONG_TEP, LOI_DU_LIEU, thongDiep)));
    }

    private void ghiCoKiemQuyen(String cookie, Consumer<PrincipalPhienHienTai> thaoTac) {
        try {
            quyen.thucThiGhiCoKiemLaiQuyenTrongTransaction(cookie, TAI_ANH, null, null, null, principal -> {
                thaoTac.accept(principal);
                return null;
            });
        } catch (UnauthenticatedSessionException | InsufficientPermissionException | AccountLockedException
                | EmailNotVerifiedException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new AuthProviderUnavailableException(LOI_KHO_ANH, ex);
        }
    }

    /** Xóa bù ngay khi được; lỗi ở bất kỳ bước nào thì bản ghi còn lại để tác vụ dọn xử lý sau. */
    private void boAnhChoTai(AnhBangChungRepository.AnhTam anh, RuntimeException loiGoc) {
        try {
            var ketQua = repository.boAnhChoTai(anh);
            if (!ketQua.tepKhongConDung()) {
                return;
            }
            // Vẫn thử xóa dù không ghi được hàng chờ dọn: tệp đã chắc chắn không còn được dùng.
            storage.xoaNeuTonTai(anh.khoaTep());
            ketQua.hangChoDonId().ifPresent(repository::xoaAnhChoDon);
        } catch (RuntimeException ex) {
            loiGoc.addSuppressed(ex);
            log.warn("Không thể xóa bù ảnh bằng chứng {}", anh.khoaTep(), ex);
        }
    }
}
