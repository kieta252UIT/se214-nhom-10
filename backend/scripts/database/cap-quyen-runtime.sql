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
END
$verify$;

REVOKE ALL ON SCHEMA se214 FROM PUBLIC;
REVOKE ALL ON SCHEMA se214 FROM se214_runtime;
GRANT USAGE ON SCHEMA se214 TO se214_runtime;

-- Khoi tao lai quyen cua runtime theo danh sach cho phep; ca bang lich su Flyway
-- va bang moi chua duoc ra soat deu khong tu dong co quyen runtime.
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

-- Goi day tin (chua len V4) chi doc/cap nhat ban ghi hien co.
GRANT SELECT, UPDATE ON se214.goi_day_tin TO se214_runtime;

-- Cac bang V3 (bao cao vi pham, thong bao, yeu cau khoa tai khoan) cho phep doc/chen/cap nhat, khong xoa.
GRANT SELECT, INSERT, UPDATE ON
    se214.bao_cao_vi_pham,
    se214.thong_bao,
    se214.yeu_cau_khoa_tai_khoan
TO se214_runtime;

-- Cac bang lich su/nhat ky chi ghi them (append-only), khong cap UPDATE/DELETE.
GRANT SELECT, INSERT ON
    se214.su_kien_goi,
    se214.su_kien_vi_pham,
    se214.yeu_cau_ghi,
    se214.nhat_ky_kiem_toan
TO se214_runtime;

-- UUID do backend cap: khong can cap USAGE sequence. Khong cap quyen lich su
-- Flyway, TRUNCATE, CREATE, DELETE tin/tai khoan, hoac UPDATE/DELETE audit.
COMMIT;
