package com.realestates.backend.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.auth.application.AuthBrowserSessionLifecyclePort;
import com.realestates.backend.auth.domain.PhienXacThuc;
import com.realestates.backend.auth.domain.PhienXacThucRepository;
import com.realestates.backend.auth.domain.TaiKhoan;
import com.realestates.backend.auth.domain.TaiKhoanRepository;
import com.realestates.backend.auth.domain.TrangThaiTaiKhoan;
import com.realestates.backend.auth.domain.VaiTroTaiKhoan;
import com.realestates.backend.complaint.application.AnhKhieuNaiService;
import com.realestates.backend.complaint.domain.KhieuNaiRepository.Anh;
import com.realestates.backend.complaint.infrastructure.InMemoryKhieuNaiRepository;
import com.realestates.backend.config.AuthSessionCookieConfig;
import com.realestates.backend.database.TestDatabaseSettings;
import com.realestates.backend.wallet.domain.GiaoDichVi;
import com.realestates.backend.wallet.domain.GiaoDichViRepository;
import com.realestates.backend.wallet.domain.ViDienTuRepository;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ContextConfiguration;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "app.repository.type=in-memory")
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class InMemoryKhieuNaiHttpTests {
    @LocalServerPort int port;
    @Autowired TaiKhoanRepository taiKhoan;
    @Autowired PhienXacThucRepository phien;
    @Autowired AuthBrowserSessionLifecyclePort session;
    @Autowired AuthSessionCookieConfig cookies;
    @Autowired ViDienTuRepository vi;
    @Autowired GiaoDichViRepository so;
    @Autowired AnhKhieuNaiService worker;
    private final String raw = UUID.randomUUID().toString();
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void hangDonKhongGiuMaTaiVaPutCuKhongTaoHaiHangDonTrongBoNho() {
        var repo = new InMemoryKhieuNaiRepository(vi, so, taiKhoan);
        UUID chu = UUID.randomUUID();
        Anh cu = new Anh(UUID.randomUUID(), chu, "complaints/cu.png", "a.png", "image/png",
                100, "a".repeat(64), raw, Instant.now().minusSeconds(3601), "cho_tai");
        repo.themAnh(cu);
        var lanDau = repo.choDonSauLoi(cu, cu.taoLuc()).orElseThrow();
        assertThat(repo.phatLaiAnh(chu, raw)).isEmpty();
        Anh moi = new Anh(UUID.randomUUID(), chu, "complaints/moi.png", "a.png", "image/png",
                100, cu.sha256(), raw, Instant.now(), "cho_tai");
        repo.themAnh(moi);
        Instant lucLoi = Instant.now();
        var khiPutVe = repo.choDonSauLoi(cu, lucLoi).orElseThrow();
        assertThat(khiPutVe.taoLuc()).isEqualTo(lucLoi);
        repo.xoaHangChoDon(lanDau.id());
        assertThat(repo.choDon(100, 0)).containsExactly(khiPutVe);
        assertThat(repo.phatLaiAnh(chu, raw)).contains(moi);
        repo.danhDauQuaHan(Instant.now().plusSeconds(1));
        assertThat(repo.phatLaiAnh(chu, raw)).isEmpty();
    }

    private UUID taoPhien(String maCookie, VaiTroTaiKhoan vaiTro) {
        UUID chu = UUID.randomUUID();
        Instant now = Instant.now();
        taiKhoan.save(TaiKhoan.khoiPhucTuLuuTru(chu, UUID.randomUUID(), chu + "@example.test", "Người thử",
                "0901234567", vaiTro, TrangThaiTaiKhoan.HOAT_DONG, true, 0L,
                "san_sang", null, now, now, now));
        phien.save(new PhienXacThuc(UUID.randomUUID(), chu, session.hashSessionCookie(maCookie), 0L, now, null, null,
                UUID.randomUUID(), new byte[]{1}, new byte[]{2}, now.plusSeconds(3600), "v1", 0L, null, null, false));
        return chu;
    }

    @Test
    void tuKhoaChuaKyTuNulQuaTomcatTra400() throws Exception {
        taoPhien(raw, VaiTroTaiKhoan.QUAN_TRI_VIEN);
        try (var client = HttpClient.newHttpClient()) {
            var req = request("/api/admin/complaints?tuKhoa=a%00b").GET().build();
            var res = client.send(req, HttpResponse.BodyHandlers.ofString());
            assertThat(res.statusCode()).as(res.body()).isEqualTo(400);
            assertThat(json.readTree(res.body()).get("maLoi").asString()).isEqualTo("DU_LIEU_KHONG_HOP_LE");
        }
    }

    @Test
    void adminQuaTomcatDocDuyetVaPhatLai() throws Exception {
        UUID chu = taoPhien(raw, VaiTroTaiKhoan.NGUOI_DUNG);
        String admin = UUID.randomUUID().toString();
        taoPhien(admin, VaiTroTaiKhoan.QUAN_TRI_VIEN);
        var goc = so.save(GiaoDichVi.taoButToanTruTien(vi.createIfAbsent(chu).id(), "mua_goi",
                BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO, raw, "Mua gói", Instant.now()));
        try (var client = HttpClient.newHttpClient()) {
            var tep = client.send(upload(PostgreSqlKhieuNaiTests.anh("png")), HttpResponse.BodyHandlers.ofString());
            String body = """
                    {"giaoDichGocId":"%s","lyDo":"Thiếu ngày sử dụng","anhBangChungIds":["%s"]}
                    """.formatted(goc.id(), json.readTree(tep.body()).get("id").asString());
            var gui = request("/api/me/complaints").header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var phieu = client.send(gui, HttpResponse.BodyHandlers.ofString());
            assertThat(phieu.statusCode()).isEqualTo(201);
            String id = json.readTree(phieu.body()).get("id").asString();
            String api = "/api/admin/complaints";
            var ds = client.send(request(api + "?tuKhoa=" + id, admin).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(ds.statusCode()).isEqualTo(200);
            assertThat(json.readTree(ds.body()).get("tongSo").asLong()).isOne();
            var duyet = request(api + "/" + id + "/decision", admin).header("Content-Type","application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"quyetDinh":"da_chap_thuan","lyDo":"Đã xác minh","soTienBuVnd":7}
                            """)).build();
            var kq = client.send(duyet, HttpResponse.BodyHandlers.ofString());
            assertThat(kq.statusCode()).as(kq.body()).isEqualTo(200);
            assertThat(client.send(duyet, HttpResponse.BodyHandlers.ofString()).body()).isEqualTo(kq.body());
            assertThat(vi.findByTaiKhoanId(chu).orElseThrow().soDuVnd()).isEqualByComparingTo("7");
            var ct = client.send(request(api + "/" + id, admin).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(ct.statusCode()).isEqualTo(200);
            assertThat(json.readTree(ct.body()).get("phanThietHaiChuaBuVnd").asLong()).isEqualTo(3);
        }
    }

    @Test
    void ts015MultipartQuaTomcatVaGuiPhieuTrongBoNho() throws Exception {
        UUID chu = taoPhien(raw, VaiTroTaiKhoan.NGUOI_DUNG);
        Instant now = Instant.now();
        var goc = so.save(GiaoDichVi.taoButToanCongTien(vi.createIfAbsent(chu).id(), "nap_tien",
                BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN, raw, "Nạp thử", now));
        byte[] png = PostgreSqlKhieuNaiTests.pngDung10M();
        try (var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build()) {
            var nho = client.send(upload(PostgreSqlKhieuNaiTests.anh("png")), HttpResponse.BodyHandlers.ofString());
            assertThat(nho.statusCode()).as(nho.body()).isEqualTo(201);
            var response = client.send(upload(png), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
            var a = json.readTree(response.body());
            assertThat(a.get("kichThuocByte").asLong()).isEqualTo(10000000);
            assertThat(a.get("dinhDang").asString()).isEqualTo("image/png");
            var quaLon = client.send(upload(Arrays.copyOf(png, 10000001)), HttpResponse.BodyHandlers.ofString());
            assertThat(quaLon.statusCode()).as(quaLon.body()).isEqualTo(413);
            String body = """
                    {"giaoDichGocId":"%s","lyDo":"Thiếu số dư sau khi nạp","anhBangChungIds":["%s"]}
                    """.formatted(goc.id(), a.get("id").asString());
            var gui = request("/api/me/complaints").header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var moi = client.send(gui, HttpResponse.BodyHandlers.ofString());
            assertThat(moi.statusCode()).as(moi.body()).isEqualTo(201);
            assertThat(client.send(gui, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
            String id = json.readTree(moi.body()).get("id").asString();
            var trang = client.send(request("/api/me/complaints").GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(trang.statusCode()).isEqualTo(200);
            assertThat(json.readTree(trang.body()).get("noiDung").get(0).get("id").asString()).isEqualTo(id);
            var phieu = client.send(request("/api/me/complaints/" + id).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(phieu.statusCode()).isEqualTo(200);
            assertThat(json.readTree(phieu.body()).get("anhBangChung").get(0).get("id").asString())
                    .isEqualTo(a.get("id").asString());
            worker.donQuaHan(now.plusSeconds(7200));
            var tam = request(json.readTree(nho.body()).get("urlNoiDung").asString()).GET().build();
            assertThat(client.send(tam, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(404);
            var doc = request(a.get("urlNoiDung").asString()).GET().build();
            var anh = client.send(doc, HttpResponse.BodyHandlers.ofByteArray());
            assertThat(anh.statusCode()).isEqualTo(200);
            assertThat(Arrays.equals(anh.body(), png)).isTrue();
        }
    }

    private HttpRequest.Builder request(String path) {
        return request(path, raw);
    }

    private HttpRequest.Builder request(String path, String raw) {
        String csrf = session.issueSessionCsrfToken(raw);
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(30))
                .header("Cookie", cookies.getSessionCookieName() + "=" + raw + "; " + cookies.getCsrfCookieName() + "=" + csrf)
                .header("Origin", "https://localhost").header("X-CSRF-Token", csrf)
                .header("X-Forwarded-Host", "localhost").header("X-Forwarded-Proto", "https")
                .header("Idempotency-Key", UUID.randomUUID().toString());
    }

    private HttpRequest upload(byte[] bytes) {
        String boundary = UUID.randomUUID().toString();
        String dau = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.png\"\r\n"
                + "Content-Type: image/png\r\n\r\n";
        return request("/api/complaint-images").header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(dau),
                        HttpRequest.BodyPublishers.ofByteArray(bytes),
                        HttpRequest.BodyPublishers.ofString("\r\n--" + boundary + "--\r\n"))).build();
    }
}
