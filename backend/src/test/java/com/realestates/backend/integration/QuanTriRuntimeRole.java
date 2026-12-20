package com.realestates.backend.integration;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.Statement;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Chạy kho Quản trị dưới đúng quyền của se214_runtime (backend/scripts/database/cap-quyen-runtime.sql):
 * giao_dich_vi, boi_hoan_dieu_chinh_vi, yeu_cau_ghi, nhat_ky_kiem_toan, su_kien_vi_pham chỉ có SELECT, INSERT nên mọi FOR UPDATE trên đó trả 42501.
 */
final class QuanTriRuntimeRole {

    private QuanTriRuntimeRole() {
    }

    /** Áp quyền giống cap-quyen-runtime.sql trên schema test hiện tại (idempotent). */
    static void apQuyen(JdbcTemplate quanTri) {
        quanTri.execute("""
                DO $runtime_grant$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'se214_runtime') THEN
                        CREATE ROLE se214_runtime NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS;
                    END IF;
                END
                $runtime_grant$
                """);
        quanTri.execute("REVOKE ALL ON SCHEMA se214 FROM PUBLIC, se214_runtime");
        quanTri.execute("GRANT USAGE ON SCHEMA se214 TO se214_runtime");
        quanTri.execute("REVOKE ALL ON ALL TABLES IN SCHEMA se214 FROM PUBLIC, se214_runtime");
        quanTri.execute("REVOKE ALL ON ALL SEQUENCES IN SCHEMA se214 FROM PUBLIC, se214_runtime");
        quanTri.execute("""
                GRANT SELECT, INSERT, UPDATE ON
                    se214.tai_khoan, se214.phien_xac_thuc, se214.tin_bat_dong_san, se214.phien_ban_tin,
                    se214.han_muc_thang, se214.bao_cao_vi_pham, se214.thong_bao, se214.yeu_cau_khoa_tai_khoan,
                    se214.goi_day_tin, se214.vi_dien_tu, se214.khieu_nai_giao_dich, se214.yeu_cau_nap_vi,
                    se214.phien_doi_soat
                TO se214_runtime
                """);
        quanTri.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON se214.anh_tin, se214.anh_bang_chung, se214.anh_khieu_nai TO se214_runtime");
        quanTri.execute("GRANT SELECT, INSERT, DELETE ON se214.yeu_thich_tin TO se214_runtime");
        quanTri.execute("""
                GRANT SELECT, DELETE, UPDATE (trang_thai_xu_ly, lease_id, lease_den_luc, provider_user_id, ket_qua_json)
                    ON se214.yeu_cau_tao_tai_khoan_mo TO se214_runtime
                """);
        quanTri.execute("""
                GRANT SELECT, INSERT ON
                    se214.su_kien_goi, se214.su_kien_vi_pham, se214.giao_dich_vi, se214.lan_mua_goi,
                    se214.yeu_cau_ghi, se214.nhat_ky_kiem_toan, se214.boi_hoan_dieu_chinh_vi, se214.sai_lech_doi_soat
                TO se214_runtime
                """);
    }

    /** DataSource mà mọi kết nối chạy SET ROLE se214_runtime, RESET ROLE khi trả về pool. */
    static DataSource dataSource(DataSource delegate) {
        return (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class},
                (proxy, method, args) -> {
                    if (!"getConnection".equals(method.getName())) {
                        return method.invoke(delegate, args);
                    }
                    Connection raw = (Connection) method.invoke(delegate, args);
                    try (Statement st = raw.createStatement()) {
                        st.execute("SET ROLE se214_runtime");
                    }
                    return (Connection) Proxy.newProxyInstance(
                            Connection.class.getClassLoader(),
                            new Class<?>[]{Connection.class},
                            (p, m, a) -> {
                                if ("close".equals(m.getName()) && !raw.isClosed()) {
                                    if (!raw.getAutoCommit()) {
                                        raw.rollback();
                                    }
                                    try (Statement st = raw.createStatement()) {
                                        st.execute("RESET ROLE");
                                    }
                                }
                                return m.invoke(raw, a);
                            }
                    );
                }
        );
    }
}
