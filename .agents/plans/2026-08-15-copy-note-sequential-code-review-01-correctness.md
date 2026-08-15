---
id: 2026-08-15-copy-note-sequential-code-review-01-correctness
name: copy-note-sequential-code-review — Correctness findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Correctness review.
tags: [code-review, 01-correctness]
---

**Scope:** repository HEAD `cd2154a` on branch `chore/sequential-code-review`, with focus on updater redirect handling, SQLCipher/encrypted-storage migration, backup recovery, release metadata, and associated tests. Preserved awareness of the pre-existing local `init.sh` edit enabling the addyosmani skill repository; not reviewed as a finding.

**Axis:** Correctness

**Verification:** 
- Ran `./gradlew :app:test` after sourcing `.bin/env.sh`; result: **success**.
- Attempted `./gradlew -q test --tests com.copynote.app.update.UpdateCheckerTest`; result: **failed** because `--tests` was not accepted on that invocation in this environment.
- Did **not** rerun the previously reported `source .bin/env.sh && ./gradlew check :app:assembleDebug` failure, so the known Spotless violation remains unverified as resolved.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| C-01 | HIGH | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:125-126` | Semantic version comparison only considers `major` and `minor` in the first comparison step, so any patch-level differences can be masked when the `minor` comparison is non-zero. This can misclassify update availability for versions like `1.2.0` vs `2.1.0` or other mixed comparisons, leading to missed or spurious update prompts. | Compare `major`, `minor`, and `patch` in order, or replace the custom comparator with a tested SemVer implementation. | The comparator calls `compareValuesBy(this, other, SemanticVersion::major, SemanticVersion::minor)` and then separately checks `patch`, which is not equivalent to a full lexicographic version comparison. | required |
| C-02 | MEDIUM | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:149-160` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt:19-65` | The parser accepts only `x.y.z[-prerelease][+build]` and strips any leading `v`, but the tests cover only basic stable versions. If release metadata publishes a legal SemVer with a build suffix or a more complex prerelease label, miscomparison or rejection could occur without test coverage. | Add explicit tests for prerelease and build-metadata cases and verify ordering against SemVer rules. | The parser removes build metadata and stores prerelease segments, but there are no tests for `1.0.0-alpha.1`, `1.0.0+build.7`, or `v1.0.0` comparison behavior. | recommended |
| C-03 | MEDIUM | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:106-114` | A successful download is only atomically moved into place if the digest matches, but the code does not verify whether a pre-existing destination file is stale, incompatible, or partially written before replacement. If a prior cached APK is corrupt, the current logic silently overwrites it on the next successful download only; until then callers may see an outdated artifact path. | Either include cache validation metadata or ensure callers always treat `VerifiedUpdate.apk` as the only authoritative artifact and never reuse older cache contents blindly. | `Files.move(..., REPLACE_EXISTING)` replaces the destination only after a matching digest; there is no pre-flight cache sanity check or versioned cache cleanup. | accepted-risk |
| C-04 | LOW | `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:20-27` | Optional release fields such as `size_bytes` and `signature_download_url` are parsed and retained, but there is no downstream enforcement of `sizeBytes` or signature availability in the updater flow. That means the metadata contract can advertise integrity properties that are never used. | Either consume the optional fields in the download path or remove them from the published contract until they are enforced. | `ReleaseManifest` exposes `sizeBytes` and `signatureDownloadUrl`, while `UpdateChecker.downloadAndVerify()` validates only HTTPS and SHA-256. | optional |

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-01-correctness.md