package com.realestates.backend.recommendation.infrastructure;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.realestates.backend.recommendation.domain.LichSuXem;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class PostgreSqlLichSuXemRepositoryTest {

    private JdbcTemplate jdbcTemplate;
    private PostgreSqlLichSuXemRepository repository;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        repository = new PostgreSqlLichSuXemRepository(jdbcTemplate);
    }

    @Test
    @DisplayName("Review Point 3 / TS2-09: SQL insert lịch sử xem có ON CONFLICT (tai_khoan_id, tin_id, ngay_xem) DO NOTHING")
    void testSave_SqlInsertVaOnConflictDoNothing() {
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object> param1Captor = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> param2Captor = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> param3Captor = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> param4Captor = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> param5Captor = ArgumentCaptor.forClass(Object.class);

        when(jdbcTemplate.update(
                sqlCaptor.capture(),
                param1Captor.capture(),
                param2Captor.capture(),
                param3Captor.capture(),
                param4Captor.capture(),
                param5Captor.capture()
        )).thenReturn(1);

        UUID id = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID tinId = UUID.randomUUID();
        // 23:30 giờ VN ngày 24/11/2026 -> 16:30 UTC
        Instant thoiDiemXem = Instant.parse("2026-11-24T16:30:00Z");
        LichSuXem lichSu = new LichSuXem(id, userId, tinId, thoiDiemXem);

        repository.save(lichSu);

        String sql = sqlCaptor.getValue();
        // 1. Phải insert cả 5 cột id, tai_khoan_id, tin_id, thoi_diem_xem, ngay_xem
        assertTrue(sql.contains("se214.lich_su_xem"), "SQL phải thao tác trên bảng se214.lich_su_xem");
        assertTrue(sql.contains("ngay_xem"), "SQL phải insert cột ngay_xem");

        // 2. Phải có ràng buộc chống ghi lặp ON CONFLICT DO NOTHING
        assertTrue(sql.contains("ON CONFLICT (tai_khoan_id, tin_id, ngay_xem) DO NOTHING"),
                "SQL phải có mệnh đề ON CONFLICT (tai_khoan_id, tin_id, ngay_xem) DO NOTHING");

        // 3. Tham số truyền vào phải khớp ngày theo giờ Việt Nam
        assertEquals(id, param1Captor.getValue());
        assertEquals(userId, param2Captor.getValue());
        assertEquals(tinId, param3Captor.getValue());
        assertEquals(Timestamp.from(thoiDiemXem), param4Captor.getValue());
        assertEquals(Date.valueOf(LocalDate.of(2026, 11, 24)), param5Captor.getValue());
    }

    @Test
    @DisplayName("Review Point 3 / TS2-09: Chuyển đổi thoiDiemXem qua nửa đêm sang đúng ngày Việt Nam")
    void testSave_ChuyenDoiNgayXemTheoGioVietNam() {
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object> p5Captor = ArgumentCaptor.forClass(Object.class);

        when(jdbcTemplate.update(
                sqlCaptor.capture(),
                any(), any(), any(), any(),
                p5Captor.capture()
        )).thenReturn(1);

        // 00:15 sáng ngày 25/11/2026 theo giờ VN (17:15 UTC ngày 24/11/2026)
        Instant quaNuaDem = Instant.parse("2026-11-24T17:15:00Z");
        LichSuXem lichSu = LichSuXem.taoMoi(UUID.randomUUID(), UUID.randomUUID(), quaNuaDem);

        repository.save(lichSu);

        // Ngày theo giờ VN phải là ngày 25/11/2026 chứ không phải ngày 24/11
        assertEquals(Date.valueOf(LocalDate.of(2026, 11, 25)), p5Captor.getValue(),
                "Thời điểm 17:15 UTC phải được quy đổi thành ngày 25/11 theo múi giờ Việt Nam");
    }
}
