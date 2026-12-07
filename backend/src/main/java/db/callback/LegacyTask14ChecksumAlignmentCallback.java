package db.callback;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;

/**
 * Tự động căn chỉnh checksum trong flyway_schema_history khi nâng cấp từ các commit cũ của task 14
 * (6df2646 và 7e4468e) lên bộ migration chuẩn đã thống nhất với task 5, mà không bỏ qua kiểm tra
 * cho các migration bị chỉnh sửa trái phép khác.
 */
public class LegacyTask14ChecksumAlignmentCallback implements Callback {

    private static final String V2_LEGACY_TASK14 = """
            -- V2__thiet_ke_goi_y_va_job_lease.sql
            -- Migration bổ sung các bảng cho Module Gợi ý (M02 / Task S2-04, S2-10):
            -- Bảng điểm gợi ý nền (diem_goi_y), bảng lịch sử tương tác xem tin (lich_su_xem)
            -- và bảng distributed job lease (job_lease) theo kiến trúc SDD-23.
            -- Toàn bộ bảng nằm trong schema se214.

            -- 1. BẢNG ĐIỂM GỢI Ý NỀN CHO CẶP (TÀI KHOẢN, TIN ĐĂNG)
            CREATE TABLE IF NOT EXISTS se214.diem_goi_y (
                tai_khoan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                tin_id uuid NOT NULL REFERENCES se214.tin_bat_dong_san(id) ON DELETE CASCADE,
                diem numeric NOT NULL CHECK (
                    diem >= 0 AND diem <= 100\s
                    AND diem::text NOT IN ('NaN', 'Infinity', '-Infinity')
                ),
                cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
                PRIMARY KEY (tai_khoan_id, tin_id)
            );

            CREATE INDEX IF NOT EXISTS ix_diem_goi_y_diem\s
                ON se214.diem_goi_y(tai_khoan_id, diem DESC);

            -- 2. BẢNG LỊCH SỬ TƯƠNG TÁC XEM TIN
            -- Theo TS2-09: Cùng tài khoản xem cùng tin nhiều lần trong một ngày theo giờ Việt Nam chỉ ghi 1 dòng
            CREATE TABLE IF NOT EXISTS se214.lich_su_xem (
                id uuid PRIMARY KEY,
                tai_khoan_id uuid NOT NULL REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                tin_id uuid NOT NULL REFERENCES se214.tin_bat_dong_san(id) ON DELETE CASCADE,
                thoi_diem_xem timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
                ngay_xem date NOT NULL DEFAULT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date,
                CONSTRAINT uq_lich_su_xem_ngay UNIQUE (tai_khoan_id, tin_id, ngay_xem)
            );

            CREATE INDEX IF NOT EXISTS ix_lich_su_xem_tai_khoan\s
                ON se214.lich_su_xem(tai_khoan_id, thoi_diem_xem DESC);

            CREATE INDEX IF NOT EXISTS ix_lich_su_xem_thoi_diem\s
                ON se214.lich_su_xem(thoi_diem_xem);

            -- 3. BẢNG DISTRIBUTED JOB LEASE (SDD-23: CAS update chống đụng độ nhiều tiến trình)
            CREATE TABLE IF NOT EXISTS se214.job_lease (
                job_name text PRIMARY KEY,
                instance_id text NOT NULL,
                lease_until timestamptz NOT NULL,
                last_heartbeat timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
            );
            """;

    private static final String V5_LEGACY_7E4468E = """
            -- Mỗi lần giành lease phát hành một fencing token mới để chặn worker cũ ghi trễ.
            ALTER TABLE se214.job_lease
                ADD COLUMN IF NOT EXISTS lease_token text NOT NULL DEFAULT gen_random_uuid()::text;

            ALTER TABLE se214.job_lease
                ADD COLUMN IF NOT EXISTS last_failed_at timestamptz;
            """;

    private static final String V7_LEGACY_7E4468E = """
            -- Bảng đánh dấu tài khoản cần tính lại điểm gợi ý trong cùng transaction ghi tương tác (xem tin / yêu thích),
            -- tránh bỏ sót tương tác commit muộn sau khi job đã tiến checkpoint.
            CREATE TABLE IF NOT EXISTS se214.goi_y_tai_khoan_can_tinh (
                tai_khoan_id uuid PRIMARY KEY REFERENCES se214.tai_khoan(id) ON DELETE CASCADE,
                phien_ban bigint NOT NULL DEFAULT 1 CHECK (phien_ban >= 1),
                cap_nhat_luc timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
            );
            """;

    private static final String V8_LEGACY_7E4468E = """
            -- Đánh dấu phiên bản công thức cho điểm gợi ý nền (1 = công thức cũ gắn sẵn khoảng cách TP.HCM, 2 = điểm nền độc lập GPS).
            -- Khi nâng cấp, các tài khoản đang có điểm công thức cũ được đưa vào hàng đợi tính lại.
            ALTER TABLE se214.diem_goi_y
                ADD COLUMN IF NOT EXISTS phien_ban_cong_thuc integer NOT NULL DEFAULT 1;

            INSERT INTO se214.goi_y_tai_khoan_can_tinh (tai_khoan_id, phien_ban, cap_nhat_luc)
            SELECT DISTINCT tai_khoan_id, 1, CURRENT_TIMESTAMP
            FROM se214.diem_goi_y
            WHERE phien_ban_cong_thuc < 2
            ON CONFLICT (tai_khoan_id) DO UPDATE
                SET phien_ban = se214.goi_y_tai_khoan_can_tinh.phien_ban + 1,
                    cap_nhat_luc = EXCLUDED.cap_nhat_luc;
            """;

