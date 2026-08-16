---
id: 2026-08-16-setup-script-relocation-review-FINAL
name: setup-script-relocation-review — Final implementation plan
kind: plan
status: done
---

# Final deduplicated plan

## Five-axis verdict

- **Correctness:** Safe to proceed if the relocated script re-anchors repository-relative paths from `scripts/setup.sh` back to the repo root. A naive move without root recalculation would break `.bin`, `.gradle`, `.agents/skills`, `local.properties`, and environment generation.
- **Readability:** Favor one canonical name, `scripts/setup.sh`, everywhere live docs and workflows point. Avoid keeping both names as active entrypoints in user-facing references.
- **Architecture:** `scripts/setup.sh` is the right canonical ownership boundary only if `init.sh` becomes a compatibility wrapper or is fully retired from workflow/docs usage. Do not split bootstrap authority across two full implementations.
- **Security:** No blocking security finding was identified in the relocation itself. The main security requirement is preserving the exact repository-root anchoring so downloads, writes, and syncs stay confined to repo-owned paths. Existing external-download trust boundaries remain and should not be widened by the move.
- **Performance:** No relocation-specific regression is demonstrated in the current snapshot. The existing cost is already dominated by skill synchronization and external tool downloads. The main performance risk is accidental duplication if both entrypoints perform full bootstrap work.

## Exact safe relocation

1. Move the bootstrap implementation to `scripts/setup.sh`.
2. Make `init.sh` a thin compatibility wrapper only, or remove it only if all external callers are explicitly migrated.
3. In `scripts/setup.sh`, compute the repository root by climbing one directory up from `scripts/` before deriving `WORKSPACE`, `BIN`, `SDK`, `GRADLE_USER_HOME`, `SKILL_ROOT`, and any write targets.
4. Keep the generated environment file path and contents unchanged so `source .bin/env.sh` continues to work.
5. Preserve all repository-scoped writes and syncs exactly where they are today.

## Live reference updates required

- `.replit`: change the init workflow command from `bash init.sh` to `bash scripts/setup.sh`.
- `replit.md`: update the skill-bootstrap reference from `[[init.sh]]` to `[[scripts/setup.sh]]`.
- `docs/releasing.md`: update the syntax check from `bash -n init.sh .github/scripts/*.sh` to `bash -n scripts/setup.sh .github/scripts/*.sh`.
- `.gitignore`: keep ignored paths unchanged; the comment naming `init.sh` is historical and optional to update.

## Required gates

### Compile / syntax gates

- `bash -n scripts/setup.sh init.sh .github/scripts/*.sh`
- `source .bin/env.sh >/dev/null 2>&1 || true`

### Diff / review gates

- Review the diff to confirm only the bootstrap move, wrapper behavior, and explicit live-reference updates changed.
- Run `git diff --check` to catch whitespace or patch issues.
- Search the repository for `init.sh` and `scripts/setup.sh` to ensure stale live references were not left behind outside intentional wrapper/history text.

### Commit gate

- Use a refactor-style commit message such as:
  - `refactor: relocate bootstrap script and keep init.sh wrapper`

## Documentation updates required

- Update canonical repository context so the live bootstrap entrypoint is discoverable from `replit.md`.
- Update release verification instructions in `docs/releasing.md` so shell-syntax validation covers the relocated script.
- Leave broader product, release, and contribution guidance unchanged unless they directly mention the bootstrap path.

## Blocking assessment

No finding currently blocks the relocation.

The only hard requirement is preserving repository-root resolution. If the implementation fails that requirement, the move becomes functionally incorrect and should not be merged.

## Remaining risks

- External users or automation may still call `./init.sh`; removing it outright would be a compatibility break.
- Duplicate bootstrap implementations would double maintenance burden and could duplicate expensive downloads and skill-sync work.
- Unreviewed references outside the inspected files could still mention the old path.
- External downloads and `npx -y skills add` remain supply-chain boundaries and should not gain additional trust assumptions during the move.

FILE_WRITTEN: .agents/plans/2026-08-16-setup-script-relocation-review-FINAL.md
