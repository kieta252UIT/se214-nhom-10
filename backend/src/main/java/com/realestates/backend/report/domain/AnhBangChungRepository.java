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

    /** Ghi khóa tệp ở trạng thái 'cho_tai' trước khi gọi kho ảnh. */
    void ghiAnhChoTai(AnhTam anh);

    /** Chuyển 'cho_tai' thành 'tam'; trả false nếu ảnh không còn chờ tải (đã bị tác vụ dọn nhận). */
    boolean xacNhanDaTai(UUID id);

    /**
     * Chuyển ảnh đang chờ tải sang chờ dọn. Trả true khi chắc chắn không ảnh nào đang dùng tệp, nên xóa tệp được;
     * false khi ảnh đã là 'tam' hoặc 'da_gan' (xác nhận đã commit dù phía gọi nhận lỗi).
     */
    boolean boAnhChoTai(UUID id);

    Optional<AnhDeDoc> timAnhDeDoc(UUID id);

    /** Chuyển ảnh tạm và ảnh chờ tải tạo từ mốc này trở về trước sang chờ dọn. */
    void danhDauAnhQuaHanChoDon(Instant mocHetHan);

    List<AnhChoDon> layAnhChoDon(int gioiHan, int boQua);

    void xoaAnhChoDon(UUID id);
}
