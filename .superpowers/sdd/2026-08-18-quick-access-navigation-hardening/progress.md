# SDD ledger — plan: docs/superpowers/plans/2026-08-18-quick-access-navigation-hardening.md

## Preflight scan

| Scope | Relationship | Finding | Ruling |
|---|---|---|---|
| Task 1 ↔ Task 2 | Shared EntryListViewModelTest.kt; Task 1 produces the mutation-race regression test consumed by Task 2 | Sequential dependency; no contradiction | Run Task 1 test-first, then Task 2 implementation and full focused class tests |
| Task 2 ↔ Task 3 | ViewModel behavior consumed by Compose screen test | Sequential dependency; UI test must follow implementation | Run Task 3 after Task 2 focused JVM tests pass |
| Task 1 | Deferred repository test fixture and current bounded rows | Test must use existing repository doubles and assert stale lookup cannot replace rows | No conflict |
| Task 2 | Keeps rows, stores lookup in pageJob, preserves openRequestId | Aligns with global constraints and memory | No conflict |
| Task 3 | Repeated Open semantics and target visibility | Requires actual semantics already exposed by PinnedEntryRow | No conflict |
| Task 4 | Diff/review/focused checks | Does not introduce new behavior | No conflict |

## Rulings

- No plan/spec conflict found. README and quick-access-navigation.md are reachable and agree with the plan.
- Task 1: fix round 1/5 opened — reviewer found the deferred fixture was call-count-dependent, did not reliably establish an off-window target, and could not prove stale lookup rejection.
- Task 1: fix round 2/5 opened — reviewer found the deferred fixture still inferred open and mutation-refresh phases from mutable state instead of explicit request gates.
- Task 1: fix round 2/5 (finding addressed, 0 open — explicit lookup and mutation gates; commits 6c53130..ddd941e)
- Task 1: complete (commits 6c53130..ddd941e, review clean)
- Task 2: complete (commits ddd941e..6bba821, review approved; 1 minor deferred)
