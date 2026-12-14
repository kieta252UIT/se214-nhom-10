package com.realestates.backend.report.domain;

import java.util.List;
import java.time.Instant;
import com.realestates.backend.auth.domain.MaTranQuyenSprint2.AnhBangChungBaoCaoTruyCap;
import java.util.Optional;
import java.util.UUID;

public interface AnhBangChungRepository {

    record AnhTam(UUID id, UUID nguoiTaiId, String khoaTep, String mimeType, long kichThuocByte) {}

    record AnhChoDon(UUID id, String khoaTep) {}

    record AnhDeDoc(AnhBangChungBaoCaoTruyCap quyenTruyCap, String khoaTep, String mimeType) {}

    void luuAnhTam(AnhTam anh);

    Optional<AnhDeDoc> timAnhDeDoc(UUID id);

    /** Chuyển ảnh tạm tải lên từ mốc này trở về trước sang chờ dọn. */
    void danhDauAnhQuaHanChoDon(Instant mocHetHan);

    List<AnhChoDon> layAnhChoDon(int gioiHan, int boQua);

    void xoaAnhChoDon(UUID id);
}
