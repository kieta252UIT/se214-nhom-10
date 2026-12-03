-- Bổ sung cột checkpoint last_processed_at qua migration mới để giữ nguyên checksum V2.
ALTER TABLE se214.job_lease
    ADD COLUMN IF NOT EXISTS last_processed_at timestamptz;
