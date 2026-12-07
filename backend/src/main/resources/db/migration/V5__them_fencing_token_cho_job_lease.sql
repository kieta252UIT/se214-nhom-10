-- Mỗi lần giành lease phát hành một fencing token mới để chặn worker cũ ghi trễ.
ALTER TABLE se214.job_lease
    ADD COLUMN lease_token text NOT NULL DEFAULT gen_random_uuid()::text;

ALTER TABLE se214.job_lease
    ADD COLUMN last_failed_at timestamptz;
