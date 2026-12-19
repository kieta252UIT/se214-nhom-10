# NFR-01 BR-01 and BR-06 probe

- Run-ID: nfr01-s315-20261219-under-load
- BaseUrl: https://localhost
- GitCommit: 9830bfe58812c0bb13de6e3a51c4169c0cbb61ca
- StartedAtUtc: 2026-12-19T08:34:35.8989099+00:00
- FinishedAtUtc: 2026-12-19T08:34:42.4833021+00:00
- allPassed: True

| Probe | HTTP before | HTTP after | Elapsed (ms) | Passed | Detail |
|---|---:|---:|---:|---|---|
| BR01-REMOVE-LISTING | 200 | 200 | 1781 | True | The listing disappeared from both result groups immediately. |
| BR01-PENDING-MODERATION | 200 | 200 | 1577 | True | The listing disappeared from both result groups immediately. |
| BR01-LOCK-OWNER | 200 | 200 | 1537 | True | The listing disappeared from both result groups immediately. |
| BR06-ACTIVE-BOOST-ONLY-SPONSORED | 200 | - | 656 | True | Active boost appears only in sponsored results. |
| BR06-EXPIRED-BOOST-RETURNS-ORGANIC | 200 | - | 599 | True | Expired boost appears only in organic results. |
