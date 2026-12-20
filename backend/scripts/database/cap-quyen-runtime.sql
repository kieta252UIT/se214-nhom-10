\set ON_ERROR_STOP on

-- Chay SAU Flyway migrate, ket noi truc tiep bang se214_migrator (chu schema).
-- Khong gia dinh tai khoan tao role tren Supabase co SET/INHERIT role migrator.
BEGIN;

DO $verify$
DECLARE
    runtime_role pg_roles%ROWTYPE;
    schema_owner oid;
BEGIN
    SELECT * INTO STRICT runtime_role FROM pg_roles WHERE rolname = 'se214_runtime';
    SELECT nspowner INTO STRICT schema_owner FROM pg_namespace WHERE nspname = 'se214';
    IF schema_owner = runtime_role.oid THEN
        RAISE EXCEPTION 'se214_runtime khong duoc so huu schema se214.';
    END IF;
    IF runtime_role.rolsuper OR runtime_role.rolcreatedb OR runtime_role.rolcreaterole
       OR runtime_role.rolreplication OR runtime_role.rolbypassrls
       OR EXISTS (SELECT 1 FROM pg_auth_members WHERE member = runtime_role.oid) THEN
        RAISE EXCEPTION 'se214_runtime co quyen quan tri/membership ngoai du kien.';
    END IF;
    IF EXISTS (
        SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'se214' AND c.relowner = runtime_role.oid
    ) THEN
        RAISE EXCEPTION 'se214_runtime dang so huu doi tuong trong se214; REVOKE khong loai bo quyen chu so huu.';
    END IF;
END;
$verify$;

REVOKE ALL ON SCHEMA se214 FROM PUBLIC;
REVOKE ALL ON SCHEMA se214 FROM se214_runtime;
GRANT USAGE ON SCHEMA se214 TO se214_runtime;

-- Khoi tao lai quyen runtime theo danh sach cho phep.
REVOKE ALL ON ALL TABLES IN SCHEMA se214 FROM PUBLIC, se214_runtime;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA se214 FROM PUBLIC, se214_runtime;

GRANT SELECT, INSERT, UPDATE ON
    se214.tai_khoan,
    se214.phien_xac_thuc,
    se214.tin_bat_dong_san,
    se214.phien_ban_tin,
    se214.han_muc_thang
TO se214_runtime;

GRANT SELECT, INSERT, UPDATE, DELETE ON
    se214.anh_tin,
    se214.anh_bang_chung
TO se214_runtime;

GRANT SELECT, INSERT, DELETE ON se214.yeu_thich_tin TO se214_runtime;

-- Bao cao, thong bao, yeu cau khoa, goi day tin va vi.
GRANT SELECT, INSERT, UPDATE ON
    se214.bao_cao_vi_pham,
    se214.thong_bao,
    se214.yeu_cau_khoa_tai_khoan,
    se214.goi_day_tin,
    se214.vi_dien_tu
TO se214_runtime;

-- Cac bang lich su va nhat ky chi ghi them.
GRANT SELECT, INSERT ON
    se214.su_kien_goi,
    se214.su_kien_vi_pham,
    se214.giao_dich_vi,
    se214.lan_mua_goi,
    se214.yeu_cau_ghi,
    se214.nhat_ky_kiem_toan
TO se214_runtime;

-- V20: Chi xu ly yeu cau tao tai khoan con mo. Khong mo UPDATE/DELETE tren bang lich su.
GRANT SELECT, DELETE, UPDATE (trang_thai_xu_ly, lease_id, lease_den_luc, provider_user_id, ket_qua_json)
    ON se214.yeu_cau_tao_tai_khoan_mo TO se214_runtime;

-- Module goi y va job lease (Task S2-04, S2-10).
GRANT SELECT, INSERT, UPDATE, DELETE ON se214.diem_goi_y TO se214_runtime;
GRANT SELECT, INSERT ON se214.lich_su_xem TO se214_runtime;
GRANT SELECT, INSERT, UPDATE, DELETE ON se214.goi_y_tai_khoan_can_tinh TO se214_runtime;
GRANT SELECT, INSERT, UPDATE ON se214.job_lease TO se214_runtime;

-- Tai chinh Sprint 3 (S3-03, V14-V15). Lien ket bu va sai lech doi soat chi ghi them.
GRANT SELECT, INSERT, UPDATE ON
    se214.yeu_cau_nap_vi,
    se214.khieu_nai_giao_dich,
    se214.phien_doi_soat
TO se214_runtime;
GRANT SELECT, INSERT, UPDATE, DELETE ON se214.anh_khieu_nai TO se214_runtime;
GRANT SELECT, INSERT ON
    se214.boi_hoan_dieu_chinh_vi,
    se214.sai_lech_doi_soat
TO se214_runtime;

-- Giu quyen cac bang Sprint 2 khac neu schema da co (vi du sau khi merge cac nhanh Sprint 2).
DO $sprint2$
BEGIN
    IF to_regclass('se214.anh_bang_chung') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON se214.anh_bang_chung TO se214_runtime';
    END IF;
    IF to_regclass('se214.bao_cao_vi_pham') IS NOT NULL AND to_regclass('se214.anh_bang_chung') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE ON se214.bao_cao_vi_pham, se214.goi_day_tin TO se214_runtime';
    END IF;
    IF to_regclass('se214.thong_bao') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE ON se214.thong_bao TO se214_runtime';
    END IF;
    IF to_regclass('se214.yeu_cau_khoa_tai_khoan') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE ON se214.yeu_cau_khoa_tai_khoan TO se214_runtime';
    END IF;
    IF to_regclass('se214.vi_dien_tu') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE ON se214.vi_dien_tu TO se214_runtime';
    END IF;
    IF to_regclass('se214.su_kien_vi_pham') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT, INSERT ON se214.su_kien_vi_pham TO se214_runtime';
    END IF;
    IF to_regclass('se214.giao_dich_vi') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT, INSERT ON se214.giao_dich_vi TO se214_runtime';
    END IF;
    IF to_regclass('se214.lan_mua_goi') IS NOT NULL THEN
        EXECUTE 'GRANT SELECT, INSERT ON se214.lan_mua_goi TO se214_runtime';
    END IF;
END
$sprint2$;

-- yeu_cau_nap_vi da duoc cap o khoi tai chinh Sprint 3 phia tren; V18 chi them su_kien_thanh_toan.
DO $nap_vi$
BEGIN
    IF to_regclass('se214.su_kien_thanh_toan') IS NOT NULL THEN
        GRANT SELECT, INSERT ON se214.su_kien_thanh_toan TO se214_runtime;
    END IF;
END
$nap_vi$;

-- UUID do backend cap: khong can cap USAGE sequence. Khong cap quyen lich su
-- Flyway, TRUNCATE, CREATE, DELETE tin/tai khoan, hoac UPDATE/DELETE audit.
COMMIT;

-- V19: so link thanh toan payOS cua adapter cong (them va cap nhat ket qua, khong xoa).
DO $payos$
BEGIN
    IF to_regclass('se214.phien_payos') IS NOT NULL THEN
        GRANT SELECT, INSERT, UPDATE ON se214.phien_payos TO se214_runtime;
    END IF;
END
$payos$;
