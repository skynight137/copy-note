---
id: 2026-08-16-setup-script-relocation-review-03-readability
name: setup-script-relocation-review — Review relocation readability and simplicity
kind: plan
status: done
---

## Scope
Reviewed the relocation-facing documentation and references for readability, naming clarity, discoverability, duplicated instructions, stale wording, and unnecessary indirection. Compared the setup-script conventions against `scripts/generate-keystore.sh` and checked the repository references that still mention the old bootstrap location.

## Evidence
- `scripts/setup.sh` does not exist yet, so any relocated bootstrap instructions are currently undiscoverable from the repository tree.
- `replit.md` still links to `[[init.sh]]` in the skill-bootstrap section, which preserves the old name in the primary project context.
- `README.md` and `docs/releasing.md` already point at `./scripts/generate-keystore.sh`, so the keystore convention is clear and direct; the new setup script should follow the same explicit `scripts/...` naming pattern.
- `init.sh` still prints `./scripts/generate-keystore.sh` in its generated summary, which is consistent with the keystore script but will look stale if the bootstrap entrypoint is renamed without updating this text.
- `docs/releasing.md` still validates shell syntax with `bash -n init.sh .github/scripts/*.sh`, which is a stale filename reference if the bootstrap script has been moved.

## Conclusions
- **FYI:** The repository still contains old bootstrap naming in user-facing docs and generated guidance, so discoverability will be uneven after relocation unless the references are updated together.
- **Optional:** Align the setup-script name with the repository’s existing convention by using a direct `scripts/setup.sh` reference everywhere, similar to `scripts/generate-keystore.sh`, rather than introducing aliases or indirection.
- **Nit:** If the relocated script is intended to be the new bootstrap entrypoint, update the prose around it so “setup”, “bootstrap”, and “init” are used consistently; currently the terminology is mixed enough to slow down first-time readers.
- **Nit:** Keep the generated shell-summary text in `init.sh` synchronized with the moved bootstrap path to avoid a stale-looking help section.

## Verification
- Read the canonical context files (`replit.md`, `README.md`, `docs/releasing.md`, `.replit`) and the existing keystore helper (`scripts/generate-keystore.sh`).
- Searched the repository for `init.sh`, `scripts/setup.sh`, and `generate-keystore.sh` references.
- Confirmed `scripts/setup.sh` is absent in the current tree, so this review is based on the relocation references rather than the new file contents.

## Remaining risks
- I could not inspect the relocated setup script itself because it is not present in the repository snapshot.
- Any new text inside `scripts/setup.sh` may still need a follow-up pass for naming consistency once the file exists.

FILE_WRITTEN: .agents/plans/2026-08-16-setup-script-relocation-review-03-readability.md
