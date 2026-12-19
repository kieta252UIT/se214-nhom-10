# NFR-03 dynamic probe

- Run-ID: nfr03-s315-20261219-dynamic-v2
- BaseUrl: https://localhost
- GitCommit: 9830bfe58812c0bb13de6e3a51c4169c0cbb61ca
- StartedAtUtc: 2026-12-19T09:02:10.0233624+00:00
- FinishedAtUtc: 2026-12-19T09:03:12.8957932+00:00
- allPassed: True

| Probe | HTTP statuses in request order | Elapsed (ms) | Passed | Detail |
|---|---|---:|---|---|
| NFR03-FALLBACK-MISSING-SCORES | 200, 200 | 928 | True | The scoreless fixture received distance-ordered organic results. |
| NFR03-INTERACTION-UPDATE-5M | 200, 200, 200, 200, 200 | 58495 | True | Fresh relevant scores and a changed ranking with more matching recommendations arrived within the update deadline. |
| NFR03-REMOVE-LISTING-IMMEDIATE | 200, 200, 200 | 877 | True | The listing disappeared immediately while its score row remained. |
| NFR03-LOCK-OWNER-IMMEDIATE | 200, 200, 200 | 1062 | True | The listing disappeared immediately while its score row remained. |
| NFR03-FALLBACK-JOB-FAILURE | 200, 200, 200 | 1132 | True | During the injected failure, organic IDs matched the scoreless GPS fallback sequence. |
