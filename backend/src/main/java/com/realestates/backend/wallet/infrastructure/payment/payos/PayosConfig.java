package com.realestates.backend.wallet.infrastructure.payment.payos;

import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** Bật cổng payOS khi {@code app.payment.mode=payos}. Thiếu khóa thì adapter tự chạy fail-closed. */
@Configuration
@ConditionalOnProperty(prefix = "app.payment", name = "mode", havingValue = PayosProperties.MODE_PAYOS)
public class PayosConfig {

    @Bean
    public KhoPhienPayos khoPhienPayos(Environment env, ObjectProvider<JdbcTemplate> jdbc) {
        boolean postgres = "postgres".equalsIgnoreCase(env.getProperty("app.repository.type", "in-memory"));
        return postgres ? new PostgreSqlKhoPhienPayos(jdbc.getObject()) : new InMemoryKhoPhienPayos();
    }

    /** {@code @Primary}: cấu hình dự phòng fail-closed có thể đã đăng ký trước khi bean này được xét. */
    @Bean
    @Primary
    public CongThanhToanPort congThanhToanPayosAdapter(PayosProperties props, KhoPhienPayos kho) {
        return new CongThanhToanPayosAdapter(props, kho, Clock.systemUTC());
    }
}
