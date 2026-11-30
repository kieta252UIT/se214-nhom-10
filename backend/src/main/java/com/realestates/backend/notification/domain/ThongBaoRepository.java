package com.realestates.backend.notification.domain;

import com.realestates.backend.notification.dto.ThongBao;
import java.util.List;
import java.util.UUID;

public interface ThongBaoRepository {

    List<ThongBao> docCuaNguoiNhan(UUID nguoiNhanId, int offset, int limit);
}
