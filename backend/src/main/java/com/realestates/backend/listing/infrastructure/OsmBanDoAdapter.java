package com.realestates.backend.listing.infrastructure;

import com.realestates.backend.listing.application.BanDoPort;
import com.realestates.backend.listing.exception.MapServiceUnavailableException;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Xác minh tọa độ bằng Nominatim của OpenStreetMap (bật bằng app.map.mode=osm).
 * Tọa độ được xác minh khi Nominatim trả được địa chỉ thuộc Việt Nam cho điểm ghim.
 * Không đối chiếu địa chỉ chữ với điểm ghim: form đăng tin để hai phần này độc lập.
 * Mọi lỗi gọi dịch vụ đều chặn thao tác ghi (503), không coi là đã xác minh.
 */
@Component
@ConditionalOnExpression("'${app.map.mode:sandbox}'.trim().equalsIgnoreCase('osm')")
public class OsmBanDoAdapter implements BanDoPort {

    private static final BigDecimal VI_DO_TOI_DA = new BigDecimal("90");
    private static final BigDecimal KINH_DO_TOI_DA = new BigDecimal("180");
    private static final String MA_QUOC_GIA = "vn";
    private static final String THONG_DIEP_GIAN_DOAN = "Dịch vụ bản đồ đang tạm gián đoạn. Vui lòng thử lại sau.";
    /** Chính sách sử dụng Nominatim công cộng: tối đa một yêu cầu mỗi giây và phải tự định danh ứng dụng. */
    private static final String USER_AGENT = "se214-bds/1.0";
    private static final int SO_KET_QUA_NHO = 1000;

    private final String diaChiDichVu;
    private final Duration thoiGianCho;
    private final long khoangCachToiThieuMs;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, Boolean> ketQuaDaTra = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > SO_KET_QUA_NHO;
        }
    };
    private long lanGoiCuoiMs;

    @Autowired
    public OsmBanDoAdapter(
            @Value("${app.map.osm-url:https://nominatim.openstreetmap.org}") String diaChiDichVu,
            @Value("${app.map.timeout-ms:5000}") long thoiGianChoMs,
            @Value("${app.map.min-interval-ms:1000}") long khoangCachToiThieuMs
    ) {
        this.diaChiDichVu = diaChiDichVu.replaceAll("/+$", "");
        this.thoiGianCho = Duration.ofMillis(thoiGianChoMs);
        this.khoangCachToiThieuMs = khoangCachToiThieuMs;
        this.httpClient = HttpClient.newBuilder().connectTimeout(this.thoiGianCho).build();
    }

    @Override
    public boolean xacMinhToaDo(BigDecimal viDo, BigDecimal kinhDo, String diaChi, String khuVuc) {
        if (viDo == null || kinhDo == null || diaChi == null || diaChi.isBlank() || khuVuc == null || khuVuc.isBlank()
                || viDo.abs().compareTo(VI_DO_TOI_DA) > 0 || kinhDo.abs().compareTo(KINH_DO_TOI_DA) > 0) {
            return false;
        }
        String lat = viDo.setScale(6, RoundingMode.HALF_UP).toPlainString();
        String lon = kinhDo.setScale(6, RoundingMode.HALF_UP).toPlainString();
        synchronized (ketQuaDaTra) {
            Boolean daCo = ketQuaDaTra.get(lat + "," + lon);
            if (daCo != null) {
                return daCo;
            }
        }
        boolean hopLe = traNguoc(lat, lon);
        synchronized (ketQuaDaTra) {
            ketQuaDaTra.put(lat + "," + lon, hopLe);
        }
        return hopLe;
    }

    private boolean traNguoc(String lat, String lon) {
        URI uri = URI.create(diaChiDichVu + "/reverse?format=jsonv2&zoom=10&addressdetails=1&lat=" + lat + "&lon=" + lon);
        HttpRequest yeuCau = HttpRequest.newBuilder(uri)
                .timeout(thoiGianCho)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            choDenLuot();
            HttpResponse<String> phanHoi = httpClient.send(yeuCau, HttpResponse.BodyHandlers.ofString());
            if (phanHoi.statusCode() != 200) {
                throw giaiDoan(null);
            }
            JsonNode goc = objectMapper.readTree(phanHoi.body());
            if (goc == null || !goc.isObject()) {
                throw giaiDoan(null);
            }
            if (goc.has("error")) {
                return false;
            }
            String maQuocGia = goc.path("address").path("country_code").asString("");
            if (maQuocGia.isBlank()) {
                // Phản hồi thiếu dữ liệu: không kết luận tọa độ sai, nên cũng không lưu đệm.
                throw giaiDoan(null);
            }
            return MA_QUOC_GIA.equalsIgnoreCase(maQuocGia);
        } catch (IOException | JacksonException ex) {
            throw giaiDoan(ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw giaiDoan(ex);
        }
    }

    private synchronized void choDenLuot() throws InterruptedException {
        long conLai = lanGoiCuoiMs + khoangCachToiThieuMs - System.currentTimeMillis();
        if (conLai > 0) {
            Thread.sleep(conLai);
        }
        lanGoiCuoiMs = System.currentTimeMillis();
    }

    private static MapServiceUnavailableException giaiDoan(Throwable nguyenNhan) {
        return new MapServiceUnavailableException(
                MapServiceUnavailableException.MA_LOI_TAM_GIAN_DOAN, THONG_DIEP_GIAN_DOAN, nguyenNhan);
    }
}
