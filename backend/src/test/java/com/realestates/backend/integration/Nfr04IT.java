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
import com.realestates.backend.wallet.application.ViDienTuApplicationService;
import com.realestates.backend.wallet.infrastructure.payment.CongThanhToanMoPhongAdapter;
import com.realestates.backend.wallet.infrastructure.payment.KichBanGiaLapCallback;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Run only via scripts/nfr/run-nfr-04.ps1 against its disposable database. */
@EnabledIfEnvironmentVariable(named = "NFR04_CONTAINER", matches = "[0-9a-f]{64}")
@SpringBootTest(properties = {
        "app.repository.type=postgres", "app.map.mode=sandbox",
        "app.security.allowed-origins=https://localhost", "app.wallet.allow-test-balance-seed=true",
        "app.payment.mode=mo_phong", "app.payment.simulator-store-path=target/nfr04-${NFR04_CONTAINER}.json",
        "spring.datasource.hikari.maximum-pool-size=10"
})
@AutoConfigureMockMvc
@ContextConfiguration(initializers = TestDatabaseSettings.SpringInitializer.class)
class Nfr04IT {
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
    @Autowired ViDienTuApplicationService wallets;
    @Autowired CongThanhToanMoPhongAdapter gateway;

    record Write(String name, Supplier<MockHttpServletRequestBuilder> request, String identity) {}
    record Result(int status, JsonNode body) {}
    private final String container = System.getenv("NFR04_CONTAINER");
    private final TestDatabaseSettings settings = TestDatabaseSettings.fromEnvironment();

    private Write userWrite(String name, TaiKhoanSession user, String path, Object data, String identity) {
        String csrf = auth.issueSessionCsrfToken(user.rawCookie());
        String key = UUID.randomUUID().toString();
        byte[] payload = json.writeValueAsBytes(data);
        return new Write(name, () -> post(path).contentType("application/json").content(payload)
                .cookie(new Cookie(cookies.getSessionCookieName(), user.rawCookie()),
                        new Cookie(cookies.getCsrfCookieName(), csrf))
                .header("X-CSRF-Token", csrf).header("Origin", "https://localhost")
                .header("Idempotency-Key", key), identity);
    }

    private Result send(Write write) throws Exception {
        var response = mvc.perform(write.request().get()).andReturn().getResponse();
        return new Result(response.getStatus(), json.readTree(response.getContentAsByteArray()));
    }

    private Result successful(Write write, int expected) throws Exception {
        Result result = send(write);
        assertThat(result.status()).as("%s response %s", write.name(), result.body()).isEqualTo(expected);
        assertThat(result.body().path(write.identity()).asString()).isNotBlank();
        return result;
    }

