package com.realestates.backend.complaint.application;

import static com.realestates.backend.auth.domain.ThaoTacNghiepVu.KHIEU_NAI_GIAO_DICH;
import static com.realestates.backend.complaint.domain.KhieuNaiRepository.HAN_ANH;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.complaint.application.KhieuNaiService.KetQua;
import com.realestates.backend.complaint.domain.KhieuNaiRepository;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.Anh;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.TepChoDon;
import com.realestates.backend.complaint.domain.LoiKhieuNai;
import com.realestates.backend.complaint.dto.AnhBangChungKhieuNaiResponse;
import com.realestates.backend.listing.application.AnhDoc;
import com.realestates.backend.listing.application.AnhStoragePort;
import com.realestates.backend.listing.domain.KiemTraAnh;
import com.realestates.backend.report.application.AnhBangChungStorage;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class AnhKhieuNaiService {
    private static final Logger LOG = LoggerFactory.getLogger(AnhKhieuNaiService.class);
    private static final Duration HAN_CHO_TAI = Duration.ofMinutes(5);
    private final CurrentPermissionAndCsrfService quyen;
    private final KhieuNaiRepository repo;
    private final AnhStoragePort kho;
    private final Clock clock = Clock.systemUTC();
    private final Set<String> dangTai = ConcurrentHashMap.newKeySet();

    public record Tep(String ten, byte[] bytes) {}

    public AnhKhieuNaiService(CurrentPermissionAndCsrfService quyen, KhieuNaiRepository repo,
                             AnhBangChungStorage storage) {
        this.quyen = quyen;
        this.repo = repo;
        this.kho = storage.port();
    }

    public KetQua<AnhBangChungKhieuNaiResponse> tai(String cookie, String key, Supplier<Tep> docTep) {
        quyen.kiemTraQuyenThaoTac(cookie, KHIEU_NAI_GIAO_DICH, null, null);
        KhieuNaiService.kiemTraKhoa(key);
        Tep tep = docTep.get();
        if (tep.ten() != null && tep.ten().indexOf(0) >= 0) {
            throw LoiKhieuNai.khongHopLe("Tên tệp chứa ký tự không hợp lệ.");
        }
        byte[] bytes = tep.bytes();
        if (bytes.length > KiemTraAnh.KICH_THUOC_TOI_DA_BYTE) {
            throw LoiKhieuNai.quaLon();
        }
        var dinhDang = KiemTraAnh.nhanDang(bytes).orElseThrow(LoiKhieuNai::anhKhongHopLe);
        // Chỉ giải mã để kiểm tra. Băm và lưu nguyên tệp bằng chứng.
        if (KiemTraAnh.giaiMaCoGioiHan(bytes).isEmpty()) {
            throw LoiKhieuNai.anhKhongHopLe();
        }
        String bam = sha256(bytes);
        UUID id = UUID.randomUUID();
        String ten = tep.ten() == null || tep.ten().isBlank() ? id + "." + dinhDang.getDuoiTep() : tep.ten();
        String khoa = "complaints/" + id + "." + dinhDang.getDuoiTep();
        Anh anh = quyen.thucThiGhiCoKiemLaiQuyenTrongTransaction(cookie, KHIEU_NAI_GIAO_DICH, null, null, null, user -> {
            UUID chu = user.getTaiKhoanId();
            Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            var cu = repo.phatLaiAnh(chu, key);
            if (cu.isPresent()) {
                Anh a = cu.get();
                // Hàng chờ dọn từ phiên bản cũ có thể vẫn giữ mã của người dùng.
                if ("cho_don".equals(a.trangThai())) {
                    repo.choDonSauLoi(a, a.taoLuc());
                } else if (!bam.equals(a.sha256())) {
                    throw LoiKhieuNai.xungDot();
                } else if ("cho_tai".equals(a.trangThai())) {
                    if (a.taoLuc().plus(HAN_CHO_TAI).isAfter(now)) {
                        throw new AuthProviderUnavailableException("Ảnh đang tải lên. Vui lòng thử lại sau.");
                    }
                    // Cùng TX1 với INSERT mới. PUT cũ chỉ có thể xác nhận id cũ hoặc dọn khóa tệp cũ.
                    repo.choDonSauLoi(a, a.taoLuc());
                } else if ("da_gan".equals(a.trangThai()) || a.conTam(now)) {
                    return a;
                } else {
                    throw LoiKhieuNai.anhKhongHopLe();
                }
            }
            Anh moi = new Anh(id, chu, khoa, ten, dinhDang.getMimeType(), bytes.length, bam, key,
                    now, "cho_tai");
            repo.themAnh(moi);
            return moi;
        });
        if (!id.equals(anh.id())) {
            return new KetQua<>(metadata(anh), true);
        }

        dangTai.add(khoa);
        try {
            kho.luu(khoa, bytes, anh.mime());
            quyen.thucThiGhiCoKiemLaiQuyenTrongTransaction(cookie, KHIEU_NAI_GIAO_DICH, null, null, null, user -> {
                if (!anh.chu().equals(user.getTaiKhoanId()) || !repo.xacNhan(id, clock.instant().minus(HAN_ANH))) {
                    throw LoiKhieuNai.anhKhongHopLe();
                }
                return null;
            });
            return new KetQua<>(metadata(anh), false);
        } catch (RuntimeException ex) {
            try {
                Instant lucLoi = clock.instant().truncatedTo(ChronoUnit.MICROS);
                repo.choDonSauLoi(anh, lucLoi).ifPresent(hang -> xoa(hang, lucLoi));
            } catch (RuntimeException loiDon) {
                ex.addSuppressed(loiDon);
                LOG.warn("Cần thử dọn lại ảnh khiếu nại {}", id);
            }
            throw ex;
        } finally {
            dangTai.remove(khoa);
        }
    }

    public AnhDoc doc(String cookie, UUID id) {
        var user = quyen.phanGiaiPrincipalTuyChonChoYeuCauCongKhai(cookie).orElseThrow(LoiKhieuNai::khongTimThay);
        Anh a = repo.timAnh(id).orElseThrow(LoiKhieuNai::khongTimThay);
        boolean daGan = "da_gan".equals(a.trangThai());
        boolean chu = user.getVaiTro() == VaiTroTaiKhoan.NGUOI_DUNG && user.getTaiKhoanId().equals(a.chu());
        if (!(chu && (daGan || a.conTam(clock.instant())))
                && !(daGan && user.getVaiTro() == VaiTroTaiKhoan.QUAN_TRI_VIEN)) {
            throw LoiKhieuNai.khongTimThay();
        }
        return new AnhDoc(a.mime(), kho.doc(a.khoaTep()));
    }

    static AnhBangChungKhieuNaiResponse metadata(Anh a) {
        return new AnhBangChungKhieuNaiResponse(a.id(), a.ten(), a.kichThuoc(), a.mime(),
                "/api/complaint-images/" + a.id() + "/content", a.taoLuc());
    }

    @Scheduled(fixedDelayString = "${app.images.cleanup-interval-ms:300000}",
            initialDelayString = "${app.images.cleanup-initial-delay-ms:60000}")
    public void donDinhKy() {
        donQuaHan(clock.instant());
    }

    public void donQuaHan(Instant moc) {
        repo.danhDauQuaHan(moc.minus(HAN_ANH));
        int boQua = 0;
        List<TepChoDon> lo;
        do {
            lo = repo.choDon(100, boQua);
            for (TepChoDon tep : lo) {
                // Giữ khóa tệp nếu PUT trên máy này chưa kết thúc, kể cả khi DB sắp gián đoạn.
                if (dangTai.contains(tep.khoaTep())) {
                    boQua++;
                    continue;
                }
                try {
                    if (!xoa(tep, moc)) {
                        boQua++;
                    }
                } catch (RuntimeException ex) {
                    boQua++;
                    LOG.warn("Chưa dọn được ảnh khiếu nại {}", tep.id());
                }
            }
        } while (lo.size() == 100);
    }

    private boolean xoa(TepChoDon tep, Instant moc) {
        // Sau timeout, kho có thể chưa ghi xong. Chỉ coi "không thấy" là kết quả cuối sau hạn chờ.
        if (!kho.xoaNeuTonTai(tep.khoaTep()) && tep.taoLuc().plus(HAN_CHO_TAI).isAfter(moc)) {
            return false;
        }
        repo.xoaHangChoDon(tep.id());
        return true;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
