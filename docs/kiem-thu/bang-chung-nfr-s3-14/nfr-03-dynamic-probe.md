# NFR-03 dynamic probe

- Run-ID: nfr03-s314-20261216-dynamic
- BaseUrl: https://localhost
- GitCommit: 3574ab22564209aa351f2f87eb56a0e962ca8f0b
- StartedAtUtc: 2026-12-16T09:21:03.9085857+00:00
- FinishedAtUtc: 2026-12-16T09:21:44.2009800+00:00
- allPassed: True

| Probe | HTTP statuses in request order | Elapsed (ms) | Passed | Detail |
|---|---|---:|---|---|
| NFR03-FALLBACK-MISSING-SCORES | 200, 200 | 693 | True | The scoreless fixture received distance-ordered organic results. |
| NFR03-INTERACTION-UPDATE-5M | 200, 200, 200, 200, 200 | 37014 | True | Fresh score rows and valid recommendations arrived within the update deadline. |
| NFR03-REMOVE-LISTING-IMMEDIATE | 200, 200, 200 | 765 | True | The listing disappeared immediately while its score row remained. |
| NFR03-LOCK-OWNER-IMMEDIATE | 200, 200, 200 | 712 | True | The listing disappeared immediately while its score row remained. |
| NFR03-FALLBACK-JOB-FAILURE | 200, 200, 200 | 854 | True | During the injected failure, organic IDs matched the scoreless GPS fallback sequence. |
