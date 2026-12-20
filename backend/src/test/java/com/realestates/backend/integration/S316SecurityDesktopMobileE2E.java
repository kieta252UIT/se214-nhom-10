package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.infrastructure.InMemoryAnhStorageAdapter;
import com.realestates.backend.report.application.AnhBangChungStorage;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * S3-16: Harness chạy Playwright E2E bảo mật (URL ảnh/bằng chứng, RBAC 403/401, thu hồi phiên,
 * Cookie/CSRF), các luồng thao tác trên giao diện và chụp màn hình Desktop (1366x900) / Mobile (390x844)
 * trên hai trình duyệt Chromium và Firefox.
 */
@EnabledIfEnvironmentVariable(named = "RUN_S316_E2E", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "app.repository.type=postgres",
        "app.payment.mode=mo_phong",
        "server.address=127.0.0.1",
        "server.port=48692",
        "app.security.allowed-origins=http://127.0.0.1:48692",
        "app.security.cookie-secure=false",
        "app.security.session-cookie-name=s316_session",
        "app.security.csrf-cookie-name=s316_csrf"
})
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class S316SecurityDesktopMobileE2E {

    private static final String SESSION_COOKIE = "s316_session";
    private static final int SO_TIN_LUU = 14;
    private static final byte[] PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
    );

    @TestConfiguration
    static class KhoThu {
        @Bean
        @Primary
        AnhBangChungStorage khoAnhThu() {
            return new AnhBangChungStorage(new InMemoryAnhStorageAdapter());
        }
    }

    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @Autowired TaiKhoanRepository taiKhoan;
    @Autowired PhienXacThucRepository phien;
    @Autowired AuthBrowserSessionLifecyclePort session;
    @Autowired AnhBangChungStorage anhBangChungStorage;

    @ParameterizedTest(name = "{0} / {1}")
    @CsvSource({"chromium,desktop", "chromium,mobile", "firefox,desktop", "firefox,mobile"})
    void chayPlaywrightS316(String browser, String viewport) throws Exception {
        Instant now = Instant.now();
        String suffix = viewport + "-" + UUID.randomUUID().toString().substring(0, 8);
        String listingTitle = "Căn hộ S3-16 kiểm thử " + suffix;

        UUID user1Id = UUID.randomUUID();
        UUID user2Id = UUID.randomUUID();
        UUID kdvId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();

        String sUser1 = taoPhien(user1Id, VaiTroTaiKhoan.NGUOI_DUNG, "user1-" + suffix + "@example.test", now);
        String sUser2 = taoPhien(user2Id, VaiTroTaiKhoan.NGUOI_DUNG, "user2-" + suffix + "@example.test", now);
        String sKdv = taoPhien(kdvId, VaiTroTaiKhoan.KIEM_DUYET_VIEN, "kdv-" + suffix + "@example.test", now);
        String sAdmin = taoPhien(adminId, VaiTroTaiKhoan.QUAN_TRI_VIEN, "admin-" + suffix + "@example.test", now);
        // user3 có hai phiên trên hai ngữ cảnh trình duyệt để kiểm khóa tài khoản thu hồi cả hai (Z04).
        UUID user3Id = UUID.randomUUID();
        String sUser3a = taoPhien(user3Id, VaiTroTaiKhoan.NGUOI_DUNG, "user3-" + suffix + "@example.test", now);
        String sUser3b = taoPhienThem(user3Id, now);
        // user4 lưu nhiều hơn một trang tin để kiểm bỏ lưu ở trang sau (F01).
        UUID user4Id = UUID.randomUUID();
        String sUser4 = taoPhien(user4Id, VaiTroTaiKhoan.NGUOI_DUNG, "user4-" + suffix + "@example.test", now);
        UUID yeuCauKhoaId = UUID.randomUUID();
        UUID giaoDich2Id = UUID.randomUUID();
        UUID khieuNai2Id = UUID.randomUUID();
        String lyDoKhieuNai2 = "Khiếu nại S3-16 chờ từ chối " + suffix;

        UUID tinId = UUID.randomUUID();
        UUID phienBanId = UUID.randomUUID();
        UUID baoCaoId = UUID.randomUUID();
        UUID reportImageId = UUID.randomUUID();
        UUID vi1Id = UUID.randomUUID();
        UUID vi2Id = UUID.randomUUID();
        UUID giaoDichId = UUID.randomUUID();
        UUID khieuNaiId = UUID.randomUUID();
        UUID complaintImageId = UUID.randomUUID();

        String reportKeyGoc = "reports/" + reportImageId + "/goc.png";
        String reportKeyHienThi = "reports/" + reportImageId + "/hien-thi.png";
        String complaintKey = "complaints/" + complaintImageId + "/bang-chung.png";
        anhBangChungStorage.port().luu(reportKeyGoc, PNG_BYTES, "image/png");
        anhBangChungStorage.port().luu(reportKeyHienThi, PNG_BYTES, "image/png");
        anhBangChungStorage.port().luu(complaintKey, PNG_BYTES, "image/png");
        String pngSha256 = sha256Hex(PNG_BYTES);

        tx.executeWithoutResult(status -> {
            db.update("""
                    INSERT INTO se214.tin_bat_dong_san
                        (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id, phien_ban_cap_nhat)
                    VALUES (?, ?, 'da_duyet', ?, ?, ?, 0)
                    """, tinId, user2Id, Timestamp.from(now.minusSeconds(300)), phienBanId, phienBanId);
            db.update("""
                    INSERT INTO se214.phien_ban_tin
                        (id, tin_id, so_phien_ban, tieu_de, mo_ta, loai_giao_dich, loai_bds,
                         gia_goc, don_vi_gia, dien_tich_m2, dia_chi, khu_vuc, vi_do, kinh_do,
                         ket_qua_so_bo, ket_qua_kiem_duyet, nguoi_duyet_id, thoi_diem_quyet_dinh, tao_luc)
                    VALUES (?, ?, 1, ?, 'Tin phục vụ kiểm thử E2E S3-16 bảo mật và giao diện.',
                            'ban', 'can_ho', ?, 'vnd_tong', ?, '88 Phước Thiện',
                            'TP. Thủ Đức, TP. Hồ Chí Minh', 10.842100, 106.828600,
                            'dat_so_bo', 'da_duyet', ?, ?, ?)
                    """,
                    phienBanId, tinId, listingTitle,
                    new BigDecimal("3250000000"), new BigDecimal("68.5"),
                    kdvId, Timestamp.from(now.minusSeconds(240)), Timestamp.from(now.minusSeconds(300)));

            db.update("""
                    INSERT INTO se214.bao_cao_vi_pham
                        (id, tin_id, nguoi_gui_id, phien_ban_tham_chieu_id, ly_do, trang_thai, gui_luc)
                    VALUES (?, ?, ?, ?, 'Báo cáo thử nghiệm S3-16', 'cho_xu_ly', ?)
                    """, baoCaoId, tinId, user1Id, phienBanId, Timestamp.from(now.minusSeconds(120)));
            db.update("""
                    INSERT INTO se214.anh_bang_chung
                        (id, nguoi_tai_id, bao_cao_id, khoa_tep_goc, khoa_anh_hien_thi,
                         mime_type, kich_thuoc_byte, thu_tu, trang_thai, tao_luc)
                    VALUES (?, ?, ?, ?, ?, 'image/png', ?, 1, 'da_gan', ?)
                    """, reportImageId, user1Id, baoCaoId, reportKeyGoc, reportKeyHienThi,
                    PNG_BYTES.length, Timestamp.from(now.minusSeconds(120)));

            db.update("INSERT INTO se214.vi_dien_tu(id, tai_khoan_id, so_du_vnd) VALUES (?, ?, 500000)", vi1Id, user1Id);
            db.update("INSERT INTO se214.vi_dien_tu(id, tai_khoan_id, so_du_vnd) VALUES (?, ?, 300000)", vi2Id, user2Id);
            db.update("""
                    INSERT INTO se214.giao_dich_vi
                        (id, vi_id, loai, trang_thai, chieu_bien_dong, so_tien, so_du_truoc,
                         so_du_sau, ma_y_dinh, du_lieu_bam, ket_qua_json)
                    VALUES (?, ?, 'mua_goi', 'thanh_cong', 'tru', 179000, 679000, 500000, ?, 'bam', '{}'::jsonb)
                    """, giaoDichId, vi1Id, "s316-gd-" + suffix);

            db.update("""
                    INSERT INTO se214.khieu_nai_giao_dich
                        (id, nguoi_gui_id, vi_id, giao_dich_goc_id, ly_do, ma_y_dinh, du_lieu_bam, trang_thai, tao_luc)
                    VALUES (?, ?, ?, ?, 'Khiếu nại thử nghiệm S3-16 kiểm tra quyền đọc ảnh', ?, 'bam-kn', 'cho_giai_quyet', ?)
                    """, khieuNaiId, user1Id, vi1Id, giaoDichId, "s316-kn-" + suffix, Timestamp.from(now.minusSeconds(60)));
            db.update("""
                    INSERT INTO se214.anh_khieu_nai
                        (id, nguoi_tai_id, khieu_nai_id, khoa_tep, ten_tep_goc,
                         mime_type, kich_thuoc_byte, sha256, ma_y_dinh, thu_tu, trang_thai, tao_luc)
                    VALUES (?, ?, ?, ?, 'bang-chung.png', 'image/png', ?, ?, ?, 1, 'da_gan', ?)
                    """, complaintImageId, user1Id, khieuNaiId, complaintKey,
                    PNG_BYTES.length, pngSha256, "s316-akn-" + suffix, Timestamp.from(now.minusSeconds(60)));

            // user2 có hai giao dịch: một giao dịch mang phiếu chờ để Admin từ chối trên giao diện (TS3-022)
            // rồi user2 gửi lại, một giao dịch chưa có phiếu để user2 gửi khiếu nại mới (TS3-017).
            db.update("""
                    INSERT INTO se214.giao_dich_vi
                        (id, vi_id, loai, trang_thai, chieu_bien_dong, so_tien, so_du_truoc,
                         so_du_sau, ma_y_dinh, du_lieu_bam, ket_qua_json)
                    VALUES (?, ?, 'mua_goi', 'thanh_cong', 'tru', 49000, 398000, 349000, ?, 'bam-2', '{}'::jsonb)
                    """, giaoDich2Id, vi2Id, "s316-gd2-" + suffix);
            db.update("""
                    INSERT INTO se214.giao_dich_vi
                        (id, vi_id, loai, trang_thai, chieu_bien_dong, so_tien, so_du_truoc,
                         so_du_sau, ma_y_dinh, du_lieu_bam, ket_qua_json)
                    VALUES (?, ?, 'mua_goi', 'thanh_cong', 'tru', 49000, 349000, 300000, ?, 'bam-3', '{}'::jsonb)
                    """, UUID.randomUUID(), vi2Id, "s316-gd3-" + suffix);
            db.update("""
                    INSERT INTO se214.khieu_nai_giao_dich
                        (id, nguoi_gui_id, vi_id, giao_dich_goc_id, ly_do, ma_y_dinh, du_lieu_bam, trang_thai, tao_luc)
                    VALUES (?, ?, ?, ?, ?, ?, 'bam-kn-2', 'cho_giai_quyet', ?)
                    """, khieuNai2Id, user2Id, vi2Id, giaoDich2Id, lyDoKhieuNai2,
                    "s316-kn2-" + suffix, Timestamp.from(now.minusSeconds(30)));

            // Yêu cầu khóa user3 đang chờ Admin quyết định (Z04).
            db.update("""
                    INSERT INTO se214.yeu_cau_khoa_tai_khoan
                        (id, tai_khoan_bi_de_xuat_id, nguoi_de_xuat_id, ly_do_de_xuat, snapshot_can_cu, tao_luc)
                    VALUES (?, ?, ?, 'Đề xuất khóa thử nghiệm S3-16',
                            '{"soTinViPham":3,"mocViPhamMoiNhat":null,"mocTuChoiGanNhat":null,"suKienViPham":[],"baoCaoIds":[],"suKienViPhamDaChon":[]}'::jsonb, ?)
                    """, yeuCauKhoaId, user3Id, kdvId, Timestamp.from(now.minusSeconds(90)));

            // SO_TIN_LUU tin đã duyệt được user4 lưu: nhiều hơn một trang (12 tin/trang) của /tin-da-luu.
            for (int i = 1; i <= SO_TIN_LUU; i++) {
                UUID tinLuuId = UUID.randomUUID();
                UUID banLuuId = UUID.randomUUID();
                Timestamp dangLuc = Timestamp.from(now.minusSeconds(600L + i));
                db.update("""
                        INSERT INTO se214.tin_bat_dong_san
                            (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id, phien_ban_cap_nhat)
                        VALUES (?, ?, 'da_duyet', ?, ?, ?, 0)
                        """, tinLuuId, user2Id, dangLuc, banLuuId, banLuuId);
                db.update("""
                        INSERT INTO se214.phien_ban_tin
                            (id, tin_id, so_phien_ban, tieu_de, mo_ta, loai_giao_dich, loai_bds,
                             gia_goc, don_vi_gia, dien_tich_m2, dia_chi, khu_vuc, vi_do, kinh_do,
                             ket_qua_so_bo, ket_qua_kiem_duyet, nguoi_duyet_id, thoi_diem_quyet_dinh, tao_luc)
                        VALUES (?, ?, 1, ?, 'Tin để kiểm bỏ lưu ở trang sau.',
                                'cho_thue', 'phong_tro', 3000000, 'vnd_thang', 20, '1 Đường Thử',
                                'TP. Thủ Đức, TP. Hồ Chí Minh', 10.842100, 106.828600,
                                'dat_so_bo', 'da_duyet', ?, ?, ?)
                        """, banLuuId, tinLuuId, "Tin lưu S3-16 %02d %s".formatted(i, suffix),
                        kdvId, dangLuc, dangLuc);
                db.update("INSERT INTO se214.yeu_thich_tin(tai_khoan_id, tin_id, luu_luc) VALUES (?, ?, ?)",
                        user4Id, tinLuuId, Timestamp.from(now.minusSeconds(i)));
            }
        });

        String payload = """
                {"sessionCookieName":"%s","tinId":"%s","listingTitle":"%s","reportImageId":"%s","complaintImageId":"%s","user3Id":"%s","lockRequestId":"%s","savedCount":%d,"complaint2Reason":"%s","sessions":{"user1":"%s","user2":"%s","kdv":"%s","admin":"%s","user3a":"%s","user3b":"%s","user4":"%s"}}
                """.formatted(
                SESSION_COOKIE, tinId, listingTitle, reportImageId, complaintImageId,
                user3Id, yeuCauKhoaId, SO_TIN_LUU, lyDoKhieuNai2,
                sUser1, sUser2, sKdv, sAdmin, sUser3a, sUser3b, sUser4
        );

        Path log = Path.of("target", "s316-" + browser + "-" + viewport + ".log");
        Files.createDirectories(log.getParent());
        ProcessBuilder pb = new ProcessBuilder("python", "-X", "utf8", "src/test/e2e/s316.py", viewport, browser)
                .redirectErrorStream(true)
                .redirectOutput(log.toFile());
        pb.environment().put("S316_BASE_URL", "http://127.0.0.1:48692");
        Process process = pb.start();
        try {
            try (var input = new PrintWriter(process.getOutputStream(), false, StandardCharsets.UTF_8)) {
                input.println(payload);
            }
            assertThat(process.waitFor(300, TimeUnit.SECONDS))
                    .as("Playwright %s/%s quá thời gian chờ", browser, viewport)
                    .isTrue();
            assertThat(process.exitValue())
                    .as("Playwright %s/%s thất bại:\n%s", browser, viewport, Files.readString(log, StandardCharsets.UTF_8))
                    .isZero();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private String taoPhien(UUID id, VaiTroTaiKhoan role, String email, Instant now) {
        taiKhoan.save(TaiKhoan.khoiPhucTuLuuTru(
                id, UUID.randomUUID(), email, "Tài khoản S3-16 " + role.name(),
                "0901234567", role, TrangThaiTaiKhoan.HOAT_DONG, true, 0L,
                "san_sang", null, now, now, now
        ));
        return taoPhienThem(id, now);
    }

    private String taoPhienThem(UUID id, Instant now) {
        String raw = UUID.randomUUID().toString();
        phien.save(new PhienXacThuc(
                UUID.randomUUID(), id, session.hashSessionCookie(raw), 0L, now, null, null,
                UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600),
                "v1", 0L, null, null, false
        ));
        return raw;
    }

    private static String sha256Hex(byte[] data) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
        return HexFormat.of().formatHex(digest);
    }
}
