---
id: 2026-08-17-code-review-remediation-reconciled
name: Reconciled code-review remediation roadmap
kind: plan
status: planned
implementation_status: partial
---

# Reconciled Code-Review Remediation Roadmap Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Convert the current five-axis quality review into safe, cross-session remediation work without changing application behavior during this planning pass.

**Architecture:** Keep the current model -> data -> ViewModel -> Compose direction. Execute three focused plans: backup/data-integrity hardening, updater/release supply-chain hardening, and UI/state-boundary hardening. Each plan produces independently testable commits and updates its owning documentation only when behavior or operator policy changes.

**Tech Stack:** Kotlin 2.4.10, Android Gradle Plugin 9, Jetpack Compose Material 3, SQLCipher-backed SQLite, JUnit 4, Gradle Kotlin DSL, Bash, Node.js semantic-release.

**Spec:** `replit.md`, `README.md`, `docs/releasing.md`, and the review evidence in `.agents/plans/2026-08-16-full-code-review-axes-FINAL.md`.

## Global Constraints

- Preserve offline local-first storage and the model -> data -> ViewModel -> Compose dependency direction.
- Do not weaken HTTPS, same-origin, SHA-256, size-limit, or temporary-file update controls.
- Keep backup imports explicit, user-selected, and distinguish malformed input from empty input.
- Use the repository-managed toolchain: `source .bin/env.sh`.
- Run focused tests before broad checks; use `git diff --check` before every commit.
- Do not access or print secrets. Workflow validation must fail closed without exposing secret values.
- Treat prior plan `status: done` values as report completion only; implementation status comes from current source and git history.

---

## Current reconciliation

- The current checkout is the shared `dev` branch and includes the previously
  reconciled remediation batches plus strict backup parsing/migration,
  detached updater signature verification, deterministic release artifact
  publication, release-input preflight validation, and initial state
  generation/mutation coordination.
- The backup batch is **partial**: strict YAML/CSV validation, typed preview
  issues, document/row ceilings, locale-independent headers, and retryable
  legacy migration are implemented. Runtime Android migration tests remain
  blocked without a connected device or emulator, and the deprecated direct
  import path still reparses instead of consuming one validated snapshot.
- The updater/release batch is **partial**: detached signature verification,
  exact artifact selection, atomic metadata publication, safe release JSON
  parsing, and early signing-input validation are implemented. Immutable
  action/setup-artifact pinning and pinned remote skill sources remain open.
- The UI/state-boundary batch is **partial**: request-generation guards and a
  mutation mutex are implemented, while deterministic race coverage, update
  request deduplication, bounded page continuation, and UI decomposition remain
  open.
- The setup bootstrap reference set remains `scripts/setup.sh`; its skill
  repository list must remain a valid Bash array so the configured `Setup
  Project` workflow can execute.

## Execution order and dependencies

1. `2026-08-17-backup-integrity-and-bounds.md` - execute first because it defines the import/error contract used by the ViewModel.
2. `2026-08-17-update-release-supply-chain-hardening.md` - independent of backup work; may execute in parallel in a separate worktree.
3. `2026-08-17-state-boundaries-and-ui-decomposition.md` - execute after the backup contract is stable; update-request deduplication and UI extraction can proceed independently within that plan.

## Review verdict

- **Implemented review requirements:** strict legacy migration, bounded backup
  input, locale-independent and schema-strict CSV parsing, initial race-safe
  read/write state application, and release updater signature verification.
- **Required before production release hardening:** pin mutable GitHub Actions
  and setup artifacts, pin remote skill sources, complete deterministic race
  coverage, and finish the remaining backup direct-import contract.
- **Implemented release safeguards:** early keystore/GPG input validation,
  deterministic release APK selection, atomic metadata replacement, and safe
  release JSON parsing.
- **Follow-on maintainability work:** split the 921-line ViewModel and 976-line Compose screen, remove dual compatibility state, avoid exact count queries for every page, and deduplicate update requests.

## Global verification gate

After each implementation batch:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --no-daemon
./gradlew check :app:assembleDebug --no-daemon
git diff --check
bash -n scripts/*.sh .github/scripts/*.sh
node -e "for (const f of ['app-release.json','.releaserc','package.json']) { JSON.parse(require('fs').readFileSync(f, 'utf8')); console.log(f + ': valid JSON'); }"
```

If Gradle loses its daemon without a task failure, retry with one worker and bounded heap as documented in `.agents/memory/gradle-verification-resource-pressure.md`, then record both outcomes.

## Documentation and memory policy

- Update `README.md` or `docs/releasing.md` in the same commit only when a user-visible contract, release operator procedure, or security invariant changes.
- Update `.agents/memory/MEMORY.md` only for a durable non-obvious constraint that cannot be derived from the current code.
- Do not rewrite historical review artifacts to claim implementation completion. Add evidence to the focused plan's reconciliation section instead.

## Completion criteria

- [ ] Each focused plan has a current implementation status backed by source, git, and fresh verification.
- [ ] Every required finding is either fixed with a focused conventional commit or explicitly recorded as blocked with evidence.
- [ ] No unrelated source, generated artifact, secret, or dependency change is included.
- [ ] The final review summary names the exact commands run and the resulting commit boundaries.

FILE_WRITTEN: .agents/plans/2026-08-17-code-review-remediation-reconciled.md