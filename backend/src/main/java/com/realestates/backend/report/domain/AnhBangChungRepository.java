package com.realestates.backend.report.domain;

import com.realestates.backend.auth.domain.MaTranQuyenSprint2.AnhBangChungBaoCaoTruyCap;
import java.util.Optional;
import java.util.UUID;

public interface AnhBangChungRepository {

    record AnhTam(UUID id, UUID nguoiTaiId, String khoaTep, String mimeType, long kichThuocByte) {}

    record AnhDeDoc(AnhBangChungBaoCaoTruyCap quyenTruyCap, String khoaTep, String mimeType) {}

    void luuAnhTam(AnhTam anh);

    Optional<AnhDeDoc> timAnhDeDoc(UUID id);
}
