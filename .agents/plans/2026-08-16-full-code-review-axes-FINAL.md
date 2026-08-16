---
id: 2026-08-16-full-code-review-axes-FINAL
name: full-code-review-axes — Deduplicated final remediation plan
kind: plan
status: done
implementation_status: partial
---

# Deduplicated final remediation plan

## Scope

This final plan deduplicates the confirmed findings from axes 00 through 11 and turns them into an implementation order. It is review-only: no application source, build configuration, release metadata, documentation, memory, or tests were modified while preparing it.

The plan keeps the ten-axis verdict visible, preserves the context reconciliation, highlights the highest-priority findings, notes controls already present, and orders remediation batches from the easiest safe change upward while keeping correctness, security, and data-integrity work ahead of cosmetic cleanup.

## Ten-axis verdict

- Context reconciliation: current checkout and docs are aligned; stale items are limited to illustrative examples and environment/generated artifacts.
- Correctness: several boundary and contract issues remain, especially backup/import error fidelity, stale preview confirmation, optimistic UI state, and updater failure typing.
- Performance: hot paths are mostly bounded; continuous prefetch and validated import reuse are now in place, while search debounce, whole-document codec parsing, and repeated pinned-list rebuilds remain follow-on costs.
- Scalability: the largest growth risks are text-buffered import/export, OFFSET paging at deep positions, and synchronous repository cancellation limits.
- Infrastructure: release-origin defaults, branch assumptions, backup-rule duplication, FileProvider path coupling, and workflow secret handling need consolidation.
- Library hygiene: Compose test coverage is missing, Compose artifact ownership is mixed, `org.json` is owned outside the version catalog, and `mavenLocal()` remains a provenance tradeoff.
- Security: core trust controls are already present, but debug manifest origin, secret validation timing, and URI boundary hardening still matter.
- Data integrity / concurrency: migration ownership, import commit policy, and optimistic mutation rollback remain the main invariants to make explicit.
- Observability: failure classification exists, but the UI and workflow output still flatten too much context for recovery and correlation.
- Maintainability: the legacy compatibility layer and duplicated policy/state logic are the main architectural debt.
- Readability: typed state and specific names would improve local comprehension, but these are downstream of the larger structural issues.

## Context reconciliation

- Current checkout and branch context are aligned with the review driver; the repository is on `feature/full-code-review-remediation`, and the canonical docs and workflows still describe the current single-module CopyNote app and its release flow. The branch has no local `origin/dev` ref for a direct comparison.
- The current review scope is the live tree: `replit.md`, `README.md`, `docs/README.md`, `docs/releasing.md`, `CONTRIBUTING.md`, `.replit`, `.bin/env.sh`, `settings.gradle.kts`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `package.json`, `.github/workflows/*`, `.github/scripts/*`, `app/src/main/**`, and `app/src/test/**`.
- The earlier plan correctly treated illustrative release examples and generated artifacts as historical or environmental rather than source-of-truth content.
- The compile/diff/commit gate already passed under the repository-managed environment, so this final plan is ordered for remediation rather than unblock work. Later implementation commits are tracked separately below.

## Post-plan implementation status

The final plan's `status: done` records completion of the plan artifact. The
current implementation ledger was refreshed against the source tree, git
history, and verification results:

- **Implemented:** batch 1, `b49bb55`, release manifest origin centralization.
- **Implemented:** batch 2, `3e6540f`, early release signing-secret validation.
- **Implemented:** batches 3 and 7, `0e5a733` plus `b02d143`, validated import reuse and the explicit preview contract; codec parsing remains whole-document and bounded.
- **Implemented:** batch 4, `2627fad`, continuous pagination prefetch.
- **Implemented:** batch 5, `6a9cbf7`, mutation failure reconciliation.
- **Implemented:** batch 6, `3c5bc08`, migration ownership.
- **Partially implemented:** batch 8, `a665233`, Compose smoke coverage and explicit Compose override notes; the direct `org.json` test dependency remains outside the version catalog.

The current source tree, git log, and fresh verification are authoritative. Do
not infer implementation completion from `status: done`.

## Highest-priority findings

### 1) Release/update origin still bakes in the old repository identity

Evidence:
- `app/build.gradle.kts:48-69` defaults `RELEASE_MANIFEST_URL` to `https://raw.githubusercontent.com/skynight137/copy-note/main/app-release.json` for release and the `dev` branch for debug.
- `UpdateChecker.kt:19-40, 137-188, 245-312` correctly enforces HTTPS, same-origin, redirect limits, and SHA-256 verification once a URL is configured.
- `README.md:136-145` and `docs/releasing.md:221-243` still show the old repository URLs in release examples.
- `app/build.gradle.kts` is the live default source of truth for the app’s manifest origin, so this is the main drift point.

Why it matters:
- This is the clearest deployment/trust-boundary drift: the updater is secure once configured, but the default origin can silently point at the wrong feed after a repository rename or fork.

Already controlled:
- Same-origin checks, digest verification, redirect limits, and HTTPS-only validation are already in place and exercised by tests.

### 2) Release signing secrets can fail late in the workflow

