package com.realestates.backend.recommendation.infrastructure;

import com.realestates.backend.recommendation.domain.TieuChiGoiY;
import com.realestates.backend.recommendation.domain.ViTriToaDo;
import com.realestates.backend.recommendation.infrastructure.KiemTraTinChoGoiYPort.ThongTinTinGoiY;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** Adapter có thể đọc khóa xếp hạng và nạp chi tiết sau khi chọn, trên cùng snapshot. */
public interface DocGoiYRutGon {
    record UngVien(UUID tinId, Instant ngayDang, ViTriToaDo toaDo, boolean taiTro,
                    BigDecimal diemNen, int phienBan) {}

    record ThuHang(UUID tinId, BigDecimal khoangCach, BigDecimal diem, boolean taiTro) {}

    record TinDaChon(ThongTinTinGoiY tin, ThuHang hang) {}

    List<TinDaChon> docTinDaChon(TieuChiGoiY tieuChi, Instant now, UUID taiKhoanTinhDiem,
                                Function<List<UngVien>, List<ThuHang>> chon);
}
