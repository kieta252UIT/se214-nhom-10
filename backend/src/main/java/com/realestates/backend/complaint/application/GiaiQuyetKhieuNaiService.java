package com.realestates.backend.complaint.application;

import static com.realestates.backend.auth.domain.ThaoTacNghiepVu.GIAI_QUYET_KHIEU_NAI;
import static com.realestates.backend.complaint.domain.LoiKhieuNai.khongHopLe;

import com.realestates.backend.admin.domain.QuanTriTaiKhoanRepository;
import com.realestates.backend.admin.dto.KetQuaQuyetDinhKhieuNaiResponse;
import com.realestates.backend.admin.dto.QuyetDinhKhieuNaiRequest;
import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.application.KhoCoGiaoDich;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.exception.InsufficientPermissionException;
import com.realestates.backend.complaint.domain.KhieuNaiRepository;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.Phieu;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.QuyetDinh;
import com.realestates.backend.complaint.domain.LoiKhieuNai;
import com.realestates.backend.complaint.dto.ChiTietKhieuNaiResponse;
import com.realestates.backend.complaint.dto.TrangKhieuNaiResponse;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.wallet.domain.DieuChinhViRepository;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTu;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/** UC-23. Mọi lệnh quyết định dùng chung khóa chủ ví với UC-24. */
@Service
public class GiaiQuyetKhieuNaiService {
    private static final Set<String> TRUONG = Set.of("quyetDinh", "lyDo", "soTienBuVnd");
    private final CurrentPermissionAndCsrfService quyen;
    private final KhieuNaiRepository repo;
    private final KhieuNaiService doc;
    private final TaiKhoanRepository taiKhoan;
    private final ViDienTuRepository vi;
    private final GiaoDichViRepository so;
    private final DieuChinhViRepository bu;
    private final QuanTriTaiKhoanRepository audit;
    private final ObjectMapper json;
    private final TransactionOperations giaoDichDoc;
    private final Object khoaPhieuVaTongBu;
    private final Clock clock = Clock.systemUTC();

    public GiaiQuyetKhieuNaiService(CurrentPermissionAndCsrfService quyen, KhieuNaiRepository repo,
            KhieuNaiService doc, TaiKhoanRepository taiKhoan, ViDienTuRepository vi, GiaoDichViRepository so,
            DieuChinhViRepository bu, QuanTriTaiKhoanRepository audit, ObjectMapper json) {
        this.quyen = quyen;
        this.repo = repo;
        this.doc = doc;
        this.taiKhoan = taiKhoan;
        this.vi = vi;
        this.so = so;
        this.bu = bu;
        this.audit = audit;
        this.json = json;
        var ds = KhoCoGiaoDich.nguonDuLieuCua(taiKhoan);
        this.khoaPhieuVaTongBu = ds == null ? new Object() : null;
        if (ds == null) {
            this.giaoDichDoc = TransactionOperations.withoutTransaction();
        } else {
            // Phiếu và tổng bù phải cùng một thời điểm, kể cả khi Admin khác vừa duyệt xong.
            var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
            tx.setReadOnly(true);
            tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
            this.giaoDichDoc = tx;
        }
    }

    // Trong bộ nhớ, giữ cùng một khóa từ lúc đọc phiếu đến khi có tổng bù.
    // Luồng ghi chỉ lấy khóa này sau khóa chủ ví dùng chung với điều chỉnh ví.
    private <T> T trongKhoaBoNho(Supplier<T> thaoTac) {
        if (khoaPhieuVaTongBu == null) {
            return thaoTac.get();
        }
        synchronized (khoaPhieuVaTongBu) {
            return thaoTac.get();
        }
    }

    private <T> T docNhatQuan(Supplier<T> doc) {
        return giaoDichDoc.execute(tx -> trongKhoaBoNho(doc));
    }