Evidence:
- `.github/workflows/release.yml:44-66` imports `GPG_PRIVATE_KEY_B64` before asserting it is non-empty; validation happens later.

Why it matters:
- Signing is a trust boundary. Failing late makes release runs harder to diagnose and increases the chance of partial side effects.

Already controlled:
- The workflow does validate the secrets later; the gap is early failure and clearer operator feedback.

### 3) Import/export still buffers whole documents and duplicates validated rows

Evidence:
- `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:164-259`
- `app/src/main/java/com/copynote/app/data/EntryStore.kt:64-88`
- `app/src/main/java/com/copynote/app/data/YamlCodec.kt:32-188`
- `app/src/main/java/com/copynote/app/data/CsvCodec.kt:32-267`
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:579-657`

Why it matters:
- Large backups can be double-buffered in memory, and malformed input is still collapsed too aggressively in some call paths.

Already controlled:
- Validation exists and covers malformed/blank/empty cases; the issue is scale and error fidelity, not a lack of checks.

### 4) Pagination prefetch can stall after the first threshold crossing

Evidence:
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:169-182` uses `snapshotFlow(...).filter { it }.take(1)`.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:696-739` depends on that trigger for page loading.

Why it matters:
- This is both a correctness and scalability issue: deeper scrolling can stop advancing pages unless the effect restarts for unrelated reasons.

Already controlled:
- The rendered list is capped by `MAX_RENDERED_ROWS = 1000`, so the problem is continuation, not unbounded UI retention.

### 5) Optimistic mutations can leave visible state ahead of persistence on failure

Evidence:
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:401-460`
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:579-610, 620-657`
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:793-815`

Why it matters:
- A failed write can leave the UI showing a change that never committed.

Already controlled:
- Mutation serialization exists via `mutationMutex`; the gap is rollback/reconciliation, not concurrent overwrite.

### 6) Migration/recovery still depends on file moves without an explicit single-writer boundary

Evidence:
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:77-83, 333-350, 385-530`

Why it matters:
- Concurrent startups or interrupted migration can produce split-brain file state.

Already controlled:
- Row-count verification and recovery copies already exist; the missing piece is explicit ownership/resumability.

### 7) The repository/UI import contract still mixes preview, commit, and legacy compatibility

Evidence:
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:127-178, 579-657, 743-790`
- `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt:21-56, 94-153`
- `app/src/main/java/com/copynote/app/data/AccountRepository.kt:33-40`

Why it matters:
- The same policy and ordering logic live in multiple places, increasing drift risk.

Already controlled:
- The compatibility layer is intentional and current; the issue is duplication, not broken behavior.

### 8) Compose/dependency hygiene lacks a direct Compose UI test harness and has mixed version ownership

Evidence:
- `app/build.gradle.kts:11-34`
- `gradle/libs.versions.toml:4-28`
- `app/build.gradle.kts:12-16`

Why it matters:
- Compatibility-sensitive UI regressions are less likely to be caught, and dependency ownership is split.

Already controlled:
- The build currently passes; this is a hygiene and coverage gap rather than a failure.

## Controls already present

- SQLCipher plus Keystore wrapping protects the encrypted database passphrase.
- Plaintext-to-encrypted migration verifies row counts and retains a recovery copy during replacement.
- Backup codecs reject malformed/empty imports and require user/pass fields.
- Update metadata/downloads are HTTPS-only, same-origin constrained, digest-verified, and size-bounded.
- Clipboard copies are marked sensitive on supported Android versions.
- Release scripts validate repository naming, digest format, and artifact availability before publishing metadata.
- The main list uses lazy rendering with stable keys and content types.
- Mutation serialization exists via `mutationMutex`.
- The repository-managed environment and verification commands are already documented and confirmed.

## Ordered remediation batches

### Batch 1 — Easiest safe change: centralize the release manifest origin

Goal:
- Remove repository-specific drift from the updater default without weakening the same-origin control.

Targets:
- `app/build.gradle.kts`
- `README.md`
- `docs/releasing.md`
- Any related release helper that derives the manifest URL

Acceptance tests:
- Debug and release builds resolve the manifest URL from one canonical origin source.
- Same-origin tests still pass.
- Fork/repository-transfer scenarios fail clearly instead of silently using a stale upstream path.

Compile/diff/commit gate:
- `source .bin/env.sh && ./gradlew :app:assembleDebug --no-daemon`
- `source .bin/env.sh && ./gradlew check --no-daemon`
- `git diff --check`

Semantic-release-style commit boundary:
- `fix(update): centralize release manifest origin`

### Batch 2 — Fail fast on missing release signing secrets

Goal:
- Make the release workflow stop immediately when signing inputs are absent.

Targets:
- `.github/workflows/release.yml`

Acceptance tests:
- A missing signing secret exits at the first secret-check step with a clear message.
- A valid release workflow still imports the key and proceeds normally.

Compile/diff/commit gate:
- `bash -n .github/scripts/*.sh`
- `node -e "JSON.parse(require('fs').readFileSync('.releaserc', 'utf8'))"`
- Re-run repository verification if workflow docs/scripts are also touched.

