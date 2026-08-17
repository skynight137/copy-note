---
id: 2026-08-16-full-code-review-axes-12-remediation-plan
name: full-code-review-axes — Produce the ordered remediation plan
kind: plan
status: done
implementation_status: partial
---

# Ordered remediation plan

## Scope

This is a review-only remediation plan synthesized from the ten axis results plus the compile/diff/commit gate. No application source, build configuration, release metadata, documentation, memory, or tests were modified while preparing this plan.

The plan deduplicates findings, keeps Critical/Required ahead of Optional/Nit/FYI, groups related fixes into the smallest safe commits, and calls out items already controlled or not reproducible. Evidence below uses the exact files/lines already verified in the earlier axis reports and the current source tree.

## Verification basis

- Context reconciliation confirmed the current branch, docs, workflow names, bootstrap env, and verification commands are current.
- The axis reports covered correctness, performance, scalability, infrastructure, dependency hygiene, security, data integrity/concurrency, observability, maintainability, and readability.
- The compile/diff/commit gate passed `source .bin/env.sh`, `./gradlew :app:assembleDebug --no-daemon`, and `./gradlew check --no-daemon`, so the tree is currently buildable and testable.
- No release was published and no secrets were accessed while preparing this plan. Implementation files were edited only in later remediation commits listed in the post-plan reconciliation below.

## Post-plan implementation reconciliation

This artifact's `status: done` means the remediation plan was produced and
verified. The implementation ledger below was reconciled against the current
source tree and git history after the planned batches were executed.

| Batch | Planned change | Current implementation state | Evidence |
|---|---|---|---|
| 1 | Centralize release manifest origin | Implemented | `b49bb55` — `fix(update): centralize release manifest origin` |
| 2 | Fail fast on missing release signing secrets | Implemented | `3e6540f` — `fix(release): fail fast on missing signing secrets` |
| 3 | Preserve validated import results and remove duplicate buffering | Implemented for the preview/confirm path; follow-on risk remains | `0e5a733` and `b02d143`; codec parsing remains bounded whole-document parsing |
| 4 | Keep pagination prefetch collecting continuously | Implemented | `2627fad`; the collector no longer uses `.take(1)` |
| 5 | Reconcile optimistic mutations on failure | Implemented | `6a9cbf7`; failed mutations restore/reload visible state |
| 6 | Add explicit migration ownership | Implemented | `3c5bc08`; migration entry is guarded by `MigrationLock` |
| 7 | Unify import contract and narrow the legacy shim | Implemented | `b02d143`; preview and commit use the retained import contract |
| 8 | Add Compose UI test coverage and resolve version ownership | Implemented; Compose coverage, override rationale, and the JVM-only `org.json` coordinate are now catalog-owned | `app/src/androidTest/java/com/copynote/app/ui/EntryListScreenTest.kt`, `gradle/libs.versions.toml`, and `app/build.gradle.kts` |

Implementation status is derived from the current source tree and git history, not from the plan artifact's `status` field.

## Deduplicated findings

### Critical

#### 1) Hard-coded release/update origin is still repository-specific and can drift from the current checkout

Evidence:
- `app/build.gradle.kts:48-69` defaults `RELEASE_MANIFEST_URL` to `https://raw.githubusercontent.com/skynight137/copy-note/main/app-release.json` for release and the `dev` branch for debug.
- `README.md:136-137` and `docs/releasing.md:221-243` still point at the old `skynight137/copy-note` URLs in examples.
- `UpdateChecker.kt:19-40, 137-188, 245-312` enforces same-origin correctly once the URL is configured, but the default configuration still encodes the old origin.

Why it matters:
- This is the highest-risk deployment drift: debug/release builds can validate the wrong feed if the repository origin changes, even though transport checks are strict.

Already controlled / not reproducible:
- Same-origin HTTPS verification, redirect constraints, and SHA-256 verification are already implemented and tested. The defect is the default origin source, not the transport boundary.

Smallest safe commit:
- Make the manifest origin a single source of truth for both Gradle defaults and release tooling, or fail fast when the current repository identity does not match the expected release origin.
- Update docs/examples to match the derived origin at the same time.

Acceptance tests:
- Debug and release builds resolve the manifest URL from one canonical origin source.
- Same-origin tests still pass.
- Fork/repository-transfer scenarios fail clearly instead of silently using the stale upstream path.

