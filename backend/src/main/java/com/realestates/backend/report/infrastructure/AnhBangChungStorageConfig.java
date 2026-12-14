package com.realestates.backend.report.infrastructure;

import com.realestates.backend.auth.infrastructure.SupabaseAuthProperties;
import com.realestates.backend.listing.infrastructure.InMemoryAnhStorageAdapter;
import com.realestates.backend.listing.infrastructure.SupabaseStorageRestClientAdapter;
import com.realestates.backend.report.application.AnhBangChungStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class AnhBangChungStorageConfig {

    @Bean
    @ConditionalOnProperty(name = "app.repository.type", havingValue = "in-memory", matchIfMissing = true)
    AnhBangChungStorage anhBangChungLuuTruBoNho() {
        return new AnhBangChungStorage(new InMemoryAnhStorageAdapter());
    }

    @Bean
    @ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
    AnhBangChungStorage anhBangChungLuuTruSupabase(
            SupabaseAuthProperties properties,
            @Value("${supabase.report-storage-bucket:anh-bang-chung}") String reportBucket,
            @Value("${supabase.storage-bucket:anh-tin}") String listingBucket
    ) {
        String bucket = reportBucket.strip();
        if (!bucket.matches("[A-Za-z0-9][A-Za-z0-9_-]*") || bucket.equals(listingBucket.strip())) {
            throw new IllegalArgumentException("Bucket ảnh bằng chứng phải có tên hợp lệ và khác bucket ảnh tin.");
        }
        return new AnhBangChungStorage(new SupabaseStorageRestClientAdapter(properties, bucket));
    }
}
