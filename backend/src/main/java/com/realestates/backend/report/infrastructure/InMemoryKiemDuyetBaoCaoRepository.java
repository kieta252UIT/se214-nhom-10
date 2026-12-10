package com.realestates.backend.report.infrastructure;

import com.realestates.backend.report.domain.KiemDuyetBaoCaoRepository;
import com.realestates.backend.report.dto.BaoCaoChoKdvResponse;
import com.realestates.backend.report.dto.KetQuaQuyetDinhBaoCaoResponse;
import com.realestates.backend.report.dto.TomTatBaoCaoChoKdvResponse;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryKiemDuyetBaoCaoRepository implements KiemDuyetBaoCaoRepository {

    @Override
    public long demBaoCaoTheoTrangThai(String trangThai) {
        return 0L;
    }

    @Override
    public List<TomTatBaoCaoChoKdvResponse> docDanhSachBaoCao(String trangThai, int boQua, int gioiHan) {
        return List.of();
    }

    @Override
    public Optional<BaoCaoChoKdvResponse> docChiTietBaoCao(UUID baoCaoId) {
        return Optional.empty();
    }

    @Override
    public Optional<AnhTinTrongBaoCao> docAnhTinTrongNguCanhBaoCao(UUID baoCaoId, UUID anhId) {
        return Optional.empty();
    }

    @Override
    public Optional<ThongTinKhoaSoBo> docThongTinKhoaSoBo(UUID baoCaoId) {
        return Optional.empty();
    }

    @Override
    public KetQuaQuyetDinhBaoCaoResponse quyetDinhTrongTransaction(
            DuLieuQuyetDinhBaoCao duLieu, Clock clock, ThongTinKhoaSoBo thongTin
    ) {
        throw new LoiNghiepVuXuLyBaoCaoException(
                LoaiLoiXuLyBaoCao.BAO_CAO_KHONG_TON_TAI,
                "Không tìm thấy báo cáo."
        );
    }
}

