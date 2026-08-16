---
id: 2026-08-16-full-code-review-axes-00-context-reconciliation
name: full-code-review-axes — Reconcile saved context with the current project
kind: plan
status: done
implementation_status: partial
---

## Scope
Read-only context reconciliation only. No application source, build configuration, release metadata, documentation, memory, or tests were edited. This pass inspected git state, repository layout, canonical docs, Replit/bootstrap wiring, env setup, Gradle/npm entrypoints, current test files, and the listed durable memory topics to establish what later review axes should trust.

## Evidence and current state

- Git state: the original reconciliation snapshot was `0e5a733` on `feature/full-code-review-remediation`; subsequent remediation work advanced the same branch to `a665233`, matching its remote-tracking branch, with a clean tree at the time of this update. The current checkout is not `dev`, and no local `origin/dev` ref is available for comparison.
- Repository map: top-level tree still contains the expected Android app, Gradle, docs, scripts, workflows, tests, plans, and memory files. Current review-plan artifacts exist under `.agents/plans/` including `2026-08-16-full-code-review-axes.js`, the release-review axis files, setup relocation review files, prior analysis plans, and the final remediation artifacts.
- Canonical docs are aligned on the current product story:
  - `replit.md:7-47` still points to README, docs, release, CONTRIBUTING, and `.replit`; the stack and architectural split match the current app, encrypted indexed storage, backup codecs, clipboard gateway, and same-origin updater.
  - `README.md:31-115` documents local encrypted storage, YAML/CSV backups, same-origin verified updater behavior, and the verification command `source .bin/env.sh && ./gradlew check :app:assembleDebug`.
  - `README.md:116-145` and `docs/releasing.md:193-257` both describe semantic-release, release manifest handling, and the local verification commands.
  - `docs/README.md:3-10` links the release, troubleshooting, and contribution references and does not point at retired paths.
  - `CONTRIBUTING.md:5-12` still says work happens on `dev` and PRs target `dev`.
- Replit/bootstrap wiring:
  - `.replit:10-40` still defines `Setup Project`, `Push (dev)`, and `Pull (dev) - rebase`; the run button is `Setup Project`.
  - This matches the workflow-entrypoint memory; no renamed workflow names were found.
- Toolchain/env setup:
  - `.bin/env.sh:1-9` exports `JAVA_HOME`, `ANDROID_HOME`, `GRADLE_USER_HOME`, `JAVA_TOOL_OPTIONS`, and a PATH that includes Java and Android platform tools/cmdline tools.
- Gradle/npm entrypoints and config:
  - `settings.gradle.kts:1-20` sets root project name `CopyNote` and includes `:app` only.
  - `app/build.gradle.kts:3-157` uses the Android application, Kotlin serialization, compose compiler, and spotless plugins; debug uses the dev manifest URL while default manifest fallback remains main; release still wires keystore signing and optional `noProguard`.
  - `gradle/libs.versions.toml:1-38` is the version catalog source of truth and matches the stack named in `replit.md`.
  - `package.json:1-15` contains the Node semantic-release dependency set only; no extra tooling entrypoints were discovered there.
- Current tests:
  - `app/src/test/java/...` contains data, UI, and update tests, including `EntryListPerformancePolicyTest.kt`, `EntryListViewModelTest.kt`, `UpdateCheckerTest.kt`, `AccountRepositoryTest.kt`, `CsvCodecTest.kt`, `DatabaseKeyStoreTest.kt`, `EntryStoreTest.kt`, `YamlCodecTest.kt`, and `DebugLogExportActionTest.kt`.
  - `app/src/test/java/android/net/TestUri.java` is a test support shim.
- Existing review/plan artifacts:
  - There are multiple completed review-plan docs for release, setup-script relocation, trust-boundary hardening, encrypted storage, safer backup recovery, million-account search, and prefetch throttling under `.agents/plans/`.
- The current context-reconciliation plan driver is `.agents/plans/2026-08-16-full-code-review-axes.js:17-218`, which explicitly says the later axes must review the ten requested axes sequentially and prohibits editing source during review. All review artifacts and the verification gate are complete. Implementation progress is tracked separately below and is not represented by the review artifact `status: done` field.

## Post-review implementation reconciliation

The review artifacts were completed before remediation began. Their `status: done`
frontmatter means the assigned report or plan was written and verified; it does
not mean that the recommended implementation was completed.

All eight ordered remediation batches now have implementation commits on the
current branch:

