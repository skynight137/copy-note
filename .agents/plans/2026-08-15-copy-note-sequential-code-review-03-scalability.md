---
id: 2026-08-15-copy-note-sequential-code-review-03-scalability
name: copy-note-sequential-code-review — 03-scalability findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Scalability review.
tags: [code-review, 03-scalability]
---

**Scope:** Scalability review of app code, tests, Gradle/release config, and canonical docs, focused on growth, concurrency, and larger inputs.

**Axis:** Scalability

**Verification:** Source inspection only. I reviewed updater, storage/migration, backup/export, release metadata, build config, and tests relevant to large-input and concurrent-path behavior. I did not run the app or workflows, and I did not modify source.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| SCAL-1 | HIGH | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt` | Update downloads are hard-capped at 100 MiB and metadata at 64 KiB. If future releases exceed these bounds or a CDN serves larger manifests, update checks will fail even when the artifact is valid. | Make size limits configurable per release channel or derive them from manifest metadata; keep a sane default but surface a clearer, versioned failure path. | `downloadAndVerify()` rejects when `bytes > MAX_APK_BYTES`; `check()` rejects when manifest exceeds `MAX_MANIFEST_BYTES`; `MAX_APK_BYTES = 100L * 1024 * 1024`, `MAX_MANIFEST_BYTES = 64L * 1024`. Docs and release tooling allow release JSON to carry `size_bytes`, but the checker ignores it. | required |
| SCAL-2 | MEDIUM | `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt` and `AccountDatabase.kt` | Backup import, export, and plaintext-to-encrypted migration all materialize the full dataset in memory or a full string before processing. Large backups will increase memory pressure and can degrade or fail under growth. | Stream backup parsing/encoding where possible, or at least add explicit large-file limits and chunked decode/encode paths; document the practical maximum backup size. | `importFrom()` does `reader.use { it.readText() }`; `previewImport()` does the same; `export()` hands the whole ordered sequence to codecs, which likely serialize fully; migration copies rows in a transaction but also opens full database views and validates by counts. | recommended |
| SCAL-3 | MEDIUM | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt` | Redirect handling is strictly sequential and single-threaded with no backoff or caching. Repeated update checks on slow or redirect-heavy mirrors can amplify latency and tie up the caller during startup. | Cache the last successful manifest/download result, and consider deferring download verification off the UI-triggered path; keep redirect hops low and expose metrics/errors for repeated failures. | `HttpUrlConnectionTransport.open()` loops redirects synchronously with `MAX_REDIRECTS = 5`, fixed timeouts, and no reuse of prior manifest/result state. This is safe but can become a bottleneck if update checks are triggered frequently. | optional |
| SCAL-4 | LOW | `app/src/main/java/com/copynote/app/data/AccountDatabase.kt` | Migration verification reads the entire source and destination row counts and reopens the migrated database synchronously. On very large databases, this adds extra full-table scans during first-run migration. | Keep the verification, but if the dataset grows significantly, consider a more targeted checksum or incremental verification strategy to reduce migration cost. | `migratePlaintextDatabase()` counts rows in the plaintext DB, counts rows again in the encrypted DB, then reopens the migrated database and recounts it. This is robust, but it is explicitly O(n) multiple times. | accepted-risk |

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-03-scalability.md