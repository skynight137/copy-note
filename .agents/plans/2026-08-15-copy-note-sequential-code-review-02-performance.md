---
id: 2026-08-15-copy-note-sequential-code-review-02-performance
name: copy-note-sequential-code-review — Performance findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Performance review.
tags: [code-review, 02-performance]
---

**Scope:** repository contracts and current implementation in `app/src/main/java/com/copynote/app`, `app/src/main/res`, `app/src/test/java`, `app/src/androidTest`, `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml`, `app-release.json`, `.releaserc`, `package.json`, `package-lock.json`, `README.md`, `SECURITY.md`, `NOTICE`, `docs/`, `.github/`, `.bin/`, with emphasis on updater redirect handling, SQLCipher/encrypted-storage migration, backup recovery, release metadata, and tests.

**Axis:** Performance

**Verification:** Ran `find app/src/test/java -type f | sort && find app/src/androidTest -type f | sort`, `rg -n "UpdateChecker|releaseManifestUrl|app-release|SQLCipher|backup|restore|migration|cache|performance|sequential|redirect|download_url|signature_download_url" app/src/main/java app/src/test/java app/src/androidTest .github scripts -g '!**/build/**'`, read the canonical docs and implementation files listed above, and executed `source .bin/env.sh >/dev/null 2>&1 || true; ./gradlew -q testDebugUnitTest --tests com.copynote.app.update.UpdateCheckerTest --tests com.copynote.app.ui.EntryListPerformancePolicyTest` successfully.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| PERF-01 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:75-115` | The updater writes every download to disk before digest validation, which means a failed or mismatched fetch performs unnecessary I/O and cache churn. This is acceptable for APK install flow but still adds latency on repeated failures. | Consider streaming the download into a temp file that is only promoted after digest verification, or explicitly document that the current disk write is intentional for installability and cache reuse. | `downloadAndVerify()` always writes to `"$safeVersion.apk.part"`, computes the digest after the full transfer, and only then renames to the final APK path; on mismatch it deletes both temp and destination files. Tests cover the happy path and digest mismatch, but no optimization path exists. | accepted-risk |
| PERF-02 | LOW | `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:385-478` | Plaintext-to-encrypted migration performs a full copy, a full row-count pass, and then a reopen verification pass, which doubles work for large legacy databases. That is safer for recovery, but it increases first-launch migration latency and peak I/O. | If migration time becomes noticeable on large datasets, fold verification into the copy phase with stronger bookkeeping or reuse the already-read cursor data to avoid the second full scan; otherwise keep as-is for safety. | `migratePlaintextDatabase()` copies every `entries` and `metadata` row, computes `sourceCount`, computes `encryptedCount`, and then reopens the migrated database to verify the count again before promoting. Android tests validate correctness and recovery, not migration cost. | accepted-risk |
| PERF-03 | LOW | `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:381-388` | The install action canonicalizes and validates the APK path on every install tap. This is negligible in normal use, but it is unnecessary repeated filesystem work when the same verified APK can be reused. | Cache the verified canonical update directory or path in the ViewModel/UI state once the file is verified, so install-time checks only need a single equality test and existence check. | `onInstall` recomputes `context.cacheDir/canonicalFile`, `apk.canonicalFile`, and multiple guards before launching the installer. The cost is minor, but it is a recurring hot-path step for each install attempt. | accepted-risk |
