---
id: 2026-08-16-setup-script-relocation-review-05-security
name: setup-script-relocation-review — Review relocation security
kind: plan
status: done
---

# Security review: setup script relocation

## Scope
Reviewed the bootstrap relocation path from `init.sh` to `scripts/setup.sh` for:
- unsafe path handling
- shell injection
- untrusted downloads / tooling installation
- credential exposure
- unsafe permissions
- symlink / working-directory assumptions
- accidental secret logging

Also checked the repository references that still point at the old bootstrap entrypoint.

## Evidence reviewed
- `init.sh`
- `.replit`
- `replit.md`
- `docs/releasing.md`
- `README.md` and `SECURITY.md` for surrounding guidance
- `.github/scripts/prepare-release.sh`
- repository-wide references to `init.sh`, `scripts/setup.sh`, and bootstrap-related commands

## Conclusions

### Critical / Required findings
No critical security issue was identified from the relocation references themselves, but the relocation must preserve the existing path-root behavior exactly. The current bootstrap script uses `BASH_SOURCE[0]` to derive `WORKSPACE`, so a moved script will only remain safe if it continues to anchor all writes and reads to the repository root rather than to `scripts/`.

### Controls already present
- `init.sh` runs with `set -euo pipefail`.
- Repository-relative paths are derived from `BASH_SOURCE[0]`, avoiding dependence on the caller’s current directory.
- Setup writes are confined to repository-owned locations (`.bin/`, `.gradle/`, `.agents/skills/`, and `local.properties`) rather than arbitrary paths.
- Temporary skill-install state is created with `mktemp -d` and cleaned up with a `trap`.
- The release tooling uses explicit validation for repository names and release metadata, which reduces shell-injection risk in the adjacent scripts.
- Secret-handling guidance in `docs/releasing.md` explicitly warns against committing credentials and recommends temporary files / GitHub secrets instead of printing key material.

### Security observations about the relocation
- `.replit` still invokes `bash init.sh`, so the run workflow will continue to call the old path until updated; that is primarily a correctness issue, but leaving both entrypoints in circulation can create security drift if one copy is hardened and the other is not.
- `replit.md` still references `[[init.sh]]`, which can steer users toward the old location and undermine a single canonical bootstrap path.
- `docs/releasing.md` still validates `init.sh` in its shell-syntax check; stale verification can hide security regressions in the relocated script.
- The bootstrap script downloads external tooling (`wget`/`curl`, Adoptium JDK, Android command-line tools, `npx -y skills add`). These are trust boundaries and should be treated as untrusted input sources during relocation. The current script does not visibly pin checksums for the JDK archive or the Android command-line tools ZIP.
- The repository uses `sed -i` and `rsync --delete` in bootstrap-related flows. Those are acceptable only because the destination paths are repository-scoped and derived from controlled variables; if the relocation changes root resolution, the same operations could become unsafe.

## Verification
- Confirmed the repository still contains `init.sh` and does not yet contain `scripts/setup.sh` in this snapshot.
- Confirmed the current run workflow in `.replit` is `bash init.sh`.
- Confirmed the documentation references still mention `init.sh` for skill bootstrap and shell syntax checks.
- Confirmed the bootstrap script derives its working root from `BASH_SOURCE[0]`, which is the key control that must survive relocation.

## Remaining risks
- External downloads remain an untrusted boundary until the relocated script adds integrity checks or equivalent controls for downloaded archives.
- `npx -y skills add` executes tooling fetched at install time; that supply chain boundary remains sensitive and should be reviewed whenever the bootstrap path changes.
- If `scripts/setup.sh` is added without keeping the same root-anchoring logic, the script could write outside the intended repo locations or fail in ways that expose partial state.
- Because the relocation is not yet present in this snapshot, I could not inspect the new file directly; a follow-up review is required once `scripts/setup.sh` exists.

## Recommended durable plan
1. Keep the relocated script root-anchored to the repository with the same `BASH_SOURCE[0]`-based logic or an equivalent, safe repository-root derivation.
2. Ensure only one canonical bootstrap path remains in run/workflow/docs references to avoid split trust paths.
3. Treat the downloaded JDK, Android tooling, and `npx`-installed skills as untrusted boundaries and validate any new integrity or permission controls in the relocated script.
4. Re-run this security review against the actual `scripts/setup.sh` implementation once it is present.

FILE_WRITTEN: .agents/plans/2026-08-16-setup-script-relocation-review-05-security.md