    private static final Map<String, List<Integer>> LEGACY_CHECKSUMS = Map.of(
            "2", List.of(flywayChecksum(V2_LEGACY_TASK14)),
            "5", List.of(flywayChecksum(V5_LEGACY_7E4468E)),
            "7", List.of(flywayChecksum(V7_LEGACY_7E4468E)),
            "8", List.of(flywayChecksum(V8_LEGACY_7E4468E))
    );

    private static final Map<String, String> CURRENT_RESOURCES = Map.of(
            "2", "/db/migration/V2__thiet_ke_goi_y_va_job_lease.sql",
            "5", "/db/migration/V5__them_fencing_token_cho_job_lease.sql",
            "7", "/db/migration/V7__them_trang_thai_can_tinh_goi_y.sql",
            "8", "/db/migration/V8__them_phien_ban_cong_thuc_diem_goi_y.sql"
    );

    private static final Map<String, Integer> VERIFIED_TARGET_CHECKSUMS = Map.of(
            "2", -1016476533,
            "5", -1085717160,
            "7", 165226846,
            "8", 937026954
    );

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.BEFORE_VALIDATE;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return true;
    }

    @Override
    public void handle(Event event, Context context) {
        Connection connection = context.getConnection();
        if (connection == null) {
            return;
        }
        try {
            if (!schemaHistoryExists(connection)) {
                return;
            }
            // Kiểm tra toàn bộ checksum đích trước khi thực hiện bất kỳ câu UPDATE nào trên flyway_schema_history
            for (var entry : LEGACY_CHECKSUMS.entrySet()) {
                String version = entry.getKey();
                Integer verifiedChecksum = VERIFIED_TARGET_CHECKSUMS.get(version);
                Integer resolvedChecksum = currentChecksumFor(context, version);
                if (verifiedChecksum == null || !verifiedChecksum.equals(resolvedChecksum)) {
                    return;
                }
            }
            for (var entry : LEGACY_CHECKSUMS.entrySet()) {
                String version = entry.getKey();
                Integer verifiedChecksum = VERIFIED_TARGET_CHECKSUMS.get(version);
                for (Integer legacyChecksum : entry.getValue()) {
                    try (PreparedStatement update = connection.prepareStatement(
                            "UPDATE se214.flyway_schema_history SET checksum = ? "
                                    + "WHERE version = ? AND checksum = ? AND success = true")) {
                        update.setInt(1, verifiedChecksum);
                        update.setString(2, version);
                        update.setInt(3, legacyChecksum);
                        update.executeUpdate();
                    }
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Không thể căn chỉnh checksum migration cũ của task 14", ex);
        }
    }

    @Override
    public String getCallbackName() {
        return "LegacyTask14ChecksumAlignmentCallback";
    }

    private static boolean schemaHistoryExists(Connection connection) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT to_regclass('se214.flyway_schema_history') IS NOT NULL");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() && rs.getBoolean(1);
        }
    }

    private Integer currentChecksumFor(Context context, String version) {
        String resource = CURRENT_RESOURCES.get(version);
        if (resource == null) {
            return null;
        }
        String fileName = resource.substring(resource.lastIndexOf('/') + 1);
        if (context != null && context.getConfiguration() != null && context.getConfiguration().getLocations() != null) {
            for (Location loc : context.getConfiguration().getLocations()) {
                if (loc != null && loc.isFileSystem()) {
                    Path candidate = Path.of(loc.getPath(), fileName);
                    if (Files.isRegularFile(candidate)) {
                        try (InputStream stream = Files.newInputStream(candidate)) {
                            return flywayChecksum(stream);
                        } catch (IOException ex) {
                            throw new IllegalStateException("Không thể đọc migration đích " + candidate, ex);
                        }
                    }
                }
            }
        }
        try (InputStream stream = getClass().getResourceAsStream(resource)) {
            if (stream == null) {
                return null;
            }
            return flywayChecksum(stream);
        } catch (IOException ex) {
            throw new IllegalStateException("Không thể đọc migration chuẩn " + resource, ex);
        }
    }

    public static int flywayChecksum(String sql) {
        try (InputStream stream = new java.io.ByteArrayInputStream(sql.getBytes(StandardCharsets.UTF_8))) {
            return flywayChecksum(stream);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    public static int flywayChecksum(InputStream stream) throws IOException {
        CRC32 crc32 = new CRC32();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            boolean first = true;
            while ((line = reader.readLine()) != null) {
                if (first) {
                    first = false;
                    if (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
                        line = line.substring(1);
                    }
                }
                crc32.update(line.getBytes(StandardCharsets.UTF_8));
            }
        }
        return (int) crc32.getValue();
    }
}
