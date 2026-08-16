---
id: 2026-08-16-setup-script-relocation-review-04-architecture
name: setup-script-relocation-review — Review relocation architecture
kind: plan
status: done
---

## Scope
Reviewed whether `scripts/setup.sh` is the right ownership boundary for the bootstrap flow, and whether `.replit` workflow configuration, repository documentation, generated toolchain files, and ignored state stay cleanly separated after the relocation. I focused on hidden assumptions about repository root resolution and on avoiding a second bootstrap path.

## Evidence
- `.replit` still wires the Run button to `bash init.sh`, so the repository currently exposes `init.sh` as the only workflow entrypoint.
- `init.sh` resolves the workspace from `BASH_SOURCE[0]`, which means moving the executable into `scripts/` changes the computed root from the repo root to the `scripts/` directory unless the script is rewritten to re-anchor at `../`.
- `init.sh` owns several distinct concerns today: Android SDK bootstrapping, Java/Gradle environment setup, skill synchronization under `.agents/skills`, and workspace-side output generation. That is broader than a pure `scripts/` helper boundary.
- `.gitignore` intentionally excludes `.agents/skills`, `.bin`, `local.properties`, `app/keystore.jks`, and other local state, so generated bootstrap state is already separated from tracked repo content.
- The repo docs (`README.md`, `replit.md`, `docs/releasing.md`) still reference repository-managed tooling and release flows from the repo root, which implies bootstrap code must preserve root-relative behavior rather than inferring paths from its own directory.
- `scripts/generate-keystore.sh` uses a `ROOT_DIR` that walks one directory up from `scripts/`, which is the correct pattern if `scripts/setup.sh` is meant to live beside it; `init.sh` does not yet follow that convention.
- `docs/releasing.md` still validates shell syntax with `bash -n init.sh .github/scripts/*.sh`, which would preserve a second bootstrap path unless the docs and workflow are collapsed to a single canonical script.

## Conclusions
- **Important:** `scripts/setup.sh` is a reasonable ownership boundary only if it becomes the canonical repository entrypoint and `init.sh` is reduced to a compatibility shim or removed from workflow use. Keeping both as active bootstrap paths would split authority between repo root and `scripts/` and make future changes harder to reason about.
- **Important:** The relocation must explicitly re-anchor repository-relative paths inside `scripts/setup.sh` with `ROOT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"`-style logic; otherwise the script will silently treat `scripts/` as the repo root and misplace `.bin`, `.gradle`, `.agents`, and downloaded tool state.
- **Important:** `.replit` should point at a single canonical setup entrypoint only. If `runButton` continues to call `init.sh` while docs point at `scripts/setup.sh`, the repo will have two bootstrap names even if they share code.
- **Recommended structural remedy:** keep workflow concerns in `.replit`, environment/bootstrap logic in `scripts/setup.sh`, and release/tooling documentation in `README.md`/`docs/releasing.md`; do not let the setup script generate or own workflow definitions.
- **Recommended structural remedy:** if backward compatibility is needed, make `init.sh` a thin wrapper that delegates to `scripts/setup.sh` and marks itself deprecated, so there is one implementation boundary and one source of truth.
- **Recommended structural remedy:** keep generated or local-only state rooted under ignored directories (`.bin`, `.gradle`, `.agents`, `.cache`, `local.properties`) and have `scripts/setup.sh` fail loudly if it cannot resolve the repo root or if it is invoked from an unexpected nested path.
- **Recommended structural remedy:** update verification instructions to reference the canonical setup path only, so shell-syntax checks and documentation do not normalize a second bootstrap script back into circulation.

## Verification
- Read `.replit`, `init.sh`, `scripts/generate-keystore.sh`, `.gitignore`, `README.md`, `replit.md`, and `docs/releasing.md`.
- Searched the repository for bootstrap and repository-root references, including `init.sh`, `scripts/setup.sh`, `.replit`, and root-resolution patterns.
- Confirmed that the current tree still treats `init.sh` as the active bootstrap path and that no `scripts/setup.sh` file exists yet in this snapshot.

## Remaining risks
- I could not inspect the relocated implementation itself because `scripts/setup.sh` is not present in the current repository snapshot.
- If the move introduces a wrapper plus implementation split, the exact boundary still needs review to ensure the wrapper does not reintroduce duplicated path logic.

FILE_WRITTEN: .agents/plans/2026-08-16-setup-script-relocation-review-04-architecture.md