Compile/diff/commit gate:
- Re-run `source .bin/env.sh && ./gradlew :app:assembleDebug --no-daemon`.
- Re-run `source .bin/env.sh && ./gradlew check --no-daemon`.
- Inspect `git diff --check`.
- Commit shape: `fix(update): centralize release manifest origin`

#### 2) Release workflow secret handling can fail late and ambiguously

Evidence:
- `.github/workflows/release.yml:44-66` imports `GPG_PRIVATE_KEY_B64` before asserting presence, and validation happens only later.

Why it matters:
- Signing is a trust boundary. Late failure risks noisy, hard-to-diagnose release runs and partial side effects.

Already controlled / not reproducible:
- No evidence of a live secret leak. This is a workflow robustness issue, not a secret exposure issue.

Smallest safe commit:
- Add explicit non-empty checks before any secret decode/import step.
- Keep the later validation as defense in depth.

Acceptance tests:
- A missing signing secret exits at the first secret-check step with a clear message.
- A valid release workflow still imports the key and proceeds normally.

Compile/diff/commit gate:
- Run `bash -n .github/scripts/*.sh` and `node -e "JSON.parse(require('fs').readFileSync('.releaserc', 'utf8'))"`.
- Re-run the repository verification gate if workflow edits touch release docs or scripts.
- Commit shape: `fix(release): fail fast on missing signing secrets`

### Required

#### 3) Import/export and backup parsing still buffer whole documents and duplicate preview materialization

Evidence:
- `SQLiteAccountRepository.kt:164-259` and `EntryStore.kt:64-88` read full input text before validation/write.
- `YamlCodec.kt:32-188` and `CsvCodec.kt:32-267` parse full documents into row objects; `decode()` collapses failures to `emptyList()`.
- `EntryListViewModel.kt:579-657` materializes `imported` and then `legacyImported = imported.toList()` for some paths.

Why it matters:
- Large backups can double-buffer in memory and obscure malformed input vs empty input.

Already controlled / not reproducible:
- Backup validation tests exist and cover malformed/blank/empty cases; the issue is scale and error fidelity, not total absence of checks.

Smallest safe commit:
- Change the codec/repository contract so preview/validation returns a reusable typed result instead of collapsing to `emptyList()`.
- Remove the second import copy (`legacyImported`) by reusing a single immutable snapshot or committing directly from the validated result.

Acceptance tests:
- Malformed backups remain distinguishable from empty backups.
- Preview and confirm reuse the same validated rows without duplicate traversal/copy.
- Existing codec tests continue to pass.

Compile/diff/commit gate:
- Run `./gradlew :app:testDebugUnitTest --no-daemon` if the change touches codecs or import flows.
- Then run `./gradlew check --no-daemon`.
- Commit shape: `refactor(backup): preserve validated import results`

#### 4) One-shot pagination prefetch still stalls deeper scrolling

Evidence:
- `EntryListScreen.kt:169-182` uses `snapshotFlow ... .filter { it }.take(1)` and exits after the first threshold crossing.
- `EntryListViewModel.kt:696-739` drives page loading from that trigger.

Why it matters:
- This is both a correctness and scalability issue: scrolling can stop advancing pages unless unrelated state changes restart the effect.

Already controlled / not reproducible:
- The list is already bounded by `MAX_RENDERED_ROWS = 1000`, so the visible UI is not unbounded; the problem is backend/page-load continuation.

Smallest safe commit:
- Move prefetch logic into a continuous flow/derived-state collector or ViewModel policy.
- Keep the load boundary and page-size policy intact.

Acceptance tests:
- Repeated scrolling beyond the first page continues to load more rows.
- The prefetch collector does not stop after the first threshold crossing.
- The existing performance-policy test still passes, and a new regression test proves repeated page advancement.

Compile/diff/commit gate:
- Run `./gradlew :app:testDebugUnitTest --no-daemon` and `./gradlew check --no-daemon`.
- Commit shape: `fix(ui): keep account prefetch collecting`

#### 5) Optimistic mutation updates can leave visible state ahead of persistence on failure

Evidence:
- `EntryListViewModel.kt:401-460` updates UI state before persistence completes for add/update/delete/toggle/copy flows.
- `EntryListViewModel.kt:793-807, 810-815` catches persistence failures but only logs/notifies; it does not restore the prior snapshot or reload from storage.
- `EntryListViewModel.kt:579-610, 620-657` also updates page entries after import attempts.

Why it matters:
- A failed write can leave the screen showing changes that never committed.

