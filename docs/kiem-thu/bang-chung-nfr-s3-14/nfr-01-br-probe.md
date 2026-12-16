# NFR-01 BR-01 and BR-06 probe

- Run-ID: nfr01-s314-20261216-under-load
- BaseUrl: https://localhost
- GitCommit: 3574ab22564209aa351f2f87eb56a0e962ca8f0b
- StartedAtUtc: 2026-12-16T08:44:28.5637369+00:00
- FinishedAtUtc: 2026-12-16T08:44:37.1058882+00:00
- allPassed: True

| Probe | HTTP before | HTTP after | Elapsed (ms) | Passed | Detail |
|---|---:|---:|---:|---|---|
| BR01-REMOVE-LISTING | 200 | 200 | 2334 | True | The listing disappeared from both result groups immediately. |
| BR01-PENDING-MODERATION | 200 | 200 | 1949 | True | The listing disappeared from both result groups immediately. |
| BR01-LOCK-OWNER | 200 | 200 | 2000 | True | The listing disappeared from both result groups immediately. |
| BR06-ACTIVE-BOOST-ONLY-SPONSORED | 200 | - | 815 | True | Active boost appears only in sponsored results. |
| BR06-EXPIRED-BOOST-RETURNS-ORGANIC | 200 | - | 809 | True | Expired boost appears only in organic results. |
