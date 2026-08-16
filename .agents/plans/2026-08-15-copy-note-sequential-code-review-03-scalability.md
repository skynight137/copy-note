---
id: 2026-08-15-copy-note-sequential-code-review-03-scalability
name: copy-note-sequential-code-review — Scalability findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Scalability review.
tags: [code-review, scalability]
---

**Scope:** app/src/main/java/com/copynote/app/data, app/src/main/java/com/copynote/app/ui, app/src/main/java/com/copynote/app/update, app/src/test/java, app/src/androidTest, app/build.gradle.kts, gradle/libs.versions.toml, app-release.json, .releaserc, README.md, CONTRIBUTING.md, SECURITY.md, NOTICE, docs/releasing.md, .bin/env.sh, .agents/memory/compose-account-list-performance.md, .agents/memory/patch-file-newline.md

**Axis:** Scalability

**Verification:** Read the scoped production, test, release, docs, and memory files directly. Ran `git diff --check -- . ':(exclude).git'` and it passed. `git status --short` showed a pre-existing modification outside this review scope: `.agents/plans/2026-08-15-copy-note-sequential-code-review-01-correctness.md`. No build or test commands were rerun in this review.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| SCAL-1 | MEDIUM | `app/src/main/java/com/copynote/app/data/AccountDatabase.kt` (`ensureMigrated`) and `AccountDatabase.open(...)` | Plaintext-to-encrypted migration is wrapped in one transaction after iterating the whole legacy dataset and then reopens the database for verification. On larger stores, migration time scales with a full copy plus a full recount, and a process interruption can force the work to repeat on the next launch. | Keep the current safety checks, but add an explicit migration-state short-circuit and consider chunked import/reopen verification for very large legacy files so startup cost does not grow superlinearly with repeated retries. | `ensureMigrated()` only marks completion after copying every row; `migratePlaintextDatabase()` copies the entire plaintext DB, counts source and destination rows, then reopens the new database for another count before clearing the recovery copy. | recommended |
| SCAL-2 | MEDIUM | `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt` (`page`, `pinned`, `openWindow`) | The legacy in-memory repository materializes and re-sorts the full entry set on every page, pinned, and window request. That is fine for tests and small fixtures, but it degrades sharply with larger collections and makes the fallback path non-viable for growth if it is ever exercised in production. | Keep it test-only or explicitly cap its use to bootstrapping/small fixture paths; if production reuse is intended, replace the full-list sort/filter with paged or indexed access that mirrors the SQLCipher repository. | `page()` calls `currentEntries().asSequence().filter(...).sortedWith(...).toList()`, `pinned()` does the same, and `openWindow()` derives the window from `page("", 0, currentEntries().size...)`, forcing a full traversal. | required |
| SCAL-3 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt` (`downloadAndVerify`) | The update downloader streams the entire APK to disk before checksum validation, but it never uses `sizeBytes` from the manifest or HTTP metadata to reject obviously oversized downloads early. For large or malicious artifacts, the app still spends bandwidth and cache space until the hard 100 MiB cap is crossed. | Use the manifest `sizeBytes` as a preflight bound when present, and consider comparing response size/`Content-Length` before writing the body so oversize artifacts are rejected earlier. | `ReleaseManifest` parses `size_bytes`, yet `downloadAndVerify()` only enforces `MAX_APK_BYTES` while reading the stream and ignores the optional size hint. | optional |

No findings were resolved in this review scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-03-scalability.md

