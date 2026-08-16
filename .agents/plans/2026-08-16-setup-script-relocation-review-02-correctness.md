---
id: 2026-08-16-setup-script-relocation-review-02-correctness
name: setup-script-relocation-review — Review relocation correctness
kind: plan
status: done
---

## Scope
Reviewed whether relocating the repository bootstrap script from `init.sh` to `scripts/setup.sh` can preserve behavior without editing files. Focused on Bash path resolution, `WORKSPACE`, relative writes, sourced environment output, workflow invocation, idempotency, error handling, and documentation commands.

## Evidence
- `init.sh:1-3` uses Bash strict mode (`set -euo pipefail`), so path-sensitive behavior and any wrapper must preserve exit semantics.
- `init.sh:10-18` derives `WORKSPACE` from `BASH_SOURCE[0]`, then anchors every important path off that value: `.bin`, `.gradle`, `.agents/skills`, and Replit skill sources.
- `init.sh:263-287` writes `ENV_FILE` to `$WORKSPACE/.bin/env.sh` and `local.properties` to the repository root, both relative to `WORKSPACE`.
- `init.sh:292-303` sources the generated env file and verifies `java`/`adb`, so a wrapper must not change the emitted environment contents or the location of `.bin/env.sh`.
- `init.sh:304-350` prints a completion summary that references `$BIN`, `$ENV_FILE`, and `./scripts/generate-keystore.sh`; those references stay valid only if repository-root execution remains the same.
- `.replit:21-29` hardcodes the init workflow as `bash init.sh`.
- `replit.md:18-22` documents `[[init.sh]]` as the skill bootstrap entrypoint.
- `docs/releasing.md:245-257` includes `bash -n init.sh .github/scripts/*.sh`, which would stop checking the bootstrap script after relocation unless updated.
- `README.md:77-105` and `docs/releasing.md:66,186,250,266` already assume `.bin/env.sh` is sourced from the repository root.
- `scripts/generate-keystore.sh:5-6` resolves the repository root from its own file location and is safe to keep as-is; its error text still expects `.bin/env.sh` from the repo root.

## Conclusions
1. Behavior can be preserved only if the relocated script computes `WORKSPACE` from `scripts/setup.sh` correctly. Because `BASH_SOURCE[0]` would then resolve to `scripts/setup.sh`, `WORKSPACE` becomes the repository root only if the script uses `$(dirname -- "${BASH_SOURCE[0]}")/..` or equivalent. A straight move without compensating path logic would point `WORKSPACE` at `.../scripts`, breaking `.bin`, `.gradle`, `.agents/skills`, `local.properties`, and the completion summary paths.
2. The init workflow must be updated from `bash init.sh` to `bash scripts/setup.sh` in `.replit`, otherwise the run button will continue calling the old location.
3. Documentation and verification commands must be updated to reference `scripts/setup.sh`; otherwise `docs/releasing.md:256` will syntax-check a stale path and hide breakage in the actual bootstrap script.
4. If repository consumers still rely on `init.sh`, a compatibility wrapper or symlink is required. Without one, the move is behaviorally breaking for any external invocation not already updated.
5. Idempotency appears preservable: the script already uses existence checks for SDK/JDK installs and `rsync --delete` for skill sync. However, that idempotency only remains correct if the new path still resolves the same repository root and writes to the same destinations.

## Required remedies
- Update the relocated script so its root calculation intentionally climbs one level from `scripts/` to the repository root before computing `BIN`, `SDK`, `GRADLE_USER_HOME`, `SKILL_ROOT`, and write targets.
- Update `.replit` run workflow invocation to `bash scripts/setup.sh`.
- Update `replit.md` skill-bootstrap reference from `[[init.sh]]` to the new script name/path.
- Update `docs/releasing.md:256` to syntax-check `scripts/setup.sh` instead of `init.sh`.
- If `init.sh` is removed, add a compatibility wrapper or update every remaining external reference; otherwise preserve a thin wrapper that delegates to `scripts/setup.sh` to avoid breaking existing automation.
- Keep the generated env file path and contents unchanged so `source .bin/env.sh` continues to work after relocation.

## Verification
Verified by static inspection only; no files were edited and no workflows were run. Evidence was gathered from `init.sh`, `.replit`, `replit.md`, `README.md`, `docs/releasing.md`, and `scripts/generate-keystore.sh`, plus a repository-wide reference search for `init.sh` and `scripts/setup.sh`.

## Remaining risks
- External users or tooling may still call `./init.sh`; if no wrapper is retained, those entrypoints will fail even if internal references are updated.
- Any undocumented references outside the searched files would also need migration.
- This review did not validate the future `scripts/setup.sh` implementation itself, only the preservation requirements implied by the current bootstrap behavior.

FILE_WRITTEN: .agents/plans/2026-08-16-setup-script-relocation-review-02-correctness.md