Semantic-release-style commit boundary:
- `fix(release): fail fast on missing signing secrets`

### Batch 3 — Preserve validated import results and remove duplicate buffering

Goal:
- Make backup preview/import results reusable and distinguish malformed input from empty input.

Targets:
- `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
- `app/src/main/java/com/copynote/app/data/EntryStore.kt`
- `app/src/main/java/com/copynote/app/data/YamlCodec.kt`
- `app/src/main/java/com/copynote/app/data/CsvCodec.kt`
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`

Acceptance tests:
- Malformed backups remain distinguishable from empty backups.
- Preview and confirm reuse the same validated rows without duplicate traversal/copy.
- Existing codec tests continue to pass.

Compile/diff/commit gate:
- `./gradlew :app:testDebugUnitTest --no-daemon`
- `./gradlew check --no-daemon`

Semantic-release-style commit boundary:
- `refactor(backup): preserve validated import results`

### Batch 4 — Keep pagination collecting continuously

Goal:
- Prevent deeper scrolling from stalling after the first threshold crossing.

Targets:
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`

Acceptance tests:
- Repeated scrolling beyond the first page continues to load more rows.
- The prefetch collector does not stop after the first threshold crossing.
- The existing performance-policy test still passes, and a regression test proves repeated page advancement.

Compile/diff/commit gate:
- `./gradlew :app:testDebugUnitTest --no-daemon`
- `./gradlew check --no-daemon`

Semantic-release-style commit boundary:
- `fix(ui): keep account prefetch collecting`

### Batch 5 — Reconcile optimistic mutations on failure

Goal:
- Ensure visible state matches persistence after failed writes.

Targets:
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`

Acceptance tests:
- A simulated repository failure leaves UI state aligned with storage.
- Successful writes still update the UI promptly.
- Existing mutation-serialization tests continue to pass.

Compile/diff/commit gate:
- `./gradlew :app:testDebugUnitTest --no-daemon`
- `./gradlew check --no-daemon`

Semantic-release-style commit boundary:
- `fix(viewmodel): reconcile optimistic mutations on failure`

### Batch 6 — Add explicit migration ownership

Goal:
- Serialize or clearly own migration so interrupted starts resolve deterministically.

Targets:
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`

Acceptance tests:
- Concurrent migration entry is serialized or rejected clearly.
- Crash/restart paths resolve to a deterministic state.
- Existing migration tests continue to pass.

Compile/diff/commit gate:
- `./gradlew :app:testDebugUnitTest --no-daemon`
- `./gradlew check --no-daemon`

Semantic-release-style commit boundary:
- `refactor(storage): add explicit migration ownership`

### Batch 7 — Unify import contract and narrow the legacy shim

Goal:
- Collapse duplicate import policy and time-box the fallback implementation.

Targets:
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt`
- `app/src/main/java/com/copynote/app/data/AccountRepository.kt`

Acceptance tests:
- Import preview and commit use the same duplicate/selection rules.
- No loss of current import/export behavior.
- Regression tests cover IDs and duplicate handling at commit time.

Compile/diff/commit gate:
- `./gradlew :app:testDebugUnitTest --no-daemon`
- `./gradlew check --no-daemon`

Semantic-release-style commit boundary:
- `refactor(data): unify import contract and legacy shim`

### Batch 8 — Add Compose UI test coverage and resolve version ownership

Goal:
- Add a direct Compose smoke test harness and make dependency ownership clearer.

Targets:
- `app/build.gradle.kts`
- `gradle/libs.versions.toml`

Acceptance tests:
- Compose UI smoke test compiles and runs under the chosen test strategy.
- Version catalog ownership is unambiguous.
- `./gradlew check --no-daemon` remains green.

Compile/diff/commit gate:
- `./gradlew check --no-daemon`
- If instrumentation dependencies are added, validate the relevant Android test target too.

Semantic-release-style commit boundary:
- `test(android): add compose smoke coverage`

## Explicit blockers

- No blocker prevented producing this final plan.
- The main blocker for remaining implementation is sequencing: the repository still has several coupled structural debts, so fixes should be committed in batches rather than all at once.
- Online dependency advisory validation was not performed, so library-hygiene conclusions remain local-evidence only.

## Limitations

- This plan is based on static review plus the already-confirmed compile/diff/commit gate; it does not include runtime measurements from device benchmarks.
- Exact remediation order within a batch may shift if the main agent discovers tighter implementation coupling during editing.
- Documentation drift items that are already accurate for the current repository origin are treated as lower priority than source-level trust and integrity issues.
- Existing tests cover many boundaries, but not every proposed regression path yet; acceptance tests are therefore implementation targets, not already-passing guarantees.

## Final ordering summary

1. `fix(update): centralize release manifest origin`
2. `fix(release): fail fast on missing signing secrets`
3. `refactor(backup): preserve validated import results`
4. `fix(ui): keep account prefetch collecting`
5. `fix(viewmodel): reconcile optimistic mutations on failure`
6. `refactor(storage): add explicit migration ownership`
7. `refactor(data): unify import contract and legacy shim`
8. `test(android): add compose smoke coverage`

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-FINAL.md