package com.realestates.backend.recommendation.infrastructure;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class PostgreSqlKiemTraTinChoGoiYAdapterTest {

    private JdbcTemplate jdbcTemplate;
    private PostgreSqlKiemTraTinChoGoiYAdapter adapter;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        adapter = new PostgreSqlKiemTraTinChoGoiYAdapter(jdbcTemplate);
    }

    @Test
    @DisplayName("Review Point 3: Truy vấn lọc giá trực tiếp trong SQL trước mệnh đề LIMIT 200")
    void testLocGiaTruocKhiLimit200TrongSql() {
        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> paramsCaptor = ArgumentCaptor.forClass(Object[].class);

        when(jdbcTemplate.query(sqlCaptor.capture(), any(RowMapper.class), paramsCaptor.capture()))
                .thenReturn(List.of());

        TieuChiGoiY tieuChi = new TieuChiGoiY(
                "can_ho",
                "ban",
                new BigDecimal("1000000000"),
                new BigDecimal("2000000000"),
                "quan_1"
        );

        Instant now = Instant.parse("2026-11-24T10:00:00Z");
        adapter.layDanhSachTinCongKhaiHopLe(tieuChi, now);

        String generatedSql = sqlCaptor.getValue();
        Object[] params = paramsCaptor.getValue();

        // 1. Phải có mệnh đề CASE tính giá chuẩn
        assertTrue(generatedSql.contains("CASE pb.don_vi_gia"), "SQL phải chứa mệnh đề CASE quy đổi giá");
        assertTrue(generatedSql.contains(">= ?"), "SQL phải lọc cận dưới giá");
        assertTrue(generatedSql.contains("<= ?"), "SQL phải lọc cận trên giá");

        // 2. Lọc giá phải nằm TRƯỚC ORDER BY và LIMIT 200
        int idxCaseGia = generatedSql.indexOf("CASE pb.don_vi_gia");
        int idxOrderBy = generatedSql.indexOf("ORDER BY t.ngay_dang DESC LIMIT 200");
        assertTrue(idxCaseGia < idxOrderBy, "Mệnh đề lọc giá phải nằm trước ORDER BY ... LIMIT 200");

        // 3. Tham số giá phải được truyền vào params
        boolean coGiaMin = false;
        boolean coGiaMax = false;
        for (Object p : params) {
            if (new BigDecimal("1000000000").equals(p)) coGiaMin = true;
            if (new BigDecimal("2000000000").equals(p)) coGiaMax = true;
        }
        assertTrue(coGiaMin, "Tham số giaMin phải có trong danh sách params");
        assertTrue(coGiaMax, "Tham số giaMax phải có trong danh sách params");
    }
}
