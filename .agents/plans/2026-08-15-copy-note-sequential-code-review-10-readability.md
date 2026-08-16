---
id: 2026-08-15-copy-note-sequential-code-review-10-readability
name: copy-note-sequential-code-review — Readability findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Readability review.
tags: [code-review, readability]
---

**Scope:** Reviewed `replit.md`, `README.md`, `CONTRIBUTING.md`, `docs/releasing.md`, `.releaserc`, `app-release.json`, `.bin/env.sh`, `app/build.gradle.kts`, `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`, `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt`, `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`, `app/src/main/java/com/copynote/app/data/DatabaseKeyStore.kt`, `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt`, and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`. Also checked the repository state with `git rev-parse --short HEAD`, `git branch --show-current`, and `git status --short`.

**Axis:** Readability

**Verification:** Ran `git rev-parse --short HEAD`, `git branch --show-current`, `git status --short`, `find`, `rg`, and targeted `sed` reads of the relevant source, tests, release metadata, and environment files. I did not run `source .bin/env.sh && ./gradlew check :app:assembleDebug`, so the full Gradle gate was not verified in this review-only pass.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| RDR-01 | MEDIUM | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:37-149` | The checker mixes manifest validation, version comparison, cache naming, download, digest verification, and redirect policy in one class. Even though the logic is bounded, the class reads like a sequence of unrelated responsibilities, which raises cognitive load when reviewing the updater redirect fix. | Split the checker into small collaborators or private helpers with names that reflect each step: metadata fetch, manifest validation, artifact download, and integrity check. | `check()` and `downloadAndVerify()` each contain multiple distinct phases, and the same file also defines redirect handling helpers and transport plumbing. The tests cover behavior, but the implementation remains dense. | recommended |
| RDR-02 | MEDIUM | `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:385-536` | The encrypted migration path was previously difficult to scan because rollback, recovery-file swapping, row copying, and verification were interleaved in one nested flow. | Resolved by giving each migration phase a named helper and explicit temporary/recovery file roles. Keep the phase-oriented flow when making future storage changes rather than reintroducing a monolithic migration block. | `migratePlaintextDatabase` now delegates copying, metadata transfer, row-count verification, post-swap reopen verification, rollback, and temporary-file cleanup to focused helpers; migration/reopen tests cover the resulting behavior. | resolved |
| RDR-03 | LOW | `app/src/main/java/com/copynote/app/data/DatabaseKeyStore.kt:1-125` | The key store helper is functionally straightforward, but the public `open()` path combines recovery-file reconciliation, key reuse, migration startup, and cleanup without an obvious “happy path” summary. That makes the encrypted-storage bootstrap harder to grasp on first read. | Add brief comments or refactor into smaller private methods named for the sequence of decisions, especially around recovery promotion and migration triggering. | `open()` first repairs recovery files, then chooses whether to create or reuse a passphrase, then decides whether to migrate, and finally reopens the database. The logic is correct but compact. | optional |
| RDR-04 | LOW | `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt:1-260` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt:1-320` | The test files are comprehensive, but several test names describe behavior in long, domain-heavy phrases that make the test list harder to skim quickly. This slightly increases review effort when validating the updater redirect fix and the storage migration changes. | Prefer shorter, more uniform test names that still identify the scenario and expected outcome. Group related redirect, migration, and recovery cases more visibly with helper builders or local constants. | The tests are behaviorally clear, but names such as `migrationPreservesMetadataAndBoundedNavigation` and `manual update check exposes release notes before download` require extra parsing to understand the intent at a glance. | optional |

No additional readability findings were identified in the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-10-readability.md
