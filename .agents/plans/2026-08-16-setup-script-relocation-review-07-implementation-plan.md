---
id: 2026-08-16-setup-script-relocation-review-07-implementation-plan
name: setup-script-relocation-review — Specify the smallest safe implementation and verification
kind: plan
status: done
---

# Scope

Create the smallest safe implementation plan for relocating the repository bootstrap script from `init.sh` to `scripts/setup.sh`, updating repository references, preserving the init workflow behavior, and verifying safely. No application source, documentation source, release metadata, secrets, or generated release files are edited in this task.

# Evidence read

I reviewed the prior durable plans and the canonical context files available in this snapshot:
- `.agents/plans/2026-08-16-setup-script-relocation-review-01-reference-inventory.md`
- `.agents/plans/2026-08-16-setup-script-relocation-review-02-correctness.md`
- `.agents/plans/2026-08-16-setup-script-relocation-review-03-readability.md`
- `.agents/plans/2026-08-16-setup-script-relocation-review-04-architecture.md`
- `.agents/plans/2026-08-16-setup-script-relocation-review-05-security.md`
- `.agents/plans/2026-08-16-setup-script-relocation-review-06-performance.md`
- `.replit`
- `replit.md`
- `docs/releasing.md` (verification block)
- `init.sh` (top of file / path derivation)

# Conclusions

The relocation is not blocked by any finding in the prior review plans. The only hard requirement is that the relocated script must continue to resolve the repository root from its own location so that `.bin/`, `.gradle/`, `.agents/skills/`, and `local.properties` stay rooted at the repo root.

The safest minimal implementation is:
1. Move the executable bootstrap implementation to `scripts/setup.sh`.
2. Preserve `init.sh` only as a thin compatibility wrapper that delegates to `scripts/setup.sh` so external callers do not break.
3. Update the live workflow and documentation references to the new canonical path.
4. Update release syntax checking to validate the new file.

# Exact implementation plan

## 1) File move / ownership boundary

- Add `scripts/setup.sh` as the canonical bootstrap entrypoint.
- Keep `init.sh` present as a wrapper during the transition, unless the main agent explicitly chooses a breaking removal.
- The wrapper should do nothing except exec or source the relocated script with preserved arguments and exit code.
- The relocated script should compute the repo root from `scripts/setup.sh`, not from the caller, by climbing one directory up from `scripts/` before deriving `WORKSPACE`/`ROOT_DIR`.

## 2) Required reference updates

Update every live repository reference discovered in the scan:
- `.replit`: change the init workflow command from `bash init.sh` to `bash scripts/setup.sh`.
- `replit.md`: change `[[init.sh]]` to `[[scripts/setup.sh]]` so the canonical bootstrap reference matches the new path.
- `docs/releasing.md`: change the shell syntax gate from `bash -n init.sh .github/scripts/*.sh` to `bash -n scripts/setup.sh .github/scripts/*.sh`.
- `.gitignore`: leave generated paths untouched; the comment mentioning `init.sh` is historical and optional for this relocation, so it should only be updated if the main agent wants the comment to track the new canonical script name.

## 3) Verification gates required before handoff

Run these checks after the move and reference updates:
- `source .bin/env.sh >/dev/null 2>&1 || true` for the repo-managed environment preface, as used by the release docs.
- `bash -n scripts/setup.sh init.sh .github/scripts/*.sh` or the updated documented equivalent, to confirm shell syntax across the relocated script and adjacent scripts.
- A repository-wide reference search for `init.sh` and `scripts/setup.sh` to confirm there are no stale live references outside intentional compatibility/history text.
- A diff review gate focused on the relocation: ensure only the bootstrap move, wrapper, and explicit reference updates changed.
- If the main agent prefers a stricter gate, include `git diff --check` to catch whitespace and patch-format mistakes.

## 4) Compile / build safety gate

Because the task is a bootstrap-script relocation and not an app behavior change, the minimum safe build gate is:
- verify the repository still parses the setup shell scripts with `bash -n`;
- optionally run the existing JVM unit-test and debug-assemble command only if the main agent wants a higher-confidence post-move smoke test.

The relocation itself does not require publishing, release metadata edits, or secret access.

# Remaining risks

- If `init.sh` is removed instead of wrapped, any external caller still using `./init.sh` will break. This is the only meaningful compatibility risk.
- If the relocated script does not re-anchor to the repository root, it will misplace `.bin`, `.gradle`, and skill-sync state under `scripts/`.
- If both `init.sh` and `scripts/setup.sh` are left as full bootstrap implementations, the repository will have two executable bootstrap paths and duplicated startup cost.
- The prior review findings do not block the relocation, but they do require the root-resolution behavior to be preserved exactly.

# Conventional commit description

`refactor: move bootstrap script to scripts/setup.sh`

If the compatibility wrapper is retained, a slightly more explicit alternative is:

`refactor: relocate bootstrap script and keep init.sh wrapper`

# Verification status

Static review only. I read the requested files and the prior durable plans, but I did not edit application files, documentation source files, release metadata, or generated metadata.

FILE_WRITTEN: .agents/plans/2026-08-16-setup-script-relocation-review-07-implementation-plan.md
