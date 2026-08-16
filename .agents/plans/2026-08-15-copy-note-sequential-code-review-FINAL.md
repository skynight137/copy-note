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

**Scope:** Reconciled the ten axis reviews against the current Copy Note checkout after the updater origin hardening, Compose prefetch throttling, legacy-repository boundary, typed metadata failures, and account-database migration-refactor commits. The review covers correctness, performance, scalability, infrastructure fit, library hygiene, security, data integrity/concurrency, observability, maintainability, and readability; overlapping findings remain deduplicated.

**Verification context:** The current checkout passed `:app:check` and
`:app:assembleDebug` with the repository toolchain after the reconciliation
formatting fixes. An unconstrained combined Gradle run lost its daemon during
debug packaging without a task-level failure; the same gate passed with one
worker and a bounded heap. The remaining findings are optional follow-ups,
accepted risks, or the connected-device limitation recorded in the
encrypted-database plan.

**Deduplicated priority work items**

### High-severity blockers
No unresolved HIGH or CRITICAL findings were reported in the reviewed axes.

### Completed required follow-up
1. **Large-storage migration complexity**
   - Deduped findings: SCAL-1, MNT-01, RDR-02
   - Scope: `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
   - Problem: Plaintext-to-encrypted migration is correct but monolithic, with repeated-row-count verification and intertwined rollback/recovery state.
   - Disposition: Completed by extracting copy, swap, verification, cleanup, and rollback helpers and adding focused migration/reopen coverage. Connected instrumentation remains blocked only by the absence of a device or emulator.
   - Change-size/decomposition: Medium; implementation was split into testable migration stages.
   - Dependency hygiene: No new dependency required; keep the orchestration within existing storage code.

2. **Update checker class separation**
   - Deduped findings: MNT-04, RDR-01
   - Scope: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
   - Problem: Manifest parsing, comparison, download, redirect policy, and digest verification are too densely coupled in one class.
   - Disposition: Accepted as a follow-up refactor; current helper-level behavior and typed result paths are verified, but the checker remains the single updater orchestration boundary.
   - Change-size/decomposition: Medium; defer until updater behavior changes again so the split is not purely structural.

3. **Legacy repository growth boundary**
   - Deduped findings: SCAL-2
   - Scope: `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt`
   - Conclusion: The production composition root uses `SQLiteAccountRepository`, but the legacy implementation remains a full-list fallback and is not suitable for large production collections.
   - Disposition: Completed by enforcing an explicit 10,000-entry fallback boundary; the legacy implementation remains unsuitable as a large-collection growth path.

4. **Typed update metadata failures**
   - Deduped findings: DC-01
   - Scope: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
   - Conclusion: Transport, manifest, and version failures now carry distinct internal kinds while preserving the existing user-facing failure state.
   - Disposition: Completed by the updater failure classification slice.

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
- `SCAL-2` and `DC-01` are resolved by the bounded legacy repository and typed
  metadata-failure slices. The migration refactor is also complete; only the
  connected instrumentation command remains environment-blocked.

**Next-session instructions**
1. Preserve the accepted-risk conclusions unless a product decision changes the
   release, backup, or dependency policy.
2. If an Android device or emulator becomes available, run the connected
   migration tests and reconcile the blocked instrumentation step.
3. Re-run the relevant targeted tests for updater, migration, and list-prefetch
   behavior after any code change.

**Verdict:** APPROVE_WITH_FOLLOW_UP

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-FINAL.md
