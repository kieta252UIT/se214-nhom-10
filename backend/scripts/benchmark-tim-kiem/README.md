# Benchmark tìm kiếm Sprint 2

Dùng để ghi số đo nền NFR-01 của Sprint 2. **Không phải bộ nghiệm thu**: bộ nghiệm thu duy nhất là `scripts/nfr/` ở gốc repo (S3-13).

Hai bộ dùng dữ liệu khác nhau. Kịch bản ở đây chỉ chạy với `seed-tim-kiem.sql`; gặp database khác, nó dừng trước khi đo.

```
psql -v ON_ERROR_STOP=1 -f seed-tim-kiem.sql <database đo riêng, đang trống>
k6 run -e BASE_URL=https://localhost:8443 --insecure-skip-tls-verify k6-tim-kiem.js
node --test kiem-tra-tin.test.mjs
```
