# SDD ledger — plan: .agents/plans/2026-08-18-updater-diagnostics-and-release-track.md

## Pre-flight scan

| Scope | Producer/consumer | Finding | Ruling |
|---|---|---|---|
| Task 1 self-consistency | release script -> release fixture assertions | The fixture already exercises configurable stable and prerelease versions and expects canonical descriptions; implementation preserves stale descriptions. | Implement the plan's canonical assignment without changing digest, size, URL, signature, or atomic behavior. |
| Task 2 self-consistency | Gradle -> UpdateChecker/ViewModel | Gradle currently emits only the manifest URL, while the checker assumes artifact URLs share that origin. | Add explicit metadata and artifact origins, preserve same-origin defaults for unit fixtures, and pass generated artifact origin from the ViewModel. |
| Task 3 self-consistency | UpdateUiState/ViewModel -> Compose dialog/test | Available state lacks installed version, so the dialog cannot show an unambiguous prerelease comparison. | Add installedVersion and render full labeled versions while preserving actions and verification text. |
| Task 4 self-consistency | DebugLogMetadata -> ViewModel debugSnapshot/tests | No injectable metadata provider exists; current debug snapshots contain only safety note and events. | Add a non-secret normalized metadata value object with a production default and deterministic test injection. |
| Task 5 cross-task | Tasks 2-4 share EntryListViewModel | Sequential implementation is required to avoid constructor/state merge conflicts. | Execute Tasks 1 through 5 sequentially; each task gets its own compile/test, diff, commit, and review gate. |
| Workspace isolation | current checkout on dev | Repository is a normal checkout, not a linked worktree. | Ruling: work in place because the user explicitly requested hands-off in-place compile/diff/commit stages; this branch is dev, not main/master. |

## Rulings

- Ruling: no reachable external spec beyond the approved plan — treat the plan's Global Constraints as binding.

## Task 1
- Base commit: 1b8f32b4329400b67305859aff7edf252f62820d
- Status: in progress
- Task 1: complete (commits 1b8f32b..94259b6, review clean)
- Task 2: in progress
- Task 2 base commit: 94259b69bac554f1dd1524d4b1964bc2a899c2ab