Already controlled / not reproducible:
- Mutation serialization exists via `mutationMutex`; the issue is rollback/reconciliation, not concurrent overwrite.

Smallest safe commit:
- Move visible-state mutation to after successful persistence, or capture/restore a pre-change snapshot on failure.
- Keep the mutation mutex and existing notices intact.

Acceptance tests:
- A simulated repository failure leaves UI state aligned with storage.
- Successful writes still update the UI promptly.
- Existing mutation-serialization tests continue to pass.

Compile/diff/commit gate:
- Run `./gradlew :app:testDebugUnitTest --no-daemon`.
- Then run `./gradlew check --no-daemon`.
- Commit shape: `fix(viewmodel): reconcile optimistic mutations on failure`

#### 6) Migration/recovery paths still depend on file moves without an explicit single-writer boundary

Evidence:
- `AccountDatabase.kt:77-83, 333-350, 385-530` performs migration, recovery, verification, and cleanup through file moves and database reopening.
- `AccountDatabase.kt:385-530` does the main plaintext-to-encrypted migration in one large block.
- `LegacyAccountRepository.kt` and the data-migration paths are still part of the fallback story.

Why it matters:
- Concurrent startups or interrupted migration can create split-brain file state.

Already controlled / not reproducible:
- Existing migration/recovery logic does verify row counts and keep a recovery copy; this is about explicit ownership and resumability, not missing safety checks.

Smallest safe commit:
- Introduce a single migration lock/marker and split migration into explicit phases.
- Preserve the current verified-recovery behavior.

Acceptance tests:
- Concurrent migration entry is serialized or rejected clearly.
- Crash/restart paths resolve to a deterministic state.
- Existing migration tests continue to pass.

Compile/diff/commit gate:
- Run `./gradlew :app:testDebugUnitTest --no-daemon`.
- Run `./gradlew check --no-daemon`.
- Commit shape: `refactor(storage): add explicit migration ownership`

#### 7) Repository/UI import contract still mixes preview, commit, and legacy compatibility paths

Evidence:
- `EntryListViewModel.kt:127-178, 579-657, 743-790` duplicates preview selection, legacy snapshot handling, pinned derivation, and compatibility state.
- `LegacyAccountRepository.kt:21-56, 94-153` reimplements ordering/paging/windowing in pure Kotlin.
- `AccountRepository.kt:33-40` keeps a preview/import shim as a default method.

Why it matters:
- This is the main maintainability/data-integrity risk: the same import policy and ordering logic live in multiple places.

Already controlled / not reproducible:
- The compatibility layer is intentional and current; the plan is to collapse or time-box it, not to remove current functionality blindly.

Smallest safe commit:
- Move duplicate policy into a single repository/import contract.
- Delete or isolate the legacy compatibility path only after callers are confirmed migrated.

Acceptance tests:
- Import preview and commit use the same duplicate/selection rules.
- No loss of current import/export behavior.
- Regression tests cover IDs and duplicate handling at commit time.

Compile/diff/commit gate:
- Run `./gradlew :app:testDebugUnitTest --no-daemon`.
- Then `./gradlew check --no-daemon`.
- Commit shape: `refactor(data): unify import contract and legacy shim`

#### 8) Compose/dependency hygiene is missing a direct Compose UI test harness and has mixed version ownership

Evidence:
- `app/build.gradle.kts:11-34` includes Compose runtime/UI/material deps but no Compose UI test dependencies.
- `gradle/libs.versions.toml:4-28` mixes BOM-managed Compose with explicit `compose-material3` and `ui-tooling` versions.
- `app/build.gradle.kts:12-16` adds `org.json` directly to tests while production code uses it too.

Why it matters:
- Compatibility-sensitive UI regressions are less likely to be caught, and dependency ownership is split.

Already controlled / not reproducible:
- The current build passes; this is a hygiene/coverage gap, not a failing build.

Smallest safe commit:
- Add Compose test dependencies and one smoke test.
- Decide whether the explicit Compose overrides are intentional; if so, document them in the version catalog/build.
- Move `org.json` under the same version-ownership policy or document the exception.

Acceptance tests:
- Compose UI smoke test compiles and runs under the unit/instrumentation strategy chosen by the project.
- Version catalog ownership is unambiguous.
- `./gradlew check --no-daemon` remains green.

