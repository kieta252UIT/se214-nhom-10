package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.auth.application.CurrentPermissionAndCsrfService;
import com.realestates.backend.auth.domain.PrincipalPhienHienTai;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.recommendation.application.GoiYApplicationService;
import com.realestates.backend.recommendation.application.JobTinhDiemGoiYNenService;
import com.realestates.backend.recommendation.application.ThuatToanTinhDiemGoiY;
import com.realestates.backend.recommendation.domain.DiemGoiY;
import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.dto.GoiYQueryRequest;
import com.realestates.backend.recommendation.dto.GoiYResponse;
import com.realestates.backend.recommendation.dto.TinGoiYItemDto;
import com.realestates.backend.recommendation.infrastructure.InMemoryJobLeaseRepository;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlDiemGoiYRepository;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlKiemTraTinChoGoiYAdapter;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.repository.type=postgres")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlGoiYAdapterTests {

    @Autowired JdbcTemplate jdbc;
    @Autowired PostgreSqlKiemTraTinChoGoiYAdapter adapter;
    @Autowired PostgreSqlDiemGoiYRepository diemGoiYRepository;

    @Test
    @Transactional
    void priceFilterRetainsOldMatchingListingBeyondFirst200NewListings() {
        Instant now = Instant.parse("2026-11-24T10:00:00Z");
        UUID owner = account("owner");
        UUID reviewer = account("reviewer");
        String khuVuc = "GOIY-TEST-" + UUID.randomUUID();
        UUID expected = null;
        for (int i = 0; i < 201; i++) {
            boolean oldMatching = i == 200;
            UUID listingId = UUID.randomUUID();
            UUID versionId = UUID.randomUUID();
            if (oldMatching) expected = listingId;
            Instant posted = oldMatching ? now.minusSeconds(86400) : now.minusSeconds(3600 - i);
            jdbc.update("""
                    INSERT INTO se214.tin_bat_dong_san
                        (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id)
                    VALUES (?, ?, 'da_duyet', ?, ?, ?)
                    """, listingId, owner, Timestamp.from(posted), versionId, versionId);
            BigDecimal price = oldMatching ? new BigDecimal("1500000000") : new BigDecimal("1000000");
            jdbc.update("""
                    INSERT INTO se214.phien_ban_tin
                        (id,tin_id,so_phien_ban,tieu_de,mo_ta,loai_giao_dich,loai_bds,gia_goc,don_vi_gia,
                         dien_tich_m2,dia_chi,khu_vuc,vi_do,kinh_do,ket_qua_so_bo,ket_qua_kiem_duyet,
                         nguoi_duyet_id,thoi_diem_quyet_dinh)
                    VALUES (?, ?, 1, 'Tin test', 'Mô tả test', 'ban', 'can_ho', ?, 'vnd_tong',
                            50, 'Địa chỉ', ?, 10.7, 106.7, 'hop_le', 'da_duyet', ?, ?)
                    """, versionId, listingId, price, khuVuc, reviewer, Timestamp.from(posted));
        }

        var result = adapter.layDanhSachTinCongKhaiHopLe(
                new TieuChiGoiY(null, null, new BigDecimal("1000000000"), null, khuVuc), now);

        assertThat(result.stream().map(ThongTinTinGoiY::tinId).toList()).containsExactly(expected);
    }

    @Test
    @Transactional
    void exactBoundaryPriceFilterMatchesJavaPriceConverterForVndM2NgayNaturalAndSponsored() {
        Instant now = Instant.parse("2026-11-24T10:00:00Z");
        UUID owner = account("price-owner");
        UUID reviewer = account("price-reviewer");
        String khuVuc = "GOIY-PRICE-" + UUID.randomUUID();

        // Giá gốc 1000.0002, diện tích 100, đơn vị vnd_m2_ngay -> Java PriceConverter cho 3000001.00
        UUID naturalId = UUID.randomUUID();
        UUID naturalVer = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO se214.tin_bat_dong_san
                    (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id)
                VALUES (?, ?, 'da_duyet', ?, ?, ?)
                """, naturalId, owner, Timestamp.from(now), naturalVer, naturalVer);
        jdbc.update("""
                INSERT INTO se214.phien_ban_tin
                    (id,tin_id,so_phien_ban,tieu_de,mo_ta,loai_giao_dich,loai_bds,gia_goc,don_vi_gia,
                     dien_tich_m2,dia_chi,khu_vuc,vi_do,kinh_do,ket_qua_so_bo,ket_qua_kiem_duyet,
                     nguoi_duyet_id,thoi_diem_quyet_dinh)
                VALUES (?, ?, 1, 'Tin tự nhiên cận giá', 'Mô tả', 'cho_thue', 'can_ho', 1000.0002, 'vnd_m2_ngay',
                        100, 'Địa chỉ', ?, 10.7, 106.7, 'hop_le', 'da_duyet', ?, ?)
                """, naturalVer, naturalId, khuVuc, reviewer, Timestamp.from(now));

        UUID sponsoredId = UUID.randomUUID();
        UUID sponsoredVer = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO se214.tin_bat_dong_san
                    (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id)
                VALUES (?, ?, 'da_duyet', ?, ?, ?)
                """, sponsoredId, owner, Timestamp.from(now), sponsoredVer, sponsoredVer);
        jdbc.update("""
                INSERT INTO se214.phien_ban_tin
                    (id,tin_id,so_phien_ban,tieu_de,mo_ta,loai_giao_dich,loai_bds,gia_goc,don_vi_gia,
                     dien_tich_m2,dia_chi,khu_vuc,vi_do,kinh_do,ket_qua_so_bo,ket_qua_kiem_duyet,
                     nguoi_duyet_id,thoi_diem_quyet_dinh)
                VALUES (?, ?, 1, 'Tin tài trợ cận giá', 'Mô tả', 'cho_thue', 'can_ho', 1000.0002, 'vnd_m2_ngay',
                        100, 'Địa chỉ', ?, 10.7, 106.7, 'hop_le', 'da_duyet', ?, ?)
                """, sponsoredVer, sponsoredId, khuVuc, reviewer, Timestamp.from(now));
        jdbc.update("""
                INSERT INTO se214.goi_day_tin (id, tin_id, trang_thai, thoi_luong_con_lai, het_han_luc)
                VALUES (?, ?, 'dang_hoat_dong', interval '7 days', ?)
                """, UUID.randomUUID(), sponsoredId, Timestamp.from(now.plusSeconds(3600)));

        TieuChiGoiY tieuChi = new TieuChiGoiY(
                null, null, new BigDecimal("3000001"), new BigDecimal("3000001"), khuVuc);

        assertThat(adapter.layDanhSachTinCongKhaiHopLe(tieuChi, now).stream()
                .map(ThongTinTinGoiY::tinId).toList()).containsExactly(naturalId);
        assertThat(adapter.layDanhSachTinTaiTroHopLe(tieuChi, now).stream()
                .map(ThongTinTinGoiY::tinId).toList()).containsExactly(sponsoredId);
    }

    @Test
    @Transactional
    void mixedVersion1AndVersion2ScoresOnPostgreSqlTriggersNearestFirstFallback() {
        Instant now = Instant.now();
        UUID owner = account("owner-v1v2");
        UUID reviewer = account("reviewer-v1v2");
        UUID userId = account("viewer-v1v2");
        String khuVuc = "GOIY-MIXED-VER-" + UUID.randomUUID();

        UUID nearId = UUID.randomUUID();
        UUID nearVer = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO se214.tin_bat_dong_san
                    (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id)
                VALUES (?, ?, 'da_duyet', ?, ?, ?)
                """, nearId, owner, Timestamp.from(now.minus(31, ChronoUnit.DAYS)), nearVer, nearVer);
        jdbc.update("""
                INSERT INTO se214.phien_ban_tin
                    (id,tin_id,so_phien_ban,tieu_de,mo_ta,loai_giao_dich,loai_bds,gia_goc,don_vi_gia,
                     dien_tich_m2,dia_chi,khu_vuc,vi_do,kinh_do,ket_qua_so_bo,ket_qua_kiem_duyet,
                     nguoi_duyet_id,thoi_diem_quyet_dinh)
                VALUES (?, ?, 1, 'Tin gần V1', 'Mô tả', 'ban', 'can_ho', 2000000000, 'vnd_tong',
                        60, 'Địa chỉ', ?, 10.77, 106.70, 'hop_le', 'da_duyet', ?, ?)
                """, nearVer, nearId, khuVuc, reviewer, Timestamp.from(now));

        UUID farId = UUID.randomUUID();
        UUID farVer = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO se214.tin_bat_dong_san
                    (id, chu_id, trang_thai, ngay_dang, phien_ban_hien_tai_id, phien_ban_da_duyet_id)
                VALUES (?, ?, 'da_duyet', ?, ?, ?)
                """, farId, owner, Timestamp.from(now.minusSeconds(60)), farVer, farVer);
        jdbc.update("""
                INSERT INTO se214.phien_ban_tin
                    (id,tin_id,so_phien_ban,tieu_de,mo_ta,loai_giao_dich,loai_bds,gia_goc,don_vi_gia,
                     dien_tich_m2,dia_chi,khu_vuc,vi_do,kinh_do,ket_qua_so_bo,ket_qua_kiem_duyet,
                     nguoi_duyet_id,thoi_diem_quyet_dinh)
                VALUES (?, ?, 1, 'Tin xa V2', 'Mô tả', 'ban', 'can_ho', 2000000000, 'vnd_tong',
                        60, 'Địa chỉ', ?, 10.40, 106.90, 'hop_le', 'da_duyet', ?, ?)
                """, farVer, farId, khuVuc, reviewer, Timestamp.from(now));

        diemGoiYRepository.save(new DiemGoiY(userId, nearId, new BigDecimal("10.00"), now, DiemGoiY.PHIEN_BAN_CONG_THUC_CU));
        diemGoiYRepository.save(new DiemGoiY(userId, farId, new BigDecimal("95.00"), now, DiemGoiY.PHIEN_BAN_CONG_THUC_DOC_LAP_GPS));

        // Khởi tạo checkpoint riêng cho ca test để tránh tranh lease với job nền
        InMemoryJobLeaseRepository testLeaseRepo = new InMemoryJobLeaseRepository();
        String token = testLeaseRepo.acquireLeaseToken(
                JobTinhDiemGoiYNenService.TEN_JOB, "test-pg-v1v2", Duration.ofMinutes(2), now).orElseThrow();
        testLeaseRepo.updateLastProcessedAtWithToken(JobTinhDiemGoiYNenService.TEN_JOB, token, now);
        testLeaseRepo.releaseLeaseWithToken(JobTinhDiemGoiYNenService.TEN_JOB, token, now);

        CurrentPermissionAndCsrfService permissionService = Mockito.mock(CurrentPermissionAndCsrfService.class);
        PrincipalPhienHienTai principal = new PrincipalPhienHienTai(
                UUID.randomUUID(), userId, "hash", "viewer@example.test", "Viewer", "0900000000",
                VaiTroTaiKhoan.NGUOI_DUNG, TrangThaiTaiKhoan.HOAT_DONG, true, 0L);
        Mockito.when(permissionService.phanGiaiPrincipalTuyChonChoYeuCauCongKhai("pg-cookie"))
                .thenReturn(Optional.of(principal));

        GoiYApplicationService service = new GoiYApplicationService(
                permissionService,
                adapter,
                diemGoiYRepository,
                testLeaseRepo,
                new ThuatToanTinhDiemGoiY(),
                Clock.fixed(now, ZoneOffset.UTC),
                new Random(1)
        );

        GoiYResponse response = service.layGoiY(
                "pg-cookie",
                new GoiYQueryRequest(new BigDecimal("10.77"), new BigDecimal("106.70"),
                        null, null, null, null, khuVuc, 10)
        );
        assertThat(response.goiYTuNhien().stream().map(TinGoiYItemDto::tinId).toList())
                .containsExactly(nearId, farId);
    }

    private UUID account(String prefix) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO se214.tai_khoan (id,supabase_auth_user_id,email,vai_tro,email_da_xac_minh)
                VALUES (?, ?, ?, 'nguoi_dung', true)
                """, id, UUID.randomUUID(), prefix + "+" + id + "@example.test");
        return id;
    }
}
