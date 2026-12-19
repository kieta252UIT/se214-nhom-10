package com.realestates.backend.admin.infrastructure;

import com.realestates.backend.admin.domain.ThongKeRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

/**
 * shortcut: chế độ in-memory không có sổ ví, lần mua gói, nhật ký kiểm duyệt và báo cáo dùng chung để quét theo kỳ
 * (giống InMemoryDoiSoatRepository), nên trả kỳ rỗng. API vẫn chạy và trả đúng hợp đồng với số 0; số liệu thật
 * đọc trên PostgreSQL (PostgreSqlThongKeRepository).
 */
@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryThongKeRepository implements ThongKeRepository {

    @Override
    public List<TongNgay> tongTienTheoNgay(Instant tuLuc, Instant denLuc) {
        return List.of();
    }

    @Override
    public List<BoiHoanGoi> boiHoanLienQuanGoi(Instant tuLuc, Instant denLuc) {
        return List.of();
    }

    @Override
    public TongTin tongTinVaViPham(Instant tuLuc, Instant denLuc) {
        return new TongTin(0, 0, 0, 0, Map.of());
    }

    @Override
    public long demJobDoiSoatThatBai(Instant tuLuc) {
        return 0;
    }
}