    public TrangKhieuNaiResponse danhSach(String cookie, int trang, int kichThuoc, String trangThai, String tuKhoa) {
        quyen.kiemTraQuyenThaoTac(cookie, GIAI_QUYET_KHIEU_NAI, null, null);
        KhieuNaiService.kiemTraTrang(trang, kichThuoc, trangThai);
        if (tuKhoa != null && tuKhoa.indexOf(0) >= 0) {
            throw khongHopLe("Từ khóa không được chứa ký tự NUL.");
        }
        return docNhatQuan(() -> {
            var kq = repo.trangQuanTri(trangThai, tuKhoa == null ? "" : tuKhoa.strip(), (long) trang * kichThuoc, kichThuoc);
            var tong = bu.tongDaBuTheoTrang(kq.dong().stream().map(d -> d.phieu().goc().id()).distinct().toList());
            var dong = kq.dong().stream().map(d -> KhieuNaiService.tomTat(d.phieu(), d.email(),
                    tong.getOrDefault(d.phieu().goc().id(), 0L))).toList();
            return new TrangKhieuNaiResponse(dong, trang, kichThuoc, kq.tong());
        });
    }

    public ChiTietKhieuNaiResponse chiTiet(String cookie, UUID id) {
        quyen.kiemTraQuyenThaoTac(cookie, GIAI_QUYET_KHIEU_NAI, null, null);
        return docNhatQuan(() -> {
            UUID chu = repo.chuPhieu(id).orElseThrow(LoiKhieuNai::khongTimThay);
            var p = repo.timPhieu(chu, id).orElseThrow(LoiKhieuNai::khongTimThay);
            return doc.chiTiet(p, taiKhoan.findById(chu).orElseThrow(LoiKhieuNai::khongTimThay).getEmail());
        });
    }

    public KetQuaQuyetDinhKhieuNaiResponse quyetDinh(String cookie, UUID id, String key,
            Supplier<Map<String, Object>> docBody) {
        quyen.kiemTraQuyenThaoTac(cookie, GIAI_QUYET_KHIEU_NAI, null, null);
        KhieuNaiService.kiemTraKhoa(key);
        var body = docBody.get();
        var yc = docYeuCau(body);
        String bam = ChuanHoaJson.bamYeuCau("POST", "/api/admin/complaints/" + id + "/decision",
                Arrays.asList(yc.quyetDinh(), yc.soTienBuVnd(), yc.lyDo()));
        // Đọc trước đúng mã chủ để khóa tài khoản theo thứ tự. Không tin trạng thái phiếu ở bước này.
        UUID chu = repo.chuPhieu(id).orElseThrow(LoiKhieuNai::khongTimThay);
        return quyen.thucThiGhiNhieuTaiKhoanCoKiemLaiQuyenTrongTransaction(cookie, GIAI_QUYET_KHIEU_NAI,
                List.of(chu), null, null, CurrentPermissionAndCsrfService::kiemTraKhongCoTruongTuKhaiBiCam,
                body, (admin, daKhoa) -> vi.thucThiTrongKhoaTaiKhoan(chu,
                        () -> trongKhoaBoNho(() -> xuLy(admin.getTaiKhoanId(), chu, id, key, bam, yc))));
    }

