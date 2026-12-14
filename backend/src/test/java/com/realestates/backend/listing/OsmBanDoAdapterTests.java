package com.realestates.backend.listing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.realestates.backend.listing.exception.MapServiceUnavailableException;
import com.realestates.backend.listing.infrastructure.OsmBanDoAdapter;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Adapter OpenStreetMap gọi một máy chủ giả trên máy; không gọi dịch vụ thật. */
class OsmBanDoAdapterTests {

    private HttpServer mayChu;
    private final List<String> yeuCau = new ArrayList<>();
    private int maTraVe = 200;
    private String thanTraVe = "{\"address\":{\"country_code\":\"vn\"}}";

    @BeforeEach
    void setUp() throws IOException {
        mayChu = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mayChu.createContext("/reverse", trao -> {
            yeuCau.add(trao.getRequestURI().getQuery() + "|" + trao.getRequestHeaders().getFirst("User-Agent"));
            byte[] than = thanTraVe.getBytes(StandardCharsets.UTF_8);
            trao.sendResponseHeaders(maTraVe, than.length);
            try (OutputStream ra = trao.getResponseBody()) {
                ra.write(than);
            }
        });
        mayChu.start();
    }

    @AfterEach
    void tearDown() {
        mayChu.stop(0);
    }

    private OsmBanDoAdapter adapter() {
        return new OsmBanDoAdapter("http://127.0.0.1:" + mayChu.getAddress().getPort(), 2000, 0);
    }

    private static boolean xacMinh(OsmBanDoAdapter adapter, String viDo, String kinhDo) {
        return adapter.xacMinhToaDo(new BigDecimal(viDo), new BigDecimal(kinhDo), "1 Lê Lợi", "Sài Gòn");
    }

    @Test
    @DisplayName("Điểm trong Việt Nam được xác minh, có User-Agent và chỉ gọi một lần cho cùng tọa độ")
    void diemTrongVietNam() {
        OsmBanDoAdapter adapter = adapter();
        assertThat(xacMinh(adapter, "10.7769", "106.7009")).isTrue();
        assertThat(xacMinh(adapter, "10.77690", "106.70090")).isTrue();
        assertThat(yeuCau).hasSize(1);
        assertThat(yeuCau.get(0)).contains("lat=10.776900", "lon=106.700900", "|se214-bds/1.0");
    }

    @Test
    @DisplayName("Ngoài Việt Nam hoặc không có địa chỉ (giữa biển) thì không xác minh")
    void ngoaiVietNamHoacGiuaBien() {
        thanTraVe = "{\"address\":{\"country_code\":\"th\"}}";
        assertThat(xacMinh(adapter(), "13.7563", "100.5018")).isFalse();
        thanTraVe = "{\"error\":\"Unable to geocode\"}";
        assertThat(xacMinh(adapter(), "0", "0")).isFalse();
    }

    @Test
    @DisplayName("Phản hồi thiếu mã quốc gia thì báo gián đoạn, không lưu đệm, lần sau gọi lại dịch vụ")
    void phanHoiThieuDuLieuKhongLuuDem() {
        OsmBanDoAdapter adapter = adapter();
        for (String thieu : new String[] {"{}", "{\"address\":{}}"}) {
            thanTraVe = thieu;
            assertThatThrownBy(() -> xacMinh(adapter, "10.7769", "106.7009"))
                    .isInstanceOf(MapServiceUnavailableException.class);
        }
        thanTraVe = "{\"address\":{\"country_code\":\"vn\"}}";
        assertThat(xacMinh(adapter, "10.7769", "106.7009")).isTrue();
        assertThat(yeuCau).hasSize(3);
    }

    @Test
    @DisplayName("Thiếu dữ liệu hoặc ngoài miền tọa độ thì không gọi dịch vụ")
    void duLieuSaiKhongGoi() {
        assertThat(xacMinh(adapter(), "91", "106")).isFalse();
        assertThat(adapter().xacMinhToaDo(new BigDecimal("10"), new BigDecimal("106"), " ", "Sài Gòn")).isFalse();
        assertThat(yeuCau).isEmpty();
    }

    @Test
    @DisplayName("Dịch vụ lỗi, trả sai định dạng hoặc không kết nối được thì báo gián đoạn")
    void dichVuLoi() {
        maTraVe = 429;
        assertThatThrownBy(() -> xacMinh(adapter(), "10", "106")).isInstanceOf(MapServiceUnavailableException.class);
        maTraVe = 200;
        thanTraVe = "<html>";
        assertThatThrownBy(() -> xacMinh(adapter(), "10", "106")).isInstanceOf(MapServiceUnavailableException.class);
        OsmBanDoAdapter khongKetNoi = adapter();
        mayChu.stop(0);
        assertThatThrownBy(() -> xacMinh(khongKetNoi, "10", "106")).isInstanceOf(MapServiceUnavailableException.class);
    }
}
