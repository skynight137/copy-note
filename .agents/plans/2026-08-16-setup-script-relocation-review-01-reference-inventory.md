---
id: 2026-08-16-setup-script-relocation-review-01-reference-inventory
name: setup-script-relocation-review — Audit the setup-script reference surface
kind: plan
status: done
---

# Scope

Audited the setup-script reference surface only. Read the current bootstrap script, Replit workflow, replit.md, docs/releasing.md, .gitignore, CONTRIBUTING.md, README.md, and the delegated plan/memory references discovered by search. No files were edited.

# Evidence inventory

## 1) Current bootstrap script location and self-references

- `init.sh:1-350` is the current bootstrap script. It computes `WORKSPACE` from `BASH_SOURCE[0]` (`init.sh:10`) so its path-sensitive behavior depends on where the script lives.
- `init.sh:263-278` writes `.bin/env.sh` and references the computed `ENV_FILE` path.
- `init.sh:280-287` writes `local.properties` in the repository root.
- `init.sh:342-346` prints `./scripts/generate-keystore.sh` as the release-keystore helper path.
- `init.sh:344-346` already mentions `docs/releasing.md` as the canonical release documentation.

## 2) Replit workflow reference that must change

- `.replit:21-29` defines the `init` workflow.
- `.replit:27-28` invokes `bash init.sh`.
- `.replit:11` sets `runButton = "init"`, which is workflow selection rather than a script-path reference and should remain unchanged unless the workflow name itself changes.

## 3) Canonical docs with intentional historical or unchanged references

- `replit.md:16-22` describes the skill bootstrap and currently links `[[init.sh]]` as the source of skill installation behavior.
  - This is a repository reference that should be updated if the bootstrap script is renamed and the link is meant to stay current.
  - The surrounding text explains current behavior: installs external skill repositories by owner into `.agents/skills/<owner>` and normalizes Replit trees into `.agents/skills/replit/skills` and `.agents/skills/replit/secondary_skills`.
- `docs/releasing.md:245-257` contains local verification commands and `docs/releasing.md:256` explicitly runs `bash -n init.sh .github/scripts/*.sh`.
  - This is a path reference that must change to the new script location so the syntax check continues to cover the setup script.
- `README.md:116-145` covers releases and contribution guidance but does not mention `init.sh` or `scripts/setup.sh` in the currently read lines; no direct setup-script path reference was present there.
- `CONTRIBUTING.md:1-14` contains no setup-script path reference.
- `.gitignore:137-140` says generated skill trees are fully managed by `init.sh` and never committed, and ignores `.agents/skills`.
  - The `.agents/skills` ignore remains relevant and should stay; the comment naming `init.sh` is historical and should be updated only if the comment is intended to track the renamed script.

## 4) Search-discovered plan/memory references

- `.agents/plans/2026-08-16-setup-script-relocation-review.js:16-17` records the requested change from `init.sh` to `scripts/setup.sh`.
- `.agents/plans/2026-08-16-setup-script-relocation-review.js:28-32` states the reference-inventory task and explicitly names `init.sh` and `scripts/setup.sh`.
- `.agents/plans/2026-08-16-setup-script-relocation-review.js:38-39` and `.agents/plans/2026-08-16-setup-script-relocation-review.js:57` contain later-stage review prompts that also use both script names.
- `.agents/plans/2026-08-16-setup-script-relocation-review.js` is a planning artifact, not production code; its mentions are intentionally historical/contextual and should not be edited as part of this inventory task.

# Exact references that must change for the relocation

1. `.replit:27-28` — `bash init.sh` must be updated to the new script path so the init workflow launches the relocated bootstrap script.
2. `replit.md:18-22` — `[[init.sh]]` should be updated to the new script name/path if the document is meant to reflect the live bootstrap entrypoint.
3. `docs/releasing.md:256` — `bash -n init.sh .github/scripts/*.sh` must be updated so release verification still syntax-checks the bootstrap script after the move.
4. `init.sh:342-346` — if `init.sh` is not retained as a compatibility wrapper, the referenced helper path is already correct (`./scripts/generate-keystore.sh`) and does not require change; if the file is moved or renamed, the summary text should be checked for consistency with the new location, but the current text is not itself a blocker for the requested relocation.
5. `.gitignore:139` — the comment naming `init.sh` is historical and only needs changing if the project wants documentation/comments to reflect the new canonical script name.

# Behavior that must remain unchanged

- The init workflow must continue to be the Replit run-button target (`.replit:11`) unless the workflow name changes separately.
- The bootstrap script must continue to resolve the repository root from its own file location and write `.bin/env.sh`, `local.properties`, `.agents/skills`, and the Android toolchain caches in the same places as before (`init.sh:10`, `init.sh:263-287`, `init.sh:304-350`).
- Generated skill trees remain ignored by Git (`.gitignore:137-142`).
- Release documentation and verification must continue to validate the release process without publishing or editing release metadata (`docs/releasing.md:245-263`).

# Intentionally historical references

- `.agents/plans/2026-08-16-setup-script-relocation-review.js` mentions `init.sh` because it is the delegated task definition and review plan. Those mentions are expected and should be preserved.
- `init.sh` itself contains historical references to release helper paths and can remain as-is if the file is preserved as a compatibility shim; if the file is renamed/moved, those internal references should be revisited by the implementation task, not this inventory.
- `.gitignore:139` comment text naming `init.sh` is historical documentation of current ownership of generated skill trees.

# Verification performed

- Read the listed canonical files directly.
- Searched the repository for `init.sh`, `scripts/setup.sh`, `setup script`, `bootstrap script`, and `setup.sh` references.
- Searched `.agents/plans` for plan/memory references that mention the bootstrap script.

# Remaining risks

- The repository may contain additional references outside the files specifically reviewed here, but the search pass found the key live references and the delegated plan mentions.
- The current inventory does not decide whether `init.sh` should remain as a compatibility wrapper or be removed; it only records the reference surface that must be updated or preserved depending on the final implementation strategy.

FILE_WRITTEN: .agents/plans/2026-08-16-setup-script-relocation-review-01-reference-inventory.md
