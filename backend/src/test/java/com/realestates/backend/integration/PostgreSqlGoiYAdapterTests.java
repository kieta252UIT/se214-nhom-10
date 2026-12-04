package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.infrastructure.PostgreSqlKiemTraTinChoGoiYAdapter;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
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

    @Test
    @Transactional
    void priceFilterRetainsOldMatchingListingBeyondFirst200NewListings() {
        Instant now = Instant.parse("2026-11-24T10:00:00Z");
        UUID owner = account("owner");
        UUID reviewer = account("reviewer");
        String khuVuc = "khu-vuc-test-" + UUID.randomUUID();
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

    private UUID account(String prefix) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO se214.tai_khoan (id,supabase_auth_user_id,email,vai_tro,email_da_xac_minh)
                VALUES (?, ?, ?, 'nguoi_dung', true)
                """, id, UUID.randomUUID(), prefix + "+" + id + "@example.test");
        return id;
    }
}
