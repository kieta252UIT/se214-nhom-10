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
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;

@EnabledIfEnvironmentVariable(named = "RUN_S309_E2E", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT, properties = {
        "app.repository.type=postgres", "server.address=127.0.0.1", "server.port=48691",
        "app.security.allowed-origins=http://127.0.0.1:48691",
        "app.security.cookie-secure=false", "app.security.session-cookie-name=s309_session",
        "app.security.csrf-cookie-name=s309_csrf"
})
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class S309ComplaintE2E {
    @TestConfiguration
    static class KhoThu {
        @Bean
        @Primary
        AnhBangChungStorage khoAnhThu() {
            return new AnhBangChungStorage(new InMemoryAnhStorageAdapter());
        }
    }

    @Autowired JdbcTemplate db;
    @Autowired TaiKhoanRepository taiKhoan;
    @Autowired PhienXacThucRepository phien;
    @Autowired AuthBrowserSessionLifecyclePort session;

    @ParameterizedTest
    @ValueSource(strings = {"desktop", "mobile"})
    void guiVaXemLaiKhieuNai(String viewport) throws Exception {
        UUID chu = UUID.randomUUID();
        String user = taoPhien(chu, VaiTroTaiKhoan.NGUOI_DUNG);
        String admin = taoPhien(UUID.randomUUID(), VaiTroTaiKhoan.QUAN_TRI_VIEN);
        UUID vi = UUID.randomUUID();
        db.update("INSERT INTO se214.vi_dien_tu(id,tai_khoan_id,so_du_vnd) VALUES (?,?,0)", vi, chu);
        db.update("""
                INSERT INTO se214.giao_dich_vi(id,vi_id,loai,trang_thai,chieu_bien_dong,so_tien,so_du_truoc,
                    so_du_sau,ma_y_dinh,du_lieu_bam,ket_qua_json)
                VALUES (?,?,'mua_goi','thanh_cong','tru',179000,179000,0,?,'bam','{}'::jsonb)
                """, UUID.randomUUID(), vi, UUID.randomUUID().toString());

        Path log = Path.of("target", "s309-" + viewport + ".log");
        var process = new ProcessBuilder("python", "-X", "utf8", "src/test/e2e/s309.py", viewport)
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            try (var input = new PrintWriter(process.getOutputStream())) {
                input.println(user);
                input.println(admin);
            }
            assertThat(process.waitFor(120, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).as("Playwright %s: %s", viewport, Files.readString(log)).isZero();
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
        assertThat(db.queryForObject("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id=?", Long.class, vi))
                .isZero();
        assertThat(db.queryForList("SELECT trang_thai FROM se214.khieu_nai_giao_dich WHERE nguoi_gui_id=?",
                String.class, chu)).containsExactly("da_tu_choi");
    }

    private String taoPhien(UUID id, VaiTroTaiKhoan role) {
        Instant now = Instant.now();
        taiKhoan.save(TaiKhoan.khoiPhucTuLuuTru(id, UUID.randomUUID(), id + "@example.test", "Người thử",
                "0901234567", role, TrangThaiTaiKhoan.HOAT_DONG, true, 0L, "san_sang", null, now, now, now));
        String raw = UUID.randomUUID().toString();
        phien.save(new PhienXacThuc(UUID.randomUUID(), id, session.hashSessionCookie(raw), 0L, now, null, null,
                UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1", 0L, null, null, false));
        return raw;
    }
}
