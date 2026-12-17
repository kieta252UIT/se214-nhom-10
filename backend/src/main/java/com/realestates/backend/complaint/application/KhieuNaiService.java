package com.realestates.backend.complaint.application;

import static com.realestates.backend.auth.domain.ThaoTacNghiepVu.KHIEU_NAI_GIAO_DICH;
import static com.realestates.backend.complaint.domain.LoiKhieuNai.khongHopLe;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.complaint.domain.KhieuNaiRepository;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.BoLoc;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.Phieu;
import com.realestates.backend.complaint.domain.LoiKhieuNai;
import com.realestates.backend.complaint.dto.ChiTietKhieuNaiResponse;
import com.realestates.backend.complaint.dto.GuiKhieuNaiRequest;
import com.realestates.backend.complaint.dto.KhieuNaiItemResponse;
import com.realestates.backend.complaint.dto.TrangKhieuNaiResponse;
import com.realestates.backend.listing.domain.ChuanHoaJson;
import com.realestates.backend.wallet.domain.DieuChinhViRepository;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class KhieuNaiService {
    private static final Set<String> TRANG_THAI = Set.of("cho_giai_quyet", "da_chap_thuan", "da_tu_choi");
    private final CurrentPermissionAndCsrfService quyen;
    private final KhieuNaiRepository repo;
    private final DieuChinhViRepository dieuChinh;
    private final Clock clock = Clock.systemUTC();

    public record KetQua<T>(T body, boolean phatLai) {}

    public KhieuNaiService(CurrentPermissionAndCsrfService quyen, KhieuNaiRepository repo,
                           DieuChinhViRepository dieuChinh) {
        this.quyen = quyen;
        this.repo = repo;
        this.dieuChinh = dieuChinh;
    }

    public KetQua<ChiTietKhieuNaiResponse> gui(String cookie, String key, Map<String, Object> body) {
        return quyen.thucThiGhiCoKiemLaiQuyenTrongTransaction(cookie, KHIEU_NAI_GIAO_DICH, null, null, body, user -> {
            kiemTraKhoa(key);
            GuiKhieuNaiRequest yc = docYeuCau(body);
            String lyDo = yc.lyDo();
            String canCu = yc.canCuBoSung();
            List<UUID> ids = yc.anhBangChungIds();
            String bam = ChuanHoaJson.bamYeuCau("POST", "/api/me/complaints",
                    Arrays.asList(yc.giaoDichGocId(), lyDo, ids, yc.phieuTruocId(), canCu));
            UUID chu = user.getTaiKhoanId();
            var cu = repo.phatLaiPhieu(chu, key);
            if (cu.isPresent()) {
                if (!bam.equals(cu.get().bam())) {
                    throw LoiKhieuNai.xungDot();
                }
                return new KetQua<>(chiTiet(cu.get(), user.getEmail()), true);
            }
            var goc = repo.giaoDichCua(chu, yc.giaoDichGocId()).orElseThrow(LoiKhieuNai::khongTimThay);
            List<Phieu> truoc = repo.khoaPhieuCungGoc(chu, goc.id());
            if (truoc.stream().anyMatch(p -> "cho_giai_quyet".equals(p.trangThai()))) {
                throw LoiKhieuNai.dangCho();
            }
            if ((!truoc.isEmpty() || yc.phieuTruocId() != null)
                    && truoc.stream().noneMatch(p -> p.id().equals(yc.phieuTruocId()))) {
                throw khongHopLe("Cần liên kết phiếu đã giải quyết của cùng giao dịch.");
            }
            Phieu moi = new Phieu(UUID.randomUUID(), chu, goc, yc.phieuTruocId(), lyDo, canCu, key, bam,
                    clock.instant().truncatedTo(ChronoUnit.MICROS), "cho_giai_quyet", null, null, null, 0, ids.size());
            repo.taoVaGanAnh(moi, ids, clock);
            return new KetQua<>(chiTiet(moi, user.getEmail()), false);
        });
    }

    public TrangKhieuNaiResponse danhSach(String cookie, int trang, int kichThuoc, String trangThai, UUID goc) {
        var user = quyen.kiemTraQuyenThaoTac(cookie, KHIEU_NAI_GIAO_DICH, null, null);
        kiemTraTrang(trang, kichThuoc, trangThai);
        BoLoc loc = new BoLoc(user.getTaiKhoanId(), goc, trangThai);
        Map<UUID, Long> daBu = new HashMap<>();
        var noiDung = repo.danhSach(loc, (long) trang * kichThuoc, kichThuoc).stream()
                .map(p -> tomTat(p, user.getEmail(), daBu.computeIfAbsent(p.goc().id(), this::tongBu))).toList();
        return new TrangKhieuNaiResponse(noiDung, trang, kichThuoc, repo.dem(loc));
    }

    public ChiTietKhieuNaiResponse doc(String cookie, UUID id) {
        var user = quyen.kiemTraQuyenThaoTac(cookie, KHIEU_NAI_GIAO_DICH, null, null);
        return chiTiet(repo.timPhieu(user.getTaiKhoanId(), id).orElseThrow(LoiKhieuNai::khongTimThay), user.getEmail());
    }

    static void kiemTraTrang(int trang, int kichThuoc, String trangThai) {
        if (trang < 0 || kichThuoc < 1 || kichThuoc > 100 || (trangThai != null && !TRANG_THAI.contains(trangThai))) {
            throw khongHopLe("Tham số phân trang hoặc trạng thái không hợp lệ.");
        }
    }

    private long tongBu(UUID goc) {
        return dieuChinh.tongDaBuThietHai(goc).longValueExact();
    }

    ChiTietKhieuNaiResponse chiTiet(Phieu p, String email) {
        long tong = tongBu(p.goc().id());
        var anh = repo.anhCuaPhieu(p.id()).stream().map(AnhKhieuNaiService::metadata).toList();
        var lichSu = repo.danhSach(new BoLoc(p.chu(), p.goc().id(), null), 0, Integer.MAX_VALUE).stream()
                .filter(k -> !k.id().equals(p.id())).map(k -> tomTat(k, email, tong)).toList();
        return new ChiTietKhieuNaiResponse(p.id(), p.goc().id(), p.goc().loai(), p.goc().soTien(), p.chu(),
                email, p.truoc(), p.trangThai(), p.lyDo(), p.canCu(), anh, p.goc().soTien(),
                tong, Math.max(0, p.goc().soTien() - tong), p.daBu(), p.lyDoQuyetDinh(), p.nguoiQuyetDinh(),
                p.quyetDinhLuc(), p.taoLuc(), lichSu);
    }

    static KhieuNaiItemResponse tomTat(Phieu p, String email, long tong) {
        return new KhieuNaiItemResponse(p.id(), p.goc().id(), p.goc().loai(), p.goc().soTien(), p.chu(),
                email, p.truoc(), p.trangThai(), p.lyDo(), p.canCu(), null, p.daBu(), tong, p.lyDoQuyetDinh(),
                p.soAnh(), p.taoLuc(), p.quyetDinhLuc());
    }

    static void kiemTraKhoa(String key) {
        if (key == null || key.codePoints().allMatch(KhieuNaiService::trang)
                || key.codePointCount(0, key.length()) < 8 || key.codePointCount(0, key.length()) > 128) {
            throw khongHopLe("Idempotency-Key phải có từ 8 đến 128 ký tự.");
        }
    }

    private static GuiKhieuNaiRequest docYeuCau(Map<String, Object> body) {
        if (!(body.get("lyDo") instanceof String lyDo)
                || (body.get("canCuBoSung") != null && !(body.get("canCuBoSung") instanceof String))) {
            throw khongHopLe("Lý do và căn cứ phải là văn bản.");
        }
        if (!(body.get("anhBangChungIds") instanceof List<?> anh) || anh.isEmpty() || anh.size() > 5) {
            throw khongHopLe("Cần từ 1 đến 5 ảnh bằng chứng.");
        }
        List<UUID> ids = anh.stream().map(KhieuNaiService::uuid).toList();
        if (ids.stream().distinct().count() != ids.size()) {
            throw khongHopLe("Các ảnh bằng chứng phải khác nhau.");
        }
        UUID truoc = body.get("phieuTruocId") == null ? null : uuid(body.get("phieuTruocId"));
        return new GuiKhieuNaiRequest(uuid(body.get("giaoDichGocId")), vanBan(lyDo, 10), ids, truoc,
                vanBan((String) body.get("canCuBoSung"), truoc == null ? 0 : 1));
    }

    private static UUID uuid(Object value) {
        if (value instanceof String s && s.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")) {
            return UUID.fromString(s);
        }
        throw khongHopLe("Mã giao dịch, phiếu hoặc ảnh phải là UUID hợp lệ.");
    }

    static String vanBan(String s, int toiThieu) {
        s = s == null ? "" : s;
        int dau = 0;
        int cuoi = s.length();
        while (dau < cuoi && trang(s.codePointAt(dau))) {
            dau += Character.charCount(s.codePointAt(dau));
        }
        while (cuoi > dau && trang(s.codePointBefore(cuoi))) {
            cuoi -= Character.charCount(s.codePointBefore(cuoi));
        }
        int n = s.codePointCount(dau, cuoi);
        if (n < toiThieu || n > 2000 || s.indexOf(0) >= 0) {
            throw khongHopLe("Nội dung phải có từ " + toiThieu + " đến 2.000 ký tự hợp lệ.");
        }
        return n == 0 ? null : s.substring(dau, cuoi);
    }

    private static boolean trang(int c) {
        return c == 0x0085 || Character.isWhitespace(c) || Character.isSpaceChar(c);
    }
}
