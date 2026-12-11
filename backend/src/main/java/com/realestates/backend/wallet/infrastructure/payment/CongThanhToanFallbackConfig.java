package com.realestates.backend.wallet.infrastructure.payment;

import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cấu hình dự phòng fail-closed cho {@link CongThanhToanPort}:
 * Khi không chạy chế độ {@code mo_phong} và chưa có adapter cổng thực tế nào đăng ký (OPEN-01),
 * hệ thống nạp {@link CongThanhToanChuaCauHinhAdapter} thay vì âm thầm giả lập tiền thật.
 */
@Configuration
public class CongThanhToanFallbackConfig {

    @Bean
    @ConditionalOnMissingBean(CongThanhToanPort.class)
    public CongThanhToanPort congThanhToanChuaCauHinhAdapter(CongThanhToanProperties properties) {
        return new CongThanhToanChuaCauHinhAdapter(properties);
    }
}