    private String docker(String... arguments) throws Exception {
        var command = new ArrayList<>(List.of("docker"));
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        assertThat(process.waitFor(35, TimeUnit.SECONDS)).as("Docker timeout").isTrue();
        String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).trim();
        assertThat(process.exitValue()).as("docker %s", output).isZero();
        return output;
    }

    private int count(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args);
    }

    @Test
    void interruptFourWritesThenRetryAndReplay() throws Exception {
        var labels = json.readTree(docker("inspect", "-f", "{{json .Config.Labels}}", container));
        assertThat(labels.path("se214.nfr04").asString())
                .isEqualTo("disposable");
        String endpoint = docker("port", container, "5432/tcp");
        assertThat(endpoint).matches("127[.]0[.]0[.]1:[0-9]+");
        assertThat(settings.url()).isEqualTo("jdbc:postgresql://" + endpoint + "/s3_nfr_04_test");
        db.execute(Files.readString(Path.of("../scripts/nfr/seed-nfr-sprint-3.sql")));
        assertThat(count("SELECT count(*) FROM se214.tai_khoan")).isEqualTo(1000);
        assertThat(count("SELECT count(*) FROM se214.tin_bat_dong_san")).isEqualTo(10000);

        var fixtures = new KiemDuyetPgTestSupport(db, tx, accounts, sessions, photos, listings, management,
                moderation, auth);
        var payer = fixtures.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        var buyer = fixtures.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        var seller = fixtures.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        var claimant = fixtures.taoTaiKhoan(VaiTroTaiKhoan.NGUOI_DUNG);
        var moderator = fixtures.taoTaiKhoan(VaiTroTaiKhoan.KIEM_DUYET_VIEN);
        var deposit = successful(userWrite("deposit", payer, "/api/me/wallet/deposits",
                Map.of("soTienVnd", 100000), "id"), 201).body();
        String depositCode = deposit.get("maYeuCauNap").asString();
        var callback = gateway.taoCallbackGiaLap(depositCode, KichBanGiaLapCallback.DUNG_HAN);
        Write credit = new Write("webhook", () -> post("/api/payments/webhook/{code}", callback.maNhaCungCapHeader())
                .contentType("application/json").content(callback.rawPayload())
                .header("X-Payment-Signature", callback.chuKyHeader())
                .header("X-Payment-Timestamp", callback.thoiDiemKyHeader())
                .header("X-Payment-Event-Id", callback.maSuKienWebhook())
                .header("X-Payment-Provider", callback.maNhaCungCapHeader()), "maThuTienCong");

        UUID listing = fixtures.taoTinDaDuyet(buyer, moderator).tinId();
        UUID buyerWallet = wallets.khoiTaoSoDuThu(buyer.rawCookie(), new BigDecimal("500000"), "NFR04").viId();
        Write purchase = buy(buyer, listing);
        UUID photo = fixtures.luuAnhTam(seller.taiKhoan().getId());
        Write publish = userWrite("listing", seller, "/api/listings",
                KiemDuyetPgTestSupport.duLieuTin("Căn hộ NFR04 gần công viên", List.of(photo.toString())), "tinId");

        wallets.khoiTaoSoDuThu(claimant.rawCookie(), new BigDecimal("500000"), "NFR04");
        var original = successful(buy(claimant, fixtures.taoTinDaDuyet(claimant, moderator).tinId()), 200);
        UUID transaction = UUID.fromString(original.body().get("maGiaoDich").asString());
        UUID evidence = UUID.randomUUID();
        db.update("""
                INSERT INTO se214.anh_khieu_nai
                (id, nguoi_tai_id, khoa_tep, ten_tep_goc, mime_type, kich_thuoc_byte, sha256, ma_y_dinh, trang_thai)
                VALUES (?, ?, ?, 'test.png', 'image/png', 1024, repeat('a',64), ?, 'tam')
                """, evidence, claimant.taiKhoan().getId(), evidence.toString(), UUID.randomUUID().toString());
        Write complain = userWrite("complaint", claimant, "/api/me/complaints",
                Map.of("giaoDichGocId", transaction, "lyDo", "Kiểm tra lỗi ghi khiếu nại", "anhBangChungIds", List.of(evidence)), "id");

        List<Write> writes = List.of(credit, purchase, publish, complain);
        var fixture = new Fixture(depositCode, buyerWallet, listing, seller.taiKhoan().getId(), photo, transaction, evidence);
        verifyState(fixture, "before", false);
        var committed = committedRows(fixture);
        interrupt(writes);
        assertThat(committedRows(fixture)).as("Committed rows after recovery").isEqualTo(committed);
        System.out.printf("NFR04 committed unchanged: deposit=%s buyerListing=%s originalPurchase=%s%n",
                fixture.deposit(), fixture.listing(), fixture.transaction());
        verifyState(fixture, "recovered", false);
        var retry = batch(writes, "retry");
        verifyState(fixture, "retry", true);
        var replay = batch(writes, "replay");
        verifyState(fixture, "replay", true);
        for (int i = 0; i < writes.size(); i++) {
            String field = writes.get(i).identity();
            assertThat(replay.get(i).body().get(field)).isEqualTo(retry.get(i).body().get(field));
        }
        assertThat(retry.get(0).body().get("hanhDong").asString()).isEqualTo("CONG_VI_MOT_LAN");
        assertThat(replay.get(0).body().get("hanhDong").asString()).isEqualTo("DA_GHI_NHAN_BO_QUA_LAP");
    }

    private Write buy(TaiKhoanSession user, UUID listing) {
        return userWrite("purchase", user, "/api/listings/" + listing + "/boost-purchases",
                Map.of("maGoi", "30_ngay", "dongYCongDon", false), "maGiaoDich");
    }

    private List<Result> batch(List<Write> writes, String phase) throws Exception {
        try (var pool = Executors.newFixedThreadPool(writes.size())) {
            var tasks = writes.stream().map(w -> (Callable<Result>) () -> {
                Result result = successful(w, switch (w.name()) {
                    case "listing" -> 201;
                    case "complaint" -> phase.equals("retry") ? 201 : 200;
                    default -> 200;
                });
                System.out.printf("NFR04 %s %s HTTP=%d id=%s%n", phase, w.name(), result.status(),
                        result.body().get(w.identity()));
                return result;
            }).toList();
            var results = new ArrayList<Result>();
            for (var future : pool.invokeAll(tasks, 45, TimeUnit.SECONDS)) {
                results.add(future.get());
            }
            return results;
        }
    }

    // Compare the full rows before retry, while no successful write has changed them.
    private Map<String, Object> committedRows(Fixture f) {
        return db.queryForMap("""
                SELECT to_jsonb(d)::text AS deposit, to_jsonb(t)::text AS listing,
                       to_jsonb(v)::text AS buyer_wallet, to_jsonb(b)::text AS buyer_seed,
                       to_jsonb(g)::text AS original_payment, to_jsonb(l)::text AS purchase,
                       to_jsonb(p)::text AS package, to_jsonb(c)::text AS claimant_listing,
                       to_jsonb(w)::text AS claimant_wallet, to_jsonb(s)::text AS claimant_seed
                FROM se214.yeu_cau_nap_vi d
                JOIN se214.tin_bat_dong_san t ON t.id=?
                JOIN se214.vi_dien_tu v ON v.id=?
                JOIN se214.giao_dich_vi b ON b.vi_id=v.id AND b.loai='khoi_tao_thu_nghiem'
                JOIN se214.giao_dich_vi g ON g.id=? AND g.trang_thai='thanh_cong'
                JOIN se214.lan_mua_goi l ON l.giao_dich_vi_id=g.id
                JOIN se214.goi_day_tin p ON p.id=l.goi_id
                JOIN se214.tin_bat_dong_san c ON c.id=p.tin_id
                JOIN se214.vi_dien_tu w ON w.id=g.vi_id
                JOIN se214.giao_dich_vi s ON s.vi_id=w.id AND s.loai='khoi_tao_thu_nghiem'
                WHERE d.ma_yeu_cau_nap=?
                """, f.listing(), f.wallet(), f.transaction(), f.deposit());
    }

    private void interrupt(List<Write> writes) throws Exception {
        // The four AFTER triggers hold real transactions open until PostgreSQL shuts down.
        List<String> tables = List.of("su_kien_thanh_toan", "lan_mua_goi", "yeu_cau_ghi", "anh_khieu_nai");
        db.execute("""
                CREATE FUNCTION se214.nfr04_pause() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    PERFORM pg_advisory_xact_lock(44004, TG_ARGV[0]::integer);
                    RETURN NEW;
                END $$;
                """);
        try (var pool = Executors.newFixedThreadPool(4);
             var blocker = settings.connect(); var statement = blocker.createStatement()) {
            for (int i = 0; i < tables.size(); i++) {
                String event = tables.get(i).equals("anh_khieu_nai") ? "UPDATE" : "INSERT";
                statement.execute("SELECT pg_advisory_lock(44004," + i + ")");
                db.execute("CREATE TRIGGER nfr04 AFTER " + event + " ON se214." + tables.get(i)
                        + " FOR EACH ROW EXECUTE FUNCTION se214.nfr04_pause('" + i + "')");
            }
            List<Future<Result>> calls = writes.stream().map(w -> pool.submit(() -> send(w))).toList();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            int waiting;
            do {
                waiting = count("""
                        SELECT count(DISTINCT objid) FROM pg_locks
                        WHERE locktype='advisory' AND classid=44004 AND NOT granted
                        """);
                if (waiting == 4) break;
                for (int i = 0; i < calls.size(); i++) {
                    if (calls.get(i).isDone()) {
                        throw new AssertionError(writes.get(i).name() + " " + calls.get(i).get());
                    }
                }
                Thread.sleep(50);
            } while (System.nanoTime() < deadline);
            assertThat(waiting).isEqualTo(4);
            System.out.println("NFR04 waiting=" + waiting);
            long start = System.nanoTime();
            boolean crash = "kill".equals(System.getenv("NFR04_MODE"));
            if (crash) {
                docker("kill", "--signal=SIGKILL", container);
            } else {
                docker("stop", "-t", "15", container);
            }
            String exit = docker("inspect", "-f", "{{.State.ExitCode}}", container);
            System.out.printf("NFR04 mode=%s exit=%s%n", crash ? "kill" : "stop", exit);
            assertThat(exit).isEqualTo(crash ? "137" : "0");
            assertThat(docker("inspect", "-f", "{{.State.Running}}", container)).isEqualTo("false");
            for (int i = 0; i < writes.size(); i++) {
                Result result = calls.get(i).get(15, TimeUnit.SECONDS);
                System.out.printf("NFR04 interrupted %s HTTP=%d %s%n", writes.get(i).name(),
                        result.status(), result.body().path("maLoi").asString());
                String flow = writes.get(i).name();
                assertThat(result.status()).as("%s HTTP status during outage", flow).isEqualTo(503);
                assertThat(result.body().path("maLoi").asString()).as("%s error code", flow)
                        .isEqualTo("TAM_GIAN_DOAN");
            }
            long restart = System.nanoTime();
            docker("start", container);
            for (int i = 0; i < 100; i++) {
                try (var connection = settings.connect()) {
                    if (connection.isValid(1)) break;
                } catch (SQLException ex) {
                    if (i == 99) throw ex;
                }
                Thread.sleep(200);
            }
            long ready = System.nanoTime();
            if (crash) {
                String logs = docker("logs", "--tail", "15", container);
                assertThat(logs).containsSubsequence("automatic recovery in progress", "redo starts at",
                        "redo done at", "database system is ready to accept connections");
                logs.lines().filter(line -> line.contains("automatic recovery") || line.contains("redo "))
                        .forEach(line -> System.out.println("NFR04 WAL " + line));
            }
            System.out.printf("NFR04 stop_to_ready_ms=%d start_to_ready_ms=%d%n",
                    (ready - start) / 1000000, (ready - restart) / 1000000);
        }
        for (String table : tables) {
            db.execute("DROP TRIGGER nfr04 ON se214." + table);
        }
        db.execute("DROP FUNCTION se214.nfr04_pause()");
    }

    record Fixture(String deposit, UUID wallet, UUID listing, UUID seller, UUID photo, UUID transaction, UUID evidence) {}

    private void verifyState(Fixture f, String phase, boolean written) {
        int n = written ? 1 : 0;
        UUID payerWallet = db.queryForObject("SELECT vi_id FROM se214.yeu_cau_nap_vi WHERE ma_yeu_cau_nap=?",
                UUID.class, f.deposit());
        int credit = count("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id=?", payerWallet);
        int balance = count("SELECT so_du_vnd FROM se214.vi_dien_tu WHERE id=?", f.wallet());
        int deposits = count("SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id=? AND loai='nap_tien'", payerWallet);
        int purchases = count("SELECT count(*) FROM se214.giao_dich_vi WHERE vi_id=? AND loai='mua_goi'", f.wallet());
        int listingsCount = count("SELECT count(*) FROM se214.tin_bat_dong_san WHERE chu_id=?", f.seller());
        int complaints = count("SELECT count(*) FROM se214.khieu_nai_giao_dich WHERE giao_dich_goc_id=?", f.transaction());
        System.out.printf("NFR04 %s credit=%d buyer=%d deposits=%d purchases=%d listings=%d complaints=%d%n",
                phase, credit, balance, deposits, purchases, listingsCount, complaints);
        int quota = count("SELECT coalesce(sum(so_tin_moi),0) FROM se214.han_muc_thang WHERE tai_khoan_id=?",
                f.seller());
        System.out.printf("NFR04 %s quota=%d%n", phase, quota);
        assertThat(quota).as("BR-09 %s", phase).isEqualTo(n);
        assertThat(credit).isEqualTo(n * 100000);
        assertThat(balance).isEqualTo(500000 - n * 179000);
        assertThat(List.of(deposits, purchases, listingsCount, complaints)).containsOnly(n);
        assertThat(db.queryForObject("SELECT trang_thai FROM se214.yeu_cau_nap_vi WHERE ma_yeu_cau_nap=?",
                String.class, f.deposit())).isEqualTo(written ? "thanh_cong" : "cho_thanh_toan");
        assertThat(count("""
                SELECT count(*) FROM se214.su_kien_thanh_toan s JOIN se214.yeu_cau_nap_vi y
                ON y.id=s.yeu_cau_nap_vi_id WHERE y.ma_yeu_cau_nap=? AND s.hanh_dong='CONG_VI_MOT_LAN'
                """, f.deposit())).isEqualTo(n);
        assertThat(count("SELECT count(*) FROM se214.goi_day_tin WHERE tin_id=?", f.listing())).isEqualTo(n);
        assertThat(count("""
                SELECT count(*) FROM se214.lan_mua_goi l JOIN se214.giao_dich_vi g ON g.id=l.giao_dich_vi_id
                WHERE g.vi_id=? AND l.gia_da_mua=179000
                """, f.wallet())).isEqualTo(n);
        assertThat(count("""
                SELECT count(*) FROM se214.phien_ban_tin p JOIN se214.tin_bat_dong_san t
                ON t.id=p.tin_id WHERE t.chu_id=?
                """, f.seller())).isEqualTo(n);
        assertThat(count("SELECT count(*) FROM se214.yeu_cau_ghi WHERE tai_khoan_id=?", f.seller())).isEqualTo(n);
        for (String table : List.of("anh_tin", "anh_khieu_nai")) {
            UUID id = table.equals("anh_tin") ? f.photo() : f.evidence();
            assertThat(db.queryForObject("SELECT trang_thai FROM se214." + table + " WHERE id=?", String.class, id))
                    .isEqualTo(written ? "da_gan" : "tam");
        }
        for (UUID wallet : List.of(payerWallet, f.wallet())) {
            assertThat(count("""
                    SELECT coalesce(sum(CASE WHEN chieu_bien_dong='cong' THEN so_tien ELSE -so_tien END),0)
                    FROM se214.giao_dich_vi WHERE vi_id=? AND trang_thai='thanh_cong'
                    """, wallet)).isEqualTo(wallet.equals(payerWallet) ? credit : balance);
        }
    }
}
