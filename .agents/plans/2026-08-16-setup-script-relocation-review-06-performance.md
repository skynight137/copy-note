---
id: 2026-08-16-setup-script-relocation-review-06-performance
name: setup-script-relocation-review — Review relocation performance
kind: plan
status: done
---

# Setup script relocation review — performance

## Scope

Reviewed the bootstrap relocation from `init.sh` to `scripts/setup.sh` for
performance risks only: repeated downloads, unbounded work, cache reuse, large
filesystem scans, unnecessary skill synchronization, and workflow startup cost.
I did not edit files, run workflows, access secrets, or inspect release
metadata.

## Evidence

### Existing startup costs in the bootstrap path

- `init.sh` always performs `install_skills` during preflight (`init.sh:162`).
- `install_skills` requires `npx`, `rsync`, and `rg`, creates a temp stage, and
  loops over seven external repositories (`init.sh:19-27`, `init.sh:102-114`).
- Each repository install shells out to `npx -y skills add ... --copy`, then
  synchronizes the staged tree into `.agents/skills/$owner` with
  `rsync -a --delete` (`init.sh:66-87`).
- The skill sync path also runs `assert_non_empty_tree`, which uses
  `find "$root" -type f -print -quit` to prove content exists. That is bounded
  to one filesystem traversal per checked tree, but it still adds a full-tree
  scan whenever the tree is not obviously empty (`init.sh:44-50`, `init.sh:79-85`,
  `init.sh:89-99`).
- The script then downloads Android command-line tools and a JDK unless they are
  already present (`init.sh:175-227`). Those checks are cache-aware because they
  skip when the destination binaries already exist (`init.sh:178-194`,
  `init.sh:199-227`).

### Existing cache reuse

- Android tool downloads are already guarded by existence checks on
  `$SDK/cmdline-tools/bin/sdkmanager` and `$JAVA_HOME_DIR/bin/java`
  (`init.sh:178-194`, `init.sh:199-227`).
- Gradle cache reuse is preserved by writing `GRADLE_USER_HOME="$WORKSPACE/.gradle"`
  into the generated env file (`init.sh:14`, `init.sh:270-276`).
- The skill installation path does not have an equivalent reuse gate: it always
  reinstalls and resynchronizes the listed repositories on every bootstrap run
  (`init.sh:102-114`).

### Relocation-specific evidence

- The repository still contains `init.sh` and no `scripts/setup.sh` in this
  snapshot, so there is no direct evidence of a relocated implementation adding
  new work yet.
- `.replit` still launches `bash init.sh` (`.replit:22-29`), so the current run
  workflow startup cost is the existing bootstrap cost, not a new relocation
  regression.
- `replit.md` and `docs/releasing.md` still reference `init.sh`
  (`replit.md:18-22`, `docs/releasing.md:245-257`), but those are documentation
  references and do not change runtime performance.

## Conclusions

1. The current bootstrap is already expensive because it always performs skill
   synchronization before any Android or Gradle work. That cost exists today and
   is independent of the script name.
2. The relocation itself introduces no demonstrated performance regression in
   this snapshot because there is no `scripts/setup.sh` implementation to show
   added work, repeated downloads, or broader scans.
3. The main performance risk during relocation is accidental duplication: if
   `init.sh` is kept as a wrapper and `scripts/setup.sh` also performs the full
   bootstrap, repeated downloads and `npx -y skills add` calls could double the
   startup cost. No evidence of that duplication exists yet, but it is the
   scenario to guard against.
4. Cache reuse is acceptable for the Android SDK and JDK downloads because both
   are existence-checked, but the skill-install path remains unbounded across
   runs and is the dominant startup cost.

## Verification

- Searched the repository for `init.sh`, `scripts/setup.sh`, bootstrap-related
  commands, and skill-sync operations.
- Read the canonical context files requested for this task:
  `replit.md`, `README.md`, `docs/releasing.md`, and `.replit`.
- Read the active bootstrap script `init.sh` and confirmed its download and sync
  behavior from the source.
- Confirmed there is no `scripts/setup.sh` file in the current tree.

## Remaining risks

- If implementation later adds `scripts/setup.sh` while leaving `init.sh` as a
  second executable bootstrap path, the repository could pay the full bootstrap
  cost twice in maintenance and potentially in workflow configuration.
- The largest existing cost remains `npx -y skills add` plus the rsync-based
  resynchronization of all external skill repositories; if relocation changes
  that path without adding a reuse gate, startup time can regress materially.
- The current script already scans trees with `find` during content assertions.
  Any additional relocation-time validation should avoid expanding that work into
  broader repository-wide scans.

FILE_WRITTEN: .agents/plans/2026-08-16-setup-script-relocation-review-06-performance.md