- `b49bb55` — `fix(update): centralize release manifest origin` — batch 1.
- `3e6540f` — `fix(release): fail fast on missing signing secrets` — batch 2.
- `0e5a733` and `b02d143` — validated import reuse and the explicit preview contract — batches 3 and 7.
- `2627fad` — `fix(ui): keep account prefetch collecting` — batch 4.
- `6a9cbf7` — `fix(viewmodel): reconcile optimistic mutations on failure` — batch 5.
- `3c5bc08` — `refactor(storage): add explicit migration ownership` — batch 6.
- `a665233` — Compose smoke coverage and dependency-ownership notes — batch 8.

The source tree, git history, and fresh verification are authoritative. Batch 3
still uses bounded whole-document codec parsing, and the direct `org.json` test
dependency remains outside the version catalog; both are documented follow-on
risks rather than unrecorded planned work.

## Stale or historical items

- `docs/releasing.md:7-10` still shows an example version line (`dev ──> v1.1.6-dev.1`, `main ──> v1.1.6`). That is illustrative documentation, not a live version claim, so it should be treated as historical example text.
- `docs/releasing.md:219-243` includes a sample manifest payload and explains custom `releaseManifestUrl`; this is documentation/example content, not current release metadata.
- The repository root still contains generated/runtime artifacts such as `.gradle/`, `.cache/`, `local.properties`, and `.bin/`; these are environment-specific and not source-of-truth files for review conclusions.
- `.agents/plans/2026-08-16-full-code-review-axes.js` is a review driver, not application code; its task list is current, but the plan file itself is historical orchestration metadata.

## Exact review scope for later axes

Later axes must stay within the review-only contract stated in the plan driver: inspect current files, cite exact evidence, and do not edit application source, build config, release metadata, docs, memory, or tests. The intended review scope is the live tree represented by:

- canonical docs: `replit.md`, `README.md`, `docs/README.md`, `docs/releasing.md`, `CONTRIBUTING.md`, `.replit`
- environment/tooling: `.bin/env.sh`, `settings.gradle.kts`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `package.json`, `.github/workflows/*`, `.github/scripts/*`
- source/test tree: `app/src/main/**` and `app/src/test/**`
- durable memory topics listed above, only as cross-checks against current source

## Verification commands later axes should use

Use the repository-managed environment first, then the project gates already documented in the repo:

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
```

For narrower, lower-cost verification or when diagnosing Gradle resource pressure:

```bash
source .bin/env.sh
./gradlew --no-daemon -Dorg.gradle.jvmargs='-Xms512m -Xmx2048m -Dfile.encoding=UTF-8' -Dorg.gradle.workers.max=1 check :app:assembleDebug
```

For release-tooling and script verification, the documented commands in `docs/releasing.md:245-257` remain current:

```bash
source .bin/env.sh 2>/dev/null || true
./gradlew :app:testDebugUnitTest :app:assembleDebug
npm ci
node -e "JSON.parse(require('fs').readFileSync('app-release.json', 'utf8')); console.log('release JSON valid')"
node -e 'const m=require("./app-release.json"); if (!m.version || !m.download_url || !/^[0-9a-f]{64}$/.test(m.sha256)) process.exit(1); console.log("release metadata valid")'
node -e "JSON.parse(require('fs').readFileSync('.releaserc', 'utf8')); console.log('semantic-release config valid')"
bash -n scripts/setup.sh .github/scripts/*.sh
```

## Remaining risks / watch items

- The documented `releaseManifestUrl` defaults differ between debug and default builds in `app/build.gradle.kts`; later review axes should confirm any current behavior against the updater implementation and tests.
- The repository still contains generated artifacts and environment files, so later axes should avoid treating them as source changes.
- The setup-script change committed after the original reconciliation moved/bootstrap-adjusted external skill setup; the current `scripts/setup.sh` and its committed review results are the source of truth for that path.
- The current branch includes post-review implementation commits, so older statements that describe the review tree before remediation must be read as historical-at-generation-time evidence.
- Memory-based guidance about patch-file final newlines and bounded Gradle verification was applied while validating the later remediation commits.

## Conclusion
Current project context is aligned with the current checkout and the post-review
implementation history. The canonical docs, workflow names, stack, and
verification gates are current. All ordered batches have implementation
commits; the remaining codec-streaming and dependency-catalog items are
explicit follow-on risks. Future work must use the implementation ledger and
git history rather than treating `status: done` as an implementation claim.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-00-context-reconciliation.md
