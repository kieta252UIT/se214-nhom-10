package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.listing.application.QuanLyTinService;
import com.realestates.backend.listing.application.TinDangService;
import com.realestates.backend.listing.domain.AnhTinRepository;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport;
import com.realestates.backend.moderation.KiemDuyetPgTestSupport.TaiKhoanSession;
import com.realestates.backend.moderation.application.KiemDuyetService;
import com.realestates.backend.wallet.application.payment.CongThanhToanPort;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.infrastructure.payment.payos.CongThanhToanPayosAdapter;
import com.realestates.backend.wallet.infrastructure.payment.payos.PayosGia;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Luồng nạp ví qua cổng payOS trên PostgreSQL: tạo yêu cầu nạp, nhận webhook đã ký, cộng ví một lần,
 * và nguồn đối soát. payOS được thay bằng máy chủ giả tại 127.0.0.1; không có lời gọi nào ra payOS thật.
 */
@SpringBootTest(properties = {
        "app.repository.type=postgres", "app.security.allowed-origins=https://localhost",
        "app.payment.mode=payos",
        "app.payment.payos.client-id=" + PayosGia.CLIENT_ID,
        "app.payment.payos.api-key=" + PayosGia.API_KEY,
        "app.payment.payos.checksum-key=" + PayosGia.CHECKSUM_KEY
})
@AutoConfigureMockMvc
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class PostgreSqlPayosNapViTests {

    private static final PayosGia PAYOS = new PayosGia();
    private static final DateTimeFormatter GIO_VN =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    @DynamicPropertySource
    static void payosGia(DynamicPropertyRegistry registry) {
        registry.add("app.payment.payos.base-url", PAYOS::baseUrl);
    }

    @AfterAll
    static void dong() {
        PAYOS.close();
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired PlatformTransactionManager tx;
    @Autowired TaiKhoanRepository accounts;
    @Autowired PhienXacThucRepository sessions;
    @Autowired AnhTinRepository photos;
    @Autowired TinDangService listings;
    @Autowired QuanLyTinService management;
    @Autowired KiemDuyetService moderation;
    @Autowired AuthBrowserSessionLifecyclePort auth;
    @Autowired AuthSessionCookieConfig cookies;
    @Autowired CongThanhToanPort cong;

    private JsonNode taoYeuCauNap(TaiKhoanSession user, long soTien) throws Exception {
        String csrf = auth.issueSessionCsrfToken(user.rawCookie());
        MvcResult res = mvc.perform(post("/api/me/wallet/deposits").contentType("application/json")
                        .content(json.writeValueAsBytes(Map.of("soTienVnd", soTien)))
                        .cookie(new Cookie(cookies.getSessionCookieName(), user.rawCookie()),
                                new Cookie(cookies.getCsrfCookieName(), csrf))
                        .header("X-CSRF-Token", csrf).header("Origin", "https://localhost")
                        .header("Idempotency-Key", UUID.randomUUID().toString()))
                .andReturn();
        assertThat(res.getResponse().getStatus()).as(res.getResponse().getContentAsString()).isEqualTo(201);
        return json.readTree(res.getResponse().getContentAsByteArray());
    }

    private MvcResult guiWebhook(String body) throws Exception {
        return mvc.perform(post("/api/payments/webhook/payos").contentType("application/json").content(body))
                .andReturn();
    }

    private long soDu(TaiKhoanSession user) {
        return db.queryForObject("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE tai_khoan_id = ?", Long.class,
                user.taiKhoan().getId());
    }

    @Test
    @DisplayName("payOS: nạp ví tạo link thật, webhook đã ký cộng ví đúng một lần, đối soát thấy khoản thu")
    void napViQuaPayos() throws Exception {
        assertThat(cong).isInstanceOf(CongThanhToanPayosAdapter.class);
        var fixtures = new KiemDuyetPgTestSupport(db, tx, accounts, sessions, photos, listings, management,
                moderation, auth);
        TaiKhoanSession user = fixtures.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);

        JsonNode nap = taoYeuCauNap(user, 50_000);
        String maYeuCau = nap.get("maYeuCauNap").asString();
        long orderCode = db.queryForObject("SELECT order_code FROM se214.phien_payos WHERE ma_yeu_cau_nap = ?",
                Long.class, maYeuCau);
        PayosGia.Link link = PAYOS.linkTheoOrderCode(orderCode);
        assertThat(PAYOS.loi()).isEmpty();
        assertThat(link.amount()).isEqualTo(50_000);
        assertThat(nap.get("urlThanhToan").asString()).isEqualTo("https://pay.payos.vn/web/" + link.id());
        assertThat(nap.get("maNhaCungCap").asString()).isEqualTo("payos");
        assertThat(nap.get("laMoPhong").booleanValue()).isFalse();
        assertThat(nap.get("trangThai").asString()).isEqualTo("cho_thanh_toan");
        assertThat(soDu(user)).isZero();

        Instant thuLuc = Instant.now().minusSeconds(2);
        String webhook = PAYOS.webhookDaThu(link, 50_000, GIO_VN.format(thuLuc));

        // Sửa số tiền sau khi ký: bị từ chối, ví không đổi.
        MvcResult giaMao = guiWebhook(webhook.replace("\"amount\":50000", "\"amount\":10000000"));
        assertThat(giaMao.getResponse().getStatus()).isEqualTo(401);
        assertThat(soDu(user)).isZero();

        MvcResult lan1 = guiWebhook(webhook);
        assertThat(lan1.getResponse().getStatus()).as(lan1.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode kq1 = json.readTree(lan1.getResponse().getContentAsByteArray());
        assertThat(kq1.get("hanhDong").asString()).isEqualTo("CONG_VI_MOT_LAN");
        assertThat(kq1.get("maThuTienCong").asString()).isEqualTo("PAYOS_" + link.id());
        assertThat(soDu(user)).isEqualTo(50_000);

        // payOS gửi lại cùng webhook: vẫn 2xx, không cộng lần hai.
        MvcResult lan2 = guiWebhook(webhook);
        assertThat(lan2.getResponse().getStatus()).as(lan2.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(json.readTree(lan2.getResponse().getContentAsByteArray()).get("daGhiNhanTruocDo").booleanValue())
                .isTrue();
        assertThat(soDu(user)).isEqualTo(50_000);
        assertThat(db.queryForObject("""
                SELECT count(*) FROM se214.giao_dich_vi g JOIN se214.vi_dien_tu v ON v.id = g.vi_id
                WHERE v.tai_khoan_id = ? AND g.loai = 'nap_tien' AND g.ma_thu_tien_cong = ?
                """, Integer.class, user.taiKhoan().getId(), "PAYOS_" + link.id())).isEqualTo(1);

        NguonDoiSoatDocLap nguon = cong.layNguonThuTienDocLapTheoKy(thuLuc.minusSeconds(60), thuLuc.plusSeconds(60));
        assertThat(nguon.laThieuNguonHoacLoi()).isFalse();
        assertThat(nguon.danhSachKhoanThu()).filteredOn(k -> k.maYeuCauNap().equals(maYeuCau)).singleElement()
                .satisfies(k -> {
                    assertThat(k.maThuTienCong()).isEqualTo("PAYOS_" + link.id());
                    assertThat(k.soTienVnd()).isEqualByComparingTo("50000");
                    assertThat(k.daGuiCallback()).isTrue();
                });
    }

    @Test
    @DisplayName("payOS: dữ liệu mẫu khi xác nhận địa chỉ webhook (ký đúng, orderCode lạ) nhận 2xx và bị bỏ qua")
    void webhookXacNhanDiaChi() throws Exception {
        ObjectNode data = json.createObjectNode();
        data.put("orderCode", 123);
        data.put("amount", 3000);
        data.put("description", "VQRIO123");
        data.put("paymentLinkId", "124c33293c43417ab7879e14c8d9eb18");
        data.put("code", "00");
        data.put("transactionDateTime", "2023-02-04 18:25:00");

        MvcResult res = guiWebhook(PayosGia.webhook(data, PayosGia.CHECKSUM_KEY));

        assertThat(res.getResponse().getStatus()).as(res.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(json.readTree(res.getResponse().getContentAsByteArray()).get("hanhDong").asString())
                .isEqualTo("BO_QUA_KHONG_LIEN_QUAN");
        assertThat(guiWebhook(PayosGia.webhook(data, "khoa-sai")).getResponse().getStatus()).isEqualTo(401);
    }
}
