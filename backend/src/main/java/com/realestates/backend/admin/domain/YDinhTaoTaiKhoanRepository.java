package com.realestates.backend.admin.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** UC-18 dùng các cột phục hồi Auth–DB của yeu_cau_ghi (V3). */
public interface YDinhTaoTaiKhoanRepository {
    record YDinh(UUID id, UUID adminId, String key, String hash, UUID lease, Instant hetHan,
                 UUID providerId, String snapshot) {
        public boolean hoanTat() { return snapshot != null; }
        public boolean canThuHoi() { return lease == null && !hoanTat(); }
    }

    Optional<YDinh> khoa(UUID adminId, String key);
    void them(YDinh y, Instant now);
    boolean tiepQuan(UUID id, UUID leaseCu, UUID leaseMoi, Instant hetHan);
    boolean ketThuc(YDinh y, UUID providerId, String snapshot);
    void huy(UUID id, UUID lease);
    List<YDinh> choThuHoi();
    void daThuHoi(UUID id, UUID providerId);
}