Compile/diff/commit gate:
- Run `./gradlew check --no-daemon`.
- If instrumentation dependencies are added, also validate the relevant Android test target.
- Commit shape: `test(android): add compose smoke coverage`

### Optional / Consider

#### 9) Manifest backup-rule duplication can drift

Evidence:
- `AndroidManifest.xml:7-18`, `backup_rules.xml:1-4`, and `data_extraction_rules.xml:1-10` duplicate the same exclusions.

Plan:
- If touched alongside another storage change, generate or share the exclusion source so both XMLs stay in sync.

Acceptance tests:
- Both backup-rule files exclude the same paths after the change.

Commit shape:
- `refactor(android): share backup exclusion rules`

#### 10) FileProvider/update cache directory contract is duplicated

Evidence:
- `AndroidManifest.xml:10-17`, `update_file_paths.xml:1-5`, `UpdateChecker.kt:148-188`, and `EntryListScreen.kt:377-400` all assume the same `cache/updates` path shape.

Plan:
- Introduce a shared updater contract constant/helper for the update cache directory.

Acceptance tests:
- Verified APK install still resolves from the same cache directory.
- FileProvider and updater use the same path constant.

Commit shape:
- `refactor(update): centralize verified APK cache path`

#### 11) Search debounce still lives in Compose instead of the ViewModel

Evidence:
- `EntryListScreen.kt:149-160` debounces with `delay()` inside composition.
- `EntryListViewModel.kt:349-352` already owns the query state.

Plan:
- Move debounce to the ViewModel flow pipeline so the screen only emits intent.

Acceptance tests:
- Typing still debounces correctly.
- The screen no longer owns timing policy.

Commit shape:
- `refactor(ui): move search debounce into viewmodel`

#### 12) Update failure typing is broader in the UI than in the checker

Evidence:
- `UpdateChecker.kt:52-70, 86-133, 137-188` returns distinct failure kinds.
- `UpdateUiState.kt` and `EntryListScreen.kt:444-520` collapse most of that structure into generic wording.

Plan:
- Surface the failure kind in the dialog/support text while keeping user-facing messages privacy-safe.

Acceptance tests:
- Transport/manifest/version/download/verification failures remain distinguishable.

Commit shape:
- `feat(update): surface typed failure kinds`

#### 13) Release workflows and branch naming are still duplicated across docs and `.replit`

Evidence:
- `.replit:10-40`, `.releaserc`, and `.github/workflows/release.yml` all encode branch semantics.
- `README.md:116-145` and `CONTRIBUTING.md:5-12` repeat the same branch guidance.

Plan:
- If branch policy changes, update the canonical docs and workflow names together; otherwise leave as-is.

Acceptance tests:
- Documentation and workflow branch semantics remain in sync.

Commit shape:
- `docs(release): align branch workflow references`

#### 14) Readability-only cleanups are present but not urgent

Evidence:
- `EntryEditorDialog.kt` compares against exact error strings.
- `EntryListViewModel.kt` uses generic `message` naming.
- `ReleaseManifest.kt` defaults `description` silently.

Plan:
- Prefer typed validation state and clearer naming when adjacent work touches these files.

Acceptance tests:
- Local intent is clearer without changing behavior.

Commit shape:
- `refactor(ui): type editor validation state`

## Commit ordering recommendation

1. `fix(update): centralize release manifest origin`
2. `fix(release): fail fast on missing signing secrets`
3. `refactor(backup): preserve validated import results`
4. `fix(ui): keep account prefetch collecting`
5. `fix(viewmodel): reconcile optimistic mutations on failure`
6. `refactor(storage): add explicit migration ownership`
7. `refactor(data): unify import contract and legacy shim`
8. `test(android): add compose smoke coverage`
9. Optional follow-ons only if the corresponding area is already being edited.

## Remaining risks

- The current compatibility layer is still the largest source of duplicate logic; if it remains open-ended, future drift will continue.
- Backup/import scalability still depends on text-buffered codecs unless the import contract is changed.
- Update safety is strong after origin alignment, but operator mistakes in release secrets or branch topology can still break publishing.
- At plan-generation time, this plan did not claim any implementation fix had been made; it only ordered the safe remediation work. The post-plan reconciliation above records the implementation commits that followed.

## Final note

The easiest safe fix to start with is the manifest-origin centralization because it is narrow, security-relevant, and structurally contained. However, the commit sequence above keeps security/data-integrity blockers ahead of cosmetic or purely readability work.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-12-remediation-plan.md
