package com.realestates.backend.listing.infrastructure;

import com.realestates.backend.auth.exception.AuthProviderUnavailableException;
import com.realestates.backend.auth.infrastructure.SupabaseAuthProperties;
import com.realestates.backend.listing.application.AnhStoragePort;
import java.time.Duration;
import java.util.LinkedHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
@ConditionalOnProperty(name = "app.repository.type", havingValue = "postgres")
public class SupabaseStorageRestClientAdapter implements AnhStoragePort {

    private static final Logger log = LoggerFactory.getLogger(SupabaseStorageRestClientAdapter.class);
    private static final String THONG_DIEP_GIAN_DOAN = "Dịch vụ lưu trữ ảnh đang tạm gián đoạn. Vui lòng thử lại sau.";

    private final SupabaseAuthProperties properties;
    private final String bucket;
    private final RestClient restClient;

    // Đệm các ảnh nhỏ đã đọc (NFR-02). Quyền xem được kiểm ở tầng ứng dụng trước mỗi lần gọi doc,
    // khóa ảnh không bị ghi đè nội dung khác, và xóa ảnh thì bỏ khỏi bộ đệm.
    private static final int DEM_TOI_DA_MOI_ANH = 1024 * 1024;
    private static final long DEM_TOI_DA_TONG = 64L * 1024 * 1024;
    private final LinkedHashMap<String, byte[]> boDem = new LinkedHashMap<>(16, 0.75f, true);
    private long tongByteDem;

    @Autowired
    public SupabaseStorageRestClientAdapter(
            SupabaseAuthProperties properties,
            @Value("${supabase.storage-bucket:anh-tin}") String bucket
    ) {
        this(properties, bucket, taoRestClient(properties));
    }

    public SupabaseStorageRestClientAdapter(SupabaseAuthProperties properties, String bucket, RestClient restClient) {
        this.properties = properties;
        this.bucket = bucket;
        this.restClient = restClient;
    }

    private static RestClient taoRestClient(SupabaseAuthProperties properties) {
        int connectMs = Math.max(500, properties.getAuthConnectTimeoutMs());
        int readMs = Math.max(1000, properties.getAuthReadTimeoutMs());
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readMs));
        return RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public void luu(String khoaDoiTuong, byte[] noiDung, String mimeType) {
        String baseUrl = properties.getNormalizedBaseUrl();
        String serviceRoleKey = properties.getServiceRoleKey();
        if (baseUrl.isBlank() || serviceRoleKey == null || serviceRoleKey.isBlank()) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN);
        }
        boKhoiDem(khoaDoiTuong);
        try {
            restClient.post()
                    .uri(baseUrl + "/storage/v1/object/" + bucket + "/" + khoaDoiTuong)
                    .contentType(MediaType.parseMediaType(mimeType))
                    .header("apikey", serviceRoleKey.trim())
                    .header("Authorization", "Bearer " + serviceRoleKey.trim())
                    .body(noiDung)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientException ex) {
            ghiLogLoiStorage("lưu", khoaDoiTuong, ex);
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    @Override
    public byte[] doc(String khoaDoiTuong) {
        String baseUrl = properties.getNormalizedBaseUrl();
        String serviceRoleKey = properties.getServiceRoleKey();
        if (baseUrl.isBlank() || serviceRoleKey == null || serviceRoleKey.isBlank()) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN);
        }
        byte[] daDem = layTuDem(khoaDoiTuong);
        if (daDem != null) {
            return daDem;
        }
        byte[] noiDung;
        try {
            noiDung = restClient.get()
                    .uri(baseUrl + "/storage/v1/object/authenticated/" + bucket + "/" + khoaDoiTuong)
                    .header("apikey", serviceRoleKey.trim())
                    .header("Authorization", "Bearer " + serviceRoleKey.trim())
                    .retrieve()
                    .body(byte[].class);
        } catch (RestClientException ex) {
            ghiLogLoiStorage("đọc", khoaDoiTuong, ex);
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
        if (noiDung == null || noiDung.length == 0) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN);
        }
        dem(khoaDoiTuong, noiDung);
        return noiDung;
    }

    private synchronized byte[] layTuDem(String khoa) {
        return boDem.get(khoa);
    }

    private synchronized void dem(String khoa, byte[] noiDung) {
        if (noiDung.length > DEM_TOI_DA_MOI_ANH) {
            return;
        }
        boKhoiDem(khoa);
        boDem.put(khoa, noiDung);
        tongByteDem += noiDung.length;
        var cuNhat = boDem.values().iterator();
        while (tongByteDem > DEM_TOI_DA_TONG && cuNhat.hasNext()) {
            tongByteDem -= cuNhat.next().length;
            cuNhat.remove();
        }
    }

    private synchronized void boKhoiDem(String khoa) {
        byte[] cu = boDem.remove(khoa);
        if (cu != null) {
            tongByteDem -= cu.length;
        }
    }

    @Override
    public void xoa(String khoaDoiTuong) {
        xoaDoiTuong(khoaDoiTuong, false);
    }

    @Override
    public boolean xoaNeuTonTai(String khoaDoiTuong) {
        return xoaDoiTuong(khoaDoiTuong, true);
    }

    private boolean xoaDoiTuong(String khoaDoiTuong, boolean boQuaKhiKhongTimThay) {
        String baseUrl = properties.getNormalizedBaseUrl();
        String serviceRoleKey = properties.getServiceRoleKey();
        if (baseUrl.isBlank() || serviceRoleKey == null || serviceRoleKey.isBlank()) {
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN);
        }
        boKhoiDem(khoaDoiTuong);
        try {
            restClient.delete()
                    .uri(baseUrl + "/storage/v1/object/" + bucket + "/" + khoaDoiTuong)
                    .header("apikey", serviceRoleKey.trim())
                    .header("Authorization", "Bearer " + serviceRoleKey.trim())
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException.NotFound ex) {
            if (boQuaKhiKhongTimThay) {
                return false;
            }
            ghiLogLoiStorage("xóa", khoaDoiTuong, ex);
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        } catch (RestClientException ex) {
            ghiLogLoiStorage("xóa", khoaDoiTuong, ex);
            throw new AuthProviderUnavailableException(THONG_DIEP_GIAN_DOAN, ex);
        }
    }

    private static void ghiLogLoiStorage(String hanhDong, String khoaDoiTuong, RestClientException ex) {
        if (ex instanceof HttpClientErrorException clientEx) {
            log.warn("Lỗi client 4xx từ Supabase Storage khi {} {}: status={}", hanhDong, khoaDoiTuong, clientEx.getStatusCode());
        } else if (ex instanceof HttpServerErrorException serverEx) {
            log.warn("Lỗi server 5xx từ Supabase Storage khi {} {}: status={}", hanhDong, khoaDoiTuong, serverEx.getStatusCode());
        } else {
            log.warn("Lỗi kết nối Supabase Storage khi {} {}: {}", hanhDong, khoaDoiTuong, ex.getMessage());
        }
    }
}
