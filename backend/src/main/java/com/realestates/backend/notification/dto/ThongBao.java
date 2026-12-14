package com.realestates.backend.notification.dto;

import java.time.Instant;
import java.util.UUID;

public record ThongBao(
        UUID id,
        UUID baoCaoId,
        String loaiThongBao,
        String tieuDe,
        String noiDung,
        boolean daDoc,
        Instant taoLuc
) {}
