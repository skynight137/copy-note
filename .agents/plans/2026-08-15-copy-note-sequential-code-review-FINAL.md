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

**Scope:** Aggregated the ten axis reviews for the current Copy Note checkout on `chore/sequential-code-review`, covering correctness, performance, scalability, infrastructure fit, library hygiene, security, data integrity/concurrency, observability, maintainability, and readability. The merged result preserves only unresolved items and deduplicates overlapping findings across axes.

**Verification context:** This final report is based on the ten completed source reviews. Several axes reported static verification only; performance and maintainability additionally reported successful Gradle runs in their review notes, while correctness, scalability, security, data/concurrency, observability, and readability explicitly did not rerun the full build/test gate in their pass. The merged verdict therefore reflects review findings rather than a fresh end-to-end validation run.

**Deduplicated priority work items**

### High-severity blockers
No unresolved HIGH or CRITICAL findings were reported in the reviewed axes.

### Required / medium-priority follow-up
1. **Updater trust-boundary hardening**
   - Deduped findings: COR-01, COR-02, SEC-01, SEC-02
   - Scope: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`, `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt`
   - Problem: HTTPS-only validation is not enough; redirects and manifest-provided URLs can still leave the expected release origin.
   - Priority work item: Constrain redirects and manifest/download URLs to the expected release origin or a signed metadata contract, and add tests for cross-host HTTPS redirects and foreign-host manifest URLs.
   - Change-size/decomposition: Small-to-medium; best split into redirect policy, manifest validation, and download verification tests.
   - Dependency hygiene: Keep the minimal parser/transport stack unless stronger validation requires a new library.

2. **Compose prefetch throttling**
   - Deduped findings: PERF-1
   - Scope: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
   - Problem: Prefetch evaluation can re-run frequently during scroll/layout churn.
   - Priority work item: Gate prefetch on stable threshold transitions or a derived paging boundary so repeated visible-index updates do not repeatedly traverse the load-next-page path.
   - Change-size/decomposition: Small; likely localized to the composable effect and one focused test update.

3. **Large-storage migration complexity**
   - Deduped findings: SCAL-1, MNT-01, RDR-02
   - Scope: `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
   - Problem: Plaintext-to-encrypted migration is correct but monolithic, with repeated-row-count verification and intertwined rollback/recovery state.
   - Priority work item: Extract helpers for copy, swap, verification, and rollback; add explicit migration-state short-circuiting and interruption/reopen tests for large datasets.
   - Change-size/decomposition: Medium; should be split into smaller helpers plus targeted migration/recovery tests.
   - Dependency hygiene: No new dependency required; keep the orchestration within existing storage code.

4. **Update checker class separation**
   - Deduped findings: MNT-04, RDR-01
   - Scope: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
   - Problem: Manifest parsing, comparison, download, redirect policy, and digest verification are too densely coupled in one class.
   - Priority work item: Factor into smaller collaborators or private helpers with narrow responsibilities to reduce future change risk.
   - Change-size/decomposition: Medium; can be staged without changing behavior.

### Low-priority follow-up / accepted risk
1. **Export buffering and writer lifecycle**
   - Deduped findings: PERF-2, PERF-3
   - Scope: `app/src/main/java/com/copynote/app/data/EntryStore.kt`, `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
   - Conclusion: Backup/debug export paths are acceptable but buffer full payloads and do some manual writer management.
   - Recommendation: Consider streaming or `use {}` cleanup if export volume grows.

2. **Scalability of legacy in-memory repository**
   - Deduped findings: SCAL-2
   - Scope: `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt`
   - Conclusion: Keep this path test-only or explicitly capped to small fixtures; do not promote it to production growth paths without replacing full-list sorts.

3. **Early size checks for update downloads**
   - Deduped findings: SCAL-3
   - Scope: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
   - Conclusion: Optional optimization to reject oversize artifacts earlier using manifest/response size hints.

4. **Release/config contract drift**
   - Deduped findings: INF-1, INF-3
   - Scope: `.github/workflows/release.yml`, `.releaserc`, `.github/scripts/*`, `app/build.gradle.kts`, `README.md`, `docs/releasing.md`, `app-release.json`
   - Conclusion: Add lightweight contract checks for manifest/release wiring if release automation evolves further.

5. **Dependency hygiene**
   - Deduped findings: LH-001, LH-002, LH-003, LH-004, LH-005, LH-006
   - Scope: `gradle/libs.versions.toml`, `app/build.gradle.kts`, `package.json`, `package-lock.json`, release metadata
   - Conclusion: Mostly accepted-risk items; the only active hygiene follow-up is to move toward stable Compose Material 3 and remove production-only tooling dependencies if unused.

6. **Diagnostics/observability**
   - Deduped findings: OBS-01, OBS-02, OBS-03
   - Scope: ViewModel, storage, update-check flows
   - Conclusion: Debug logging is local-only; consider structured, sanitized failure codes and optional telemetry if operational visibility becomes important.

7. **Maintainability/readability refinements**
   - Deduped findings: MNT-02, MNT-03, RDR-03, RDR-04
   - Scope: `PlainTextFileStore.kt`, `DatabaseKeyStore.kt`, tests
   - Conclusion: Useful refactors, but not blockers.

### Dead-code / accepted-risk conclusions
- No dead-code removal is required by the reviews.
- Several items were explicitly marked accepted-risk and should remain documented rather than fixed immediately: debug manifest branch wiring, backup boundary docs, SQLCipher size cost, and the one-shot import preview contract.
- No unresolved CRITICAL/HIGH findings remain in the reviewed axes.

**Next-session instructions**
1. Start with the deduplicated updater trust-boundary work; it is the most important remaining correctness/security follow-up.
2. Then address the Compose prefetch throttling fix and the AccountDatabase migration refactor, splitting them into small testable steps.
3. If time remains, refactor UpdateChecker into smaller helpers/collaborators and decide whether export buffering or observability follow-ups are worth implementing now or deferring.
4. Preserve the accepted-risk conclusions unless a product decision changes the release, backup, or dependency policy.
5. Re-run the relevant targeted tests for updater, migration, and list-prefetch behavior after any code change.

**Verdict:** REQUEST_CHANGES

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-FINAL.md