    private KetQuaQuyetDinhKhieuNaiResponse xuLy(UUID admin, UUID chu, UUID id, String key, String bam,
            QuyetDinhKhieuNaiRequest yc) {
        if (admin.equals(chu)) {
            throw new InsufficientPermissionException();
        }
        var cu = repo.phatLaiQuyetDinh(admin, key);
        if (cu.isPresent()) {
            if (!bam.equals(cu.get().bam())) {
                throw LoiKhieuNai.xungDot();
            }
            return json.readValue(cu.get().ketQuaJson(), KetQuaQuyetDinhKhieuNaiResponse.class);
        }

        // S3-03: chỉ đọc sổ. Khóa ví trước phiếu, rồi kiểm lại phiếu và phần còn được bù.
        var goc = repo.timPhieu(chu, id).orElseThrow(LoiKhieuNai::khongTimThay).goc();
        var gd = bu.docGiaoDichGoc(goc.vi(), goc.id());
        ViDienTu truoc = vi.findByIdForUpdate(goc.vi()).filter(v -> v.taiKhoanId().equals(chu))
                .orElseThrow(LoiKhieuNai::khongTimThay);
        Phieu p = repo.khoaPhieu(chu, id).filter(k -> k.goc().equals(goc)).orElseThrow(LoiKhieuNai::khongTimThay);
        if (!"cho_giai_quyet".equals(p.trangThai())) {
            throw LoiKhieuNai.daXuLy();
        }
        boolean chapThuan = "da_chap_thuan".equals(yc.quyetDinh());
        // docGiaoDichGoc chỉ trả giao dịch thành công của ví. Không bù trên khoản cộng, kể cả hoan_tien.
        if (chapThuan && gd.filter(g -> "tru".equals(g.chieuBienDong())).isEmpty()) {
            throw LoiKhieuNai.trangThaiSai("Chỉ bồi hoàn cho giao dịch trừ tiền thành công.");
        }
        long daBu = bu.tongDaBuThietHai(goc.id()).longValueExact();
        long tien = chapThuan ? yc.soTienBuVnd() : 0L;
        long conLai = Math.max(0L, goc.soTien() - daBu);
        if (tien > conLai) {
            throw LoiKhieuNai.vuotThietHai();
        }
        Instant luc = clock.instant().truncatedTo(ChronoUnit.MICROS);
        BigDecimal soTien = BigDecimal.valueOf(tien);
        ViDienTu sau = chapThuan ? truoc.congTien(soTien, luc) : truoc;
        if (chapThuan && sau.soDuVnd().compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) > 0) {
            throw LoiKhieuNai.trangThaiSai("Số dư sau bồi hoàn vượt giới hạn int64.");
        }
        UUID hoanId = chapThuan ? UUID.randomUUID() : null;
        var kq = new KetQuaQuyetDinhKhieuNaiResponse(id, yc.quyetDinh(), tien, daBu + tien, conLai - tien,
                hoanId, chapThuan ? sau.soDuVnd().longValueExact() : null, luc);
        String ketQua = json.writeValueAsString(kq);
        var banDau = Map.of("phieuId", id, "trangThai", p.trangThai(), "soDuVnd", truoc.soDuVnd(),
                "tongDaBuGiaoDichGocVnd", daBu, "giaoDichGocId", goc.id());
        String thayDoi = json.writeValueAsString(Map.of("truoc", banDau, "sau", kq));
        var q = new QuyetDinh(admin, key, bam, yc.quyetDinh(), yc.lyDo(), luc, tien, ketQua);
        if (chapThuan) {
            var hoan = new GiaoDichVi(hoanId, goc.vi(), "hoan_tien", "thanh_cong", "cong", soTien,
                    truoc.soDuVnd(), sau.soDuVnd(), admin + ":" + key, bam, ketQua, goc.id(), null, luc, yc.lyDo());
            vi.save(sau);
            so.save(hoan);
            bu.luuBoiHoan(id, admin, hoan);
        }
        audit.ghiNhatKyTaiKhoanTrongGiaoDich(admin, chu, chapThuan ? "chap_thuan_khieu_nai" : "tu_choi_khieu_nai",
                thayDoi, yc.lyDo(), luc);
        repo.ghiQuyetDinh(p, q);
        return kq;
    }

    private static QuyetDinhKhieuNaiRequest docYeuCau(Map<String, Object> body) {
        if (body == null || !TRUONG.containsAll(body.keySet()) || !(body.get("lyDo") instanceof String lyDo)) {
            throw khongHopLe("Kiểm tra các trường quyết định và lý do.");
        }
        String lyDoSach = KhieuNaiService.vanBan(lyDo, 5);
        Object tien = body.get("soTienBuVnd");
        if ("da_tu_choi".equals(body.get("quyetDinh")) && tien == null) {
            return new QuyetDinhKhieuNaiRequest("da_tu_choi", null, lyDoSach);
        }
        if ("da_chap_thuan".equals(body.get("quyetDinh")) && (tien instanceof Integer || tien instanceof Long)
                && ((Number) tien).longValue() > 0) {
            return new QuyetDinhKhieuNaiRequest("da_chap_thuan", ((Number) tien).longValue(), lyDoSach);
        }
        throw khongHopLe("Chấp thuận cần số tiền nguyên dương. Từ chối phải để trống số tiền.");
    }
}
