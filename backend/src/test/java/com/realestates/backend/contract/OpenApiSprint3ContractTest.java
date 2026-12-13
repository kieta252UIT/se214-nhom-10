package com.realestates.backend.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.realestates.backend.wallet.application.payment.KhoanThuDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.NguonDoiSoatDocLap;
import com.realestates.backend.wallet.application.payment.TrangThaiNguonDoiSoat;
import com.realestates.backend.wallet.domain.payment.CheDoCongThanhToan;
import com.realestates.backend.wallet.domain.payment.TrangThaiKetQuaCong;
import com.realestates.backend.wallet.infrastructure.payment.XuatNguonDoiSoatDocLapAdapter;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Kiểm chứng hợp đồng OpenAPI 3.1.1 Sprint 3 ({@code docs/sprint-3/openapi-sprint-3.yaml}),
 * tương thích với adapter S3-02 ({@link XuatNguonDoiSoatDocLapAdapter}) và TypeScript types của frontend.
 */
class OpenApiSprint3ContractTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$"
    );

    private static Path repoRoot;
    private static Map<String, Object> openApi;
    private static Map<String, Object> schemas;

    @BeforeAll
    static void loadContract() throws IOException {
        Path cwd = Path.of("").toAbsolutePath().normalize();
        if (Files.exists(cwd.resolve("docs/sprint-3/openapi-sprint-3.yaml"))) {
            repoRoot = cwd;
        } else if (Files.exists(cwd.resolve("../docs/sprint-3/openapi-sprint-3.yaml"))) {
            repoRoot = cwd.resolve("..").normalize();
        } else {
            throw new IllegalStateException("Không tìm thấy docs/sprint-3/openapi-sprint-3.yaml từ " + cwd);
        }

        String yamlContent = Files.readString(repoRoot.resolve("docs/sprint-3/openapi-sprint-3.yaml"), StandardCharsets.UTF_8);
        openApi = new Yaml().load(yamlContent);
        Map<String, Object> components = asMap(openApi.get("components"));
        schemas = asMap(components.get("schemas"));
    }

    // -------------------------------------------------------------------------
    // Điểm 1: Schema xuất đối soát khớp JSON thực tế của XuatNguonDoiSoatDocLapAdapter
    // -------------------------------------------------------------------------

    @Test
    void xuatJsonDoiSoat_kyRong_khopSchemaNguonDoiSoatXuatJson() {
        XuatNguonDoiSoatDocLapAdapter adapter = new XuatNguonDoiSoatDocLapAdapter();
        NguonDoiSoatDocLap kyRong = new NguonDoiSoatDocLap(
                "NGUON_MO_PHONG",
                "Cổng thanh toán [MÔ PHỎNG]",
                "mo_phong",
                CheDoCongThanhToan.MO_PHONG,
                true,
                "[MÔ PHỎNG]",
                Instant.parse("2026-12-12T17:00:00Z"),
                Instant.parse("2026-12-13T17:00:00Z"),
                Instant.parse("2026-12-13T17:05:00Z"),
                TrangThaiNguonDoiSoat.SAN_SANG,
                null,
                List.of(),
                0,
                BigDecimal.ZERO,
                "a".repeat(64)
        );

        String json = adapter.xuatJson(kyRong);
        Map<String, Object> parsed = OBJECT_MAPPER.readValue(json, new TypeReference<>() {});

        assertThat(parsed.get("tongSoTienVnd")).isEqualTo("0");
        assertThat(validateAgainstSchema("NguonDoiSoatXuatJson", parsed)).isEmpty();
    }

    @Test
    void xuatJsonDoiSoat_kyCoKhoanThu_khopSchemaNguonDoiSoatXuatJson() {
        XuatNguonDoiSoatDocLapAdapter adapter = new XuatNguonDoiSoatDocLapAdapter();
        KhoanThuDoiSoatDocLap item = new KhoanThuDoiSoatDocLap(
                "THU-001",
                "NAP-001",
                "PHIEN-001",
                BigDecimal.valueOf(50000),
                "VND",
                TrangThaiKetQuaCong.THANH_CONG,
                Instant.parse("2026-12-13T01:00:00Z"),
                true,
                true,
                "[MÔ PHỎNG]",
                null
        );
        NguonDoiSoatDocLap kyCoKhoanThu = new NguonDoiSoatDocLap(
                "NGUON_MO_PHONG",
                "Cổng thanh toán [MÔ PHỎNG]",
                "mo_phong",
                CheDoCongThanhToan.MO_PHONG,
                true,
                "[MÔ PHỎNG]",
                Instant.parse("2026-12-12T17:00:00Z"),
                Instant.parse("2026-12-13T17:00:00Z"),
                Instant.parse("2026-12-13T17:05:00Z"),
                TrangThaiNguonDoiSoat.SAN_SANG,
                null,
                List.of(item),
                1,
                BigDecimal.valueOf(50000),
                "b".repeat(64)
        );

        String json = adapter.xuatJson(kyCoKhoanThu);
        Map<String, Object> parsed = OBJECT_MAPPER.readValue(json, new TypeReference<>() {});

        assertThat(parsed.get("tongSoTienVnd")).isEqualTo("50000");
        assertThat(validateAgainstSchema("NguonDoiSoatXuatJson", parsed)).isEmpty();
    }

    @Test
    void xuatJsonDoiSoat_kyThieuNguon_khopSchemaNguonDoiSoatXuatJson() {
        XuatNguonDoiSoatDocLapAdapter adapter = new XuatNguonDoiSoatDocLapAdapter();
        NguonDoiSoatDocLap kyThieuNguon = new NguonDoiSoatDocLap(
                "NGUON_MO_PHONG",
                "Cổng thanh toán [MÔ PHỎNG]",
                "mo_phong",
                CheDoCongThanhToan.MO_PHONG,
                true,
                "[MÔ PHỎNG]",
                Instant.parse("2026-12-12T17:00:00Z"),
                Instant.parse("2026-12-13T17:00:00Z"),
                Instant.parse("2026-12-13T17:05:00Z"),
                TrangThaiNguonDoiSoat.THIEU_NGUON,
                "Tệp sổ thu tiền không tồn tại trong kỳ",
                List.of(),
                0,
                BigDecimal.ZERO,
                ""
        );

        String json = adapter.xuatJson(kyThieuNguon);
        Map<String, Object> parsed = OBJECT_MAPPER.readValue(json, new TypeReference<>() {});

        assertThat(parsed.get("trangThaiNguon")).isEqualTo("thieu_nguon");
        assertThat(validateAgainstSchema("NguonDoiSoatXuatJson", parsed)).isEmpty();
    }

    @Test
    void endpointExportDoiSoat_khaiBaoSchemaObjectChuKhongPhaiString() {
        Map<String, Object> paths = asMap(openApi.get("paths"));
        Map<String, Object> exportOp = asMap(asMap(paths.get("/api/admin/reconciliations/{reconciliationId}/export")).get("get"));
        Map<String, Object> resp200 = asMap(asMap(exportOp.get("responses")).get("200"));
        Map<String, Object> content = asMap(resp200.get("content"));
        Map<String, Object> jsonSchema = asMap(asMap(content.get("application/json")).get("schema"));
        Map<String, Object> csvSchema = asMap(asMap(content.get("text/csv")).get("schema"));

        assertThat(jsonSchema.get("$ref")).isEqualTo("#/components/schemas/NguonDoiSoatXuatJson");
        assertThat(csvSchema.get("type")).isEqualTo("string");
    }

    // -------------------------------------------------------------------------
    // Điểm 2: QuyetDinhKhieuNaiRequest & DieuChinhViRequest
    // -------------------------------------------------------------------------

    @Test
    void quyetDinhKhieuNaiRequest_batBuocSoTienBuKhiChapThuan_vaChoPhepTuChoi() {
        Map<String, Object> chapThuanThieuTien = Map.of(
                "quyetDinh", "da_chap_thuan",
                "lyDo", "Xác minh thiệt hại hợp lệ"
        );
        Map<String, Object> chapThuanTienNull = new LinkedHashMap<>();
        chapThuanTienNull.put("quyetDinh", "da_chap_thuan");
        chapThuanTienNull.put("soTienBuVnd", null);
        chapThuanTienNull.put("lyDo", "Xác minh thiệt hại hợp lệ");

        Map<String, Object> chapThuanHopLe = Map.of(
                "quyetDinh", "da_chap_thuan",
                "soTienBuVnd", 49000,
                "lyDo", "Hoàn tiền gói bị lỗi kỹ thuật"
        );
        Map<String, Object> tuChoiHopLe = Map.of(
                "quyetDinh", "da_tu_choi",
                "lyDo", "Giao dịch đã được cấp đủ thời lượng"
        );

        assertThat(validateAgainstSchema("QuyetDinhKhieuNaiRequest", chapThuanThieuTien)).isNotEmpty();
        assertThat(validateAgainstSchema("QuyetDinhKhieuNaiRequest", chapThuanTienNull)).isNotEmpty();
        assertThat(validateAgainstSchema("QuyetDinhKhieuNaiRequest", chapThuanHopLe)).isEmpty();
        assertThat(validateAgainstSchema("QuyetDinhKhieuNaiRequest", tuChoiHopLe)).isEmpty();
    }

    @Test
    void dieuChinhViRequest_batBuocGiaoDichGocKhiBuThietHai_vaChoPhepDieuChinhThuong() {
        Map<String, Object> buThieuGiaoDichGoc = Map.of(
                "chieuBienDong", "cong",
                "soTienVnd", 100000,
                "lyDo", "Bù thiệt hại giao dịch nạp",
                "laBuThietHai", true
        );
        Map<String, Object> buGiaoDichGocNull = new LinkedHashMap<>();
        buGiaoDichGocNull.put("chieuBienDong", "cong");
        buGiaoDichGocNull.put("soTienVnd", 100000);
        buGiaoDichGocNull.put("lyDo", "Bù thiệt hại giao dịch nạp");
        buGiaoDichGocNull.put("laBuThietHai", true);
        buGiaoDichGocNull.put("giaoDichGocId", null);

        Map<String, Object> buTruBiCam = Map.of(
                "chieuBienDong", "tru",
                "soTienVnd", 50000,
                "lyDo", "Không được phép trừ ví nhưng đánh dấu bù thiệt hại",
                "laBuThietHai", true,
                "giaoDichGocId", UUID.randomUUID().toString()
        );
        Map<String, Object> dieuChinhThuong = Map.of(
                "chieuBienDong", "tru",
                "soTienVnd", 50000,
                "lyDo", "Thu hồi khoản cộng nhầm"
        );
        Map<String, Object> dieuChinhThuongCoCoFalse = Map.of(
                "chieuBienDong", "tru",
                "soTienVnd", 50000,
                "lyDo", "Thu hồi khoản cộng nhầm",
                "laBuThietHai", false
        );
        Map<String, Object> buHopLe = Map.of(
                "chieuBienDong", "cong",
                "soTienVnd", 100000,
                "lyDo", "Bù thiệt hại giao dịch nạp",
                "laBuThietHai", true,
                "giaoDichGocId", UUID.randomUUID().toString()
        );

        assertThat(validateAgainstSchema("DieuChinhViRequest", buThieuGiaoDichGoc)).isNotEmpty();
        assertThat(validateAgainstSchema("DieuChinhViRequest", buGiaoDichGocNull)).isNotEmpty();
        assertThat(validateAgainstSchema("DieuChinhViRequest", buTruBiCam)).isNotEmpty();
        assertThat(validateAgainstSchema("DieuChinhViRequest", dieuChinhThuong)).isEmpty();
        assertThat(validateAgainstSchema("DieuChinhViRequest", dieuChinhThuongCoCoFalse)).isEmpty();
        assertThat(validateAgainstSchema("DieuChinhViRequest", buHopLe)).isEmpty();
    }

    // -------------------------------------------------------------------------
    // Điểm 3: GuiKhieuNaiRequest gửi lại bắt buộc canCuBoSung khác khoảng trắng
    // -------------------------------------------------------------------------

    @Test
    void guiKhieuNaiRequest_guiLaiBatBuocCanCuBoSungKhacKhoangTrang() {
        String giaoDichId = UUID.randomUUID().toString();
        String phieuTruocId = UUID.randomUUID().toString();
        List<String> anh = List.of(UUID.randomUUID().toString());

        Map<String, Object> guiLanDau = Map.of(
                "giaoDichGocId", giaoDichId,
                "lyDo", "Bị trừ tiền hai lần khi mua gói",
                "anhBangChungIds", anh
        );
        Map<String, Object> guiLaiThieuCanCu = Map.of(
                "giaoDichGocId", giaoDichId,
                "lyDo", "Gửi lại bổ sung ảnh hóa đơn",
                "anhBangChungIds", anh,
                "phieuTruocId", phieuTruocId
        );
        Map<String, Object> guiLaiCanCuNull = new LinkedHashMap<>();
        guiLaiCanCuNull.put("giaoDichGocId", giaoDichId);
        guiLaiCanCuNull.put("lyDo", "Gửi lại bổ sung ảnh hóa đơn");
        guiLaiCanCuNull.put("anhBangChungIds", anh);
        guiLaiCanCuNull.put("phieuTruocId", phieuTruocId);
        guiLaiCanCuNull.put("canCuBoSung", null);

        Map<String, Object> guiLaiCanCuKhoangTrang = Map.of(
                "giaoDichGocId", giaoDichId,
                "lyDo", "Gửi lại bổ sung ảnh hóa đơn",
                "anhBangChungIds", anh,
                "phieuTruocId", phieuTruocId,
                "canCuBoSung", "   \t\n "
        );
        Map<String, Object> guiLaiHopLe = Map.of(
                "giaoDichGocId", giaoDichId,
                "lyDo", "Gửi lại bổ sung ảnh hóa đơn",
                "anhBangChungIds", anh,
                "phieuTruocId", phieuTruocId,
                "canCuBoSung", "Bổ sung sao kê ngân hàng ngày 13/12"
        );

        assertThat(validateAgainstSchema("GuiKhieuNaiRequest", guiLanDau)).isEmpty();
        assertThat(validateAgainstSchema("GuiKhieuNaiRequest", guiLaiThieuCanCu)).isNotEmpty();
        assertThat(validateAgainstSchema("GuiKhieuNaiRequest", guiLaiCanCuNull)).isNotEmpty();
        assertThat(validateAgainstSchema("GuiKhieuNaiRequest", guiLaiCanCuKhoangTrang)).isNotEmpty();
        assertThat(validateAgainstSchema("GuiKhieuNaiRequest", guiLaiHopLe)).isEmpty();
    }

    // -------------------------------------------------------------------------
    // Điểm 4: Đồng bộ trường bắt buộc giữa OpenAPI và TypeScript
    // -------------------------------------------------------------------------

    @Test
    void dongBoTruongBatBuocGiuaOpenApiVaTypeScript() throws IOException {
        String complaintTs = Files.readString(repoRoot.resolve("frontend/src/types/complaint.ts"), StandardCharsets.UTF_8);
        String adminFinanceTs = Files.readString(repoRoot.resolve("frontend/src/types/adminFinance.ts"), StandardCharsets.UTF_8);
        String walletTs = Files.readString(repoRoot.resolve("frontend/src/types/wallet.ts"), StandardCharsets.UTF_8);

        assertRequiredParity("KhieuNaiItemResponse", complaintTs);
        assertRequiredParity("ChiTietKhieuNaiResponse", complaintTs);
        assertRequiredParity("TruyVetBoiHoanKhacKyDto", adminFinanceTs);
        assertRequiredParity("GiamSatHeThongResponse", adminFinanceTs);
        assertRequiredParity("YeuCauNapViResponse", walletTs);
        assertRequiredParity("DieuChinhViResponse", adminFinanceTs);
        assertRequiredParity("ChiTietPhienDoiSoatResponse", adminFinanceTs);
        assertRequiredParity("NguonDoiSoatXuatJson", adminFinanceTs);
    }

    // -------------------------------------------------------------------------
    // Điểm 5: Upload ảnh khiếu nại có Idempotency-Key + replay/409
    // -------------------------------------------------------------------------

    @Test
    void uploadAnhKhieuNai_batBuocIdempotencyKeyVaHoTroReplay409() throws Exception {
        Map<String, Object> paths = asMap(openApi.get("paths"));
        Map<String, Object> uploadOp = asMap(asMap(paths.get("/api/complaint-images")).get("post"));
        List<Map<String, Object>> parameters = asListOfMaps(uploadOp.get("parameters"));
        Map<String, Object> responses = asMap(uploadOp.get("responses"));

        assertThat(parameters)
                .anyMatch(p -> "#/components/parameters/IdempotencyKeyHeader".equals(p.get("$ref")));
        assertThat(responses).containsKeys("200", "201", "409");

        // Kiểm chứng hợp đồng replay theo khóa & SHA-256 nội dung tệp
        Map<String, IdempotentImageRecord> store = new HashMap<>();
        byte[] fileA = "fake-png-content-a".getBytes(StandardCharsets.UTF_8);
        byte[] fileB = "fake-png-content-b".getBytes(StandardCharsets.UTF_8);

        IdempotentUploadResult first = simulateUpload(store, "idem-key-1", fileA);
        IdempotentUploadResult retrySameFile = simulateUpload(store, "idem-key-1", fileA);
        IdempotentUploadResult retryDifferentFile = simulateUpload(store, "idem-key-1", fileB);

        assertThat(first.status()).isEqualTo(201);
        assertThat(retrySameFile.status()).isEqualTo(200);
        assertThat(retrySameFile.imageId()).isEqualTo(first.imageId());
        assertThat(retryDifferentFile.status()).isEqualTo(409);
        assertThat(retryDifferentFile.errorCode()).isEqualTo("XUNG_DOT_MA_Y_DINH");
    }

    private record IdempotentImageRecord(UUID imageId, String sha256) {}

    private record IdempotentUploadResult(int status, UUID imageId, String errorCode) {}

    private static IdempotentUploadResult simulateUpload(
            Map<String, IdempotentImageRecord> store,
            String idempotencyKey,
            byte[] fileBytes
    ) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(fileBytes));
        IdempotentImageRecord existing = store.get(idempotencyKey);
        if (existing != null) {
            if (existing.sha256().equals(hash)) {
                return new IdempotentUploadResult(200, existing.imageId(), null);
            }
            return new IdempotentUploadResult(409, null, "XUNG_DOT_MA_Y_DINH");
        }
        UUID createdId = UUID.randomUUID();
        store.put(idempotencyKey, new IdempotentImageRecord(createdId, hash));
        return new IdempotentUploadResult(201, createdId, null);
    }

    // -------------------------------------------------------------------------
    // Helpers kiểm tra OpenAPI schema & TypeScript interface
    // -------------------------------------------------------------------------

    private void assertRequiredParity(String schemaName, String tsSource) {
        Map<String, Object> schema = resolveSchema(schemaName);
        Set<String> openApiRequired = new LinkedHashSet<>(asStringList(schema.get("required")));
        Set<String> tsRequired = extractRequiredFieldsFromTsInterface(tsSource, schemaName);
        assertThat(tsRequired)
                .as("Các trường bắt buộc của %s giữa TypeScript và OpenAPI phải khớp nhau", schemaName)
                .isEqualTo(openApiRequired);
    }

    private static Set<String> extractRequiredFieldsFromTsInterface(String tsSource, String interfaceName) {
        Pattern header = Pattern.compile("export interface " + Pattern.quote(interfaceName) + "\\s*\\{");
        Matcher matcher = header.matcher(tsSource);
        assertThat(matcher.find()).as("Phải tìm thấy interface %s trong TypeScript", interfaceName).isTrue();
        int start = matcher.end();
        int braceDepth = 1;
        int end = start;
        while (end < tsSource.length() && braceDepth > 0) {
            char c = tsSource.charAt(end);
            if (c == '{') braceDepth++;
            else if (c == '}') braceDepth--;
            end++;
        }
        String body = tsSource.substring(start, end - 1);
        Set<String> required = new LinkedHashSet<>();
        for (String line : body.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("//")) continue;
            Matcher fieldMatcher = Pattern.compile("^([a-zA-Z0-9_]+)(\\?)?:").matcher(trimmed);
            if (fieldMatcher.find() && fieldMatcher.group(2) == null) {
                required.add(fieldMatcher.group(1));
            }
        }
        return required;
    }

    private List<String> validateAgainstSchema(String schemaName, Object value) {
        return validateSchemaNode(resolveSchema(schemaName), value, "$");
    }

    private List<String> validateSchemaNode(Map<String, Object> schema, Object value, String path) {
        if (schema.containsKey("$ref")) {
            String ref = (String) schema.get("$ref");
            String refName = ref.substring(ref.lastIndexOf('/') + 1);
            return validateSchemaNode(resolveSchema(refName), value, path);
        }
        if (schema.containsKey("oneOf")) {
            List<Map<String, Object>> variants = asListOfMaps(schema.get("oneOf"));
            int matches = 0;
            for (Map<String, Object> variant : variants) {
                if (validateSchemaNode(variant, value, path).isEmpty()) {
                    matches++;
                }
            }
            if (matches == 1) {
                return List.of();
            }
            return List.of(path + ": khớp " + matches + " nhánh oneOf (cần đúng 1)");
        }

        List<String> errors = new ArrayList<>();
        Object typeDecl = schema.get("type");
        if (value == null) {
            if (!allowsNull(typeDecl)) {
                errors.add(path + ": không được phép null");
            }
            return errors;
        }
        if (!matchesType(typeDecl, value)) {
            errors.add(path + ": sai kiểu, cần " + typeDecl + " nhưng nhận " + value.getClass().getSimpleName());
            return errors;
        }
        if (schema.containsKey("const") && !schema.get("const").equals(value)) {
            errors.add(path + ": cần hằng số " + schema.get("const") + " nhưng nhận " + value);
        }
        if (schema.containsKey("enum")) {
            List<?> allowed = (List<?>) schema.get("enum");
            if (!allowed.contains(value)) {
                errors.add(path + ": giá trị " + value + " không nằm trong " + allowed);
            }
        }
        if (value instanceof String str) {
            if (schema.containsKey("minLength") && str.length() < ((Number) schema.get("minLength")).intValue()) {
                errors.add(path + ": độ dài < minLength");
            }
            if (schema.containsKey("pattern")) {
                String pattern = (String) schema.get("pattern");
                if (!Pattern.compile(pattern).matcher(str).find()) {
                    errors.add(path + ": không khớp pattern " + pattern);
                }
            }
            if ("uuid".equals(schema.get("format")) && !UUID_PATTERN.matcher(str).matches()) {
                errors.add(path + ": không phải UUID hợp lệ");
            }
        }
        if (value instanceof Number num && schema.containsKey("minimum")) {
            if (num.longValue() < ((Number) schema.get("minimum")).longValue()) {
                errors.add(path + ": nhỏ hơn minimum");
            }
        }
        if (value instanceof Map<?, ?> map) {
            for (String req : asStringList(schema.get("required"))) {
                if (!map.containsKey(req)) {
                    errors.add(path + "." + req + ": thiếu trường bắt buộc");
                }
            }
            Map<String, Object> props = asMap(schema.get("properties"));
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (props.containsKey(key)) {
                    errors.addAll(validateSchemaNode(asMap(props.get(key)), entry.getValue(), path + "." + key));
                }
            }
        }
        if (value instanceof Collection<?> list && schema.containsKey("items")) {
            Map<String, Object> itemSchema = asMap(schema.get("items"));
            int idx = 0;
            for (Object item : list) {
                errors.addAll(validateSchemaNode(itemSchema, item, path + "[" + idx + "]"));
                idx++;
            }
        }
        return errors;
    }

    private static boolean allowsNull(Object typeDecl) {
        if ("null".equals(typeDecl)) return true;
        return typeDecl instanceof List<?> list && list.contains("null");
    }

    private static boolean matchesType(Object typeDecl, Object value) {
        if (typeDecl == null) return true;
        List<String> types = typeDecl instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of(String.valueOf(typeDecl));
        for (String t : types) {
            boolean ok = switch (t) {
                case "object" -> value instanceof Map;
                case "array" -> value instanceof Collection;
                case "string" -> value instanceof String;
                case "boolean" -> value instanceof Boolean;
                case "integer" -> value instanceof Integer || value instanceof Long;
                case "number" -> value instanceof Number;
                default -> false;
            };
            if (ok) return true;
        }
        return false;
    }

    private Map<String, Object> resolveSchema(String name) {
        Object raw = schemas.get(name);
        assertThat(raw).as("Schema %s phải tồn tại trong openapi-sprint-3.yaml", name).isNotNull();
        return asMap(raw);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object obj) {
        return obj == null ? Map.of() : (Map<String, Object>) obj;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asListOfMaps(Object obj) {
        return obj == null ? List.of() : (List<Map<String, Object>>) obj;
    }

    private static List<String> asStringList(Object obj) {
        if (obj == null) return List.of();
        return ((List<?>) obj).stream().map(String::valueOf).toList();
    }
}
