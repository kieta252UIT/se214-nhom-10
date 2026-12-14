package com.realestates.backend.notification.infrastructure;

import com.realestates.backend.notification.domain.ThongBaoRepository;
import com.realestates.backend.notification.dto.ThongBao;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryThongBaoRepository implements ThongBaoRepository {

    private static final Comparator<ThongBao> THU_TU =
            Comparator.comparing(ThongBao::taoLuc).reversed().thenComparing(anh -> anh.id().toString());
    private final Map<UUID, Map<UUID, ThongBao>> theoNguoiNhan = new ConcurrentHashMap<>();

    public void luu(UUID nguoiNhanId, ThongBao thongBao) {
        theoNguoiNhan.computeIfAbsent(nguoiNhanId, id -> new ConcurrentHashMap<>()).put(thongBao.id(), thongBao);
    }

    @Override
    public List<ThongBao> docCuaNguoiNhan(UUID nguoiNhanId, int offset, int limit) {
        return theoNguoiNhan.getOrDefault(nguoiNhanId, Map.of()).values().stream()
                .sorted(THU_TU)
                .skip(offset)
                .limit(limit)
                .toList();
    }
}
