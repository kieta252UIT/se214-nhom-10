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
     * Ghi khóa tệp vào hàng chờ dọn trước khi xóa bù. Nếu tác vụ dọn đã nhận hoặc đã xóa bản ghi trước lúc
     * tệp xuất hiện thì tạo bản ghi chờ dọn mới, ID mới, để lượt dọn đang giữ ID cũ không xóa mất nó.
     * Trả ID của bản ghi chờ dọn; rỗng khi ảnh đã là 'tam' hoặc 'da_gan' (xác nhận đã commit dù phía gọi
     * nhận lỗi), tức không được xóa tệp.
     */
    Optional<UUID> boAnhChoTai(AnhTam anh);

    Optional<AnhDeDoc> timAnhDeDoc(UUID id);

    /** Chuyển ảnh tạm và ảnh chờ tải tạo từ mốc này trở về trước sang chờ dọn. */
    void danhDauAnhQuaHanChoDon(Instant mocHetHan);

    List<AnhChoDon> layAnhChoDon(int gioiHan, int boQua);

    void xoaAnhChoDon(UUID id);
}
