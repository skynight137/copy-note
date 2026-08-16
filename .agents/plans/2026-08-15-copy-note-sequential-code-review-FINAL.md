---
id: 2026-08-15-copy-note-sequential-code-review-FINAL
name: copy-note-sequential-code-review — final review
kind: plan
category: review
status: done
reusable: false
description: Merged outcome of the ten-axis copy-note-sequential-code-review review.
tags: [code-review]
---

**Scope:** Reconciled the ten axis reviews against the current Copy Note `dev` checkout after the updater origin hardening and Compose prefetch throttling commits. The review covers correctness, performance, scalability, infrastructure fit, library hygiene, security, data integrity/concurrency, observability, maintainability, and readability; overlapping findings remain deduplicated.

**Verification context:** The current checkout passed `source .bin/env.sh && ./gradlew check :app:assembleDebug` and the focused prefetch/ViewModel/updater unit tests. The remaining review findings are static follow-ups or accepted risks; no new application source changes were made during this reconciliation.

**Deduplicated priority work items**

### High-severity blockers
No unresolved HIGH or CRITICAL findings were reported in the reviewed axes.

### Required follow-up
1. **Large-storage migration complexity**
   - Deduped findings: SCAL-1, MNT-01, RDR-02
   - Scope: `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
   - Problem: Plaintext-to-encrypted migration is correct but monolithic, with repeated-row-count verification and intertwined rollback/recovery state.
   - Priority work item: Extract helpers for copy, swap, verification, and rollback; add explicit migration-state short-circuiting and interruption/reopen tests for large datasets.
   - Change-size/decomposition: Medium; should be split into smaller helpers plus targeted migration/recovery tests.
   - Dependency hygiene: No new dependency required; keep the orchestration within existing storage code.

2. **Update checker class separation**
   - Deduped findings: MNT-04, RDR-01
   - Scope: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
   - Problem: Manifest parsing, comparison, download, redirect policy, and digest verification are too densely coupled in one class.
   - Priority work item: Factor into smaller collaborators or private helpers with narrow responsibilities to reduce future change risk.
   - Change-size/decomposition: Medium; can be staged without changing behavior.

3. **Legacy repository growth boundary**
   - Deduped findings: SCAL-2
   - Scope: `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt`
   - Conclusion: The production composition root uses `SQLiteAccountRepository`, but the legacy implementation remains a full-list fallback and is not suitable for large production collections.
   - Required follow-up: Keep this repository test-only or explicitly cap its use; do not promote it to a growth path without indexed/paged access.

4. **Typed update metadata failures**
   - Deduped findings: DC-01
   - Scope: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
   - Conclusion: Metadata transport, parse, and version failures still collapse into one `MetadataFailure`, weakening retry/diagnostic decisions without corrupting stored data.
   - Required follow-up: Introduce typed internal failure distinctions if retry policy or diagnostics become a product requirement.

### Low-priority follow-up / accepted risk
1. **Export buffering and writer lifecycle**
   - Deduped findings: PERF-2, PERF-3
   - Scope: `app/src/main/java/com/copynote/app/data/EntryStore.kt`, `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
   - Conclusion: Backup/debug export paths are acceptable but buffer full payloads and do some manual writer management.
   - Recommendation: Consider streaming or `use {}` cleanup if export volume grows.

2. **Early size checks for update downloads**
   - Deduped findings: SCAL-3
   - Scope: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
   - Conclusion: Optional optimization to reject oversize artifacts earlier using manifest/response size hints.

3. **Release/config contract drift**
   - Deduped findings: INF-1, INF-3
   - Scope: `.github/workflows/release.yml`, `.releaserc`, `.github/scripts/*`, `app/build.gradle.kts`, `README.md`, `docs/releasing.md`, `app-release.json`
   - Conclusion: Add lightweight contract checks for manifest/release wiring if release automation evolves further.

4. **Dependency hygiene**
   - Deduped findings: LH-001, LH-002, LH-003, LH-004, LH-005, LH-006
   - Scope: `gradle/libs.versions.toml`, `app/build.gradle.kts`, `package.json`, `package-lock.json`, release metadata
   - Conclusion: Mostly accepted-risk items; the only active hygiene follow-up is to move toward stable Compose Material 3 and remove production-only tooling dependencies if unused.

5. **Diagnostics/observability**
   - Deduped findings: OBS-01, OBS-02, OBS-03
   - Scope: ViewModel, storage, update-check flows
   - Conclusion: Debug logging is local-only; consider structured, sanitized failure codes and optional telemetry if operational visibility becomes important.

6. **Maintainability/readability refinements**
   - Deduped findings: MNT-02, MNT-03, RDR-03, RDR-04
   - Scope: `PlainTextFileStore.kt`, `DatabaseKeyStore.kt`, tests
   - Conclusion: Useful refactors, but not blockers.

### Dead-code / accepted-risk conclusions
- No dead-code removal is required by the reviews.
- Several items were explicitly marked accepted-risk and should remain documented rather than fixed immediately: debug manifest branch wiring, backup boundary docs, SQLCipher size cost, and the one-shot import preview contract.
- No unresolved CRITICAL or HIGH findings remain in the reviewed axes.
- `SCAL-2` and `DC-01` remain required review follow-ups; the final verdict stays
  `REQUEST_CHANGES` until their disposition is explicitly changed or the
  corresponding implementation work is completed.

**Next-session instructions**
1. The updater trust-boundary and Compose prefetch work items are complete and
   verified in the current checkout.
2. Address the remaining required legacy-repository growth boundary and typed
   metadata-failure disposition before changing the review verdict.
3. Then address the AccountDatabase migration refactor, splitting it into small
   testable steps.
4. Preserve the accepted-risk conclusions unless a product decision changes the
   release, backup, or dependency policy.
5. Re-run the relevant targeted tests for updater, migration, and list-prefetch
   behavior after any code change.

**Verdict:** REQUEST_CHANGES

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-FINAL.md
