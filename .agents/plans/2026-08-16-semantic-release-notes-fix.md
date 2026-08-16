---
id: 2026-08-16-semantic-release-notes-fix
name: Restore semantic-release changelog entries and simplify release execution
kind: plan
status: done
implementation_status: verified
---

# Restore semantic-release changelog entries and simplify release execution

> **For agentic workers:** Implement this plan task-by-task. Keep the dependency fix and the behavior-preserving release-config simplification separately reviewable.

**Goal:** Make future semantic-release changelogs include parsed Conventional Commit entries instead of only version headings, while removing the no-op release command.

**Architecture:** Keep semantic-release as the existing release orchestrator. Align the installed Conventional Commits preset with the API shape exercised by `@semantic-release/release-notes-generator@14.1.0`, then leave build/sign/publish responsibilities in their current plugins and scripts. Do not change branch policy, release origins, signing behavior, or historical GitHub release records.

**Tech Stack:** Node.js/npm, semantic-release 25, `@semantic-release/release-notes-generator` 14.1.0, `conventional-changelog-conventionalcommits` 9.x, JSON release configuration, Gradle/Kotlin Android build.

**Spec:** Approved implementation approach in the 2026-08-16 conversation; repository evidence is the empty release notes in `CHANGELOG.md` and GitHub releases v1.0.1-v1.0.3.

## Global Constraints

- Preserve the existing `main` stable-release and `dev` prerelease branch configuration.
- Preserve the existing `@semantic-release/commit-analyzer` rules and Conventional Commit release semantics.
- Preserve APK preparation, signing, GitHub asset publication, manifest publication, and backmerge behavior.
- Do not rewrite historical GitHub release bodies or manually fabricate historical changelog entries.
- Do not expose or print repository tokens, signing keys, passwords, or other secret values.
- Keep the dependency compatible with `@semantic-release/release-notes-generator@14.1.0`; use the 9.x preset line verified by that plugin’s dependency test matrix.
- Treat `@semantic-release/exec`’s `publishCmd` as unnecessary because the GitHub plugin performs publication and APK preparation already occurs during `prepareCmd`.

---

## Files and Responsibilities

- Modify `package.json`: change only the `conventional-changelog-conventionalcommits` dev dependency from the incompatible 10.x range to the compatible 9.x range.
- Modify `package-lock.json`: regenerate the lockfile from the package change; do not hand-edit dependency resolution entries.
- Modify `.releaserc`: remove only the no-op `publishCmd`; keep `prepareCmd`, `successCmd`, assets, commit message, branch settings, and backmerge settings unchanged.
- Modify `docs/releasing.md`: document the preset compatibility constraint and use `npm ci --include=dev` for local release-tooling validation.
- Do not modify `CHANGELOG.md`, `app-release.json`, Android source, workflow triggers, release scripts, or GitHub release history.

## Execution Plan

### Task 1: Pin the compatible Conventional Commits preset

**Files:**
- Modify: `package.json`
- Modify: `package-lock.json`

**Interfaces:**
- Consumes: Existing `@semantic-release/release-notes-generator@14.1.0` configuration in `.releaserc`.
- Produces: An installed `conventional-changelog-conventionalcommits` 9.x preset that exposes the writer behavior expected by the release-notes generator.

- [x] **Step 1: Record the current failure before changing dependencies**

Run the already-reproduced generator check against the real `v1.0.2..v1.0.3` commit range. The current output is expected to contain the version heading but no `### Bug Fixes` section or fix subject.

- [x] **Step 2: Change the dependency through npm**

Run:

```bash
npm install --save-dev conventional-changelog-conventionalcommits@^9.1.0 --ignore-scripts --include=dev
```

Expected result: `package.json` requests the 9.x range and npm updates `package-lock.json` without changing unrelated direct dependencies.

- [x] **Step 3: Verify the resolved package versions**

Run:

```bash
node - <<'NODE'
const packageJson = require("./package.json");
const lockfile = require("./package-lock.json");
const requested = packageJson.devDependencies["conventional-changelog-conventionalcommits"];
const resolved = lockfile.packages["node_modules/conventional-changelog-conventionalcommits"].version;
if (!/^\\^9\\.1\\.0$/.test(requested)) throw new Error(`unexpected requested range: ${requested}`);
if (!/^9\\./.test(resolved)) throw new Error(`unexpected resolved version: ${resolved}`);
console.log({ requested, resolved });
NODE
```

Expected result: the requested range is `^9.1.0` and the resolved version begins with `9.`.

- [x] **Step 4: Re-run the release-notes generator against the real tag range**

Run a Node ESM probe that:

1. Reads commit subjects from `git log deb24f3..f319b00`.
2. Calls `generateNotes({ preset: "conventionalcommits" }, context)` from `@semantic-release/release-notes-generator`.
3. Uses `v1.0.2` and `v1.0.3` as the previous/current tags.
4. Fails unless the output contains `### Bug Fixes` and `reconcile optimistic mutations on failure`.

Expected result: the output retains the `## [1.0.3]` heading and includes visible fix entries. Documentation, style, chore, and refactor entries may remain hidden according to the preset’s default policy.

- [x] **Step 5: Commit the dependency fix separately**

Run:

```bash
git add package.json package-lock.json
git diff --cached --check
git commit -m "fix(release): restore semantic release notes"
```

The commit must contain only the dependency and lockfile changes.

### Task 2: Simplify the release execution configuration

**Files:**
- Modify: `.releaserc`
- Modify: `docs/releasing.md`

**Interfaces:**
- Consumes: The existing semantic-release plugin order and release scripts.
- Produces: The same build/sign/publish flow without the no-op `publishCmd`, plus documentation that prevents local verification from omitting dev dependencies.

- [x] **Step 1: Remove the no-op publish command**

In `.releaserc`, remove only this property:

```json
"publishCmd": "echo 'Build completed during prepare phase'",
```

Keep these commands and their order unchanged:

```json
"prepareCmd": "chmod +x .github/scripts/prepare-release.sh && .github/scripts/prepare-release.sh ${nextRelease.version}",
"successCmd": "chmod +x .github/scripts/publish-release-json.sh && .github/scripts/publish-release-json.sh ${nextRelease.version}"
```

This is a behavior-preserving simplification: the removed command only prints a message, while `@semantic-release/github` remains responsible for GitHub publication.

- [x] **Step 2: Document the dependency and local-install requirement**

Update `docs/releasing.md` so the release-process section states that the Conventional Commits preset must remain on the 9.x line while the release-notes generator is 14.1.0. Update the local verification command from:

```bash
npm ci
```

to:

```bash
npm ci --include=dev
```

Keep the existing `npx semantic-release --dry-run --no-ci` guidance, and state that a full dry-run requires CI-provided GitHub authentication while the local generator probe verifies changelog rendering without publishing.

- [x] **Step 3: Validate configuration syntax and shell references**

Run:

```bash
node -e 'JSON.parse(require("fs").readFileSync(".releaserc", "utf8")); console.log("semantic-release config valid")'
bash -n .github/scripts/*.sh scripts/setup.sh
git diff --check
```

Expected result: all commands succeed; no release script is modified.

- [x] **Step 4: Commit the simplification and documentation separately**

Run:

```bash
git add .releaserc docs/releasing.md
git diff --cached --check
git commit -m "refactor(release): simplify semantic release commands"
```

The commit must contain only the release-config simplification and its documentation.

### Task 3: Run the full verification and review gate

**Files:**
- Review only: `package.json`, `package-lock.json`, `.releaserc`, `docs/releasing.md`

**Interfaces:**
- Consumes: The two focused commits from Tasks 1 and 2.
- Produces: Compile/test evidence and a clean, reviewable release-tooling diff.

- [x] **Step 1: Reinstall from the lockfile with development dependencies**

Run:

```bash
npm ci --include=dev
```

Expected result: the lockfile installs successfully and the configured release plugins resolve locally. Do not run `npm audit fix`, which could introduce unrelated dependency changes.

- [x] **Step 2: Run the release-tooling regression probe**

Re-run the Task 1 generator probe and confirm that the generated notes contain the expected fix entry. Also run:

```bash
node -e 'JSON.parse(require("fs").readFileSync("app-release.json", "utf8")); console.log("release JSON valid")'
```

- [x] **Step 3: Run the Android verification gates**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:assembleDebug
```

Expected result: unit tests, Android test compilation, and the debug assembly complete successfully without changing release metadata.

- [x] **Step 4: Review the final diff and repository state**

Run:

```bash
git status --short --branch
git log --oneline -2
git diff HEAD~2..HEAD --stat
git diff HEAD~2..HEAD --check
git diff HEAD~2..HEAD -- package.json package-lock.json .releaserc docs/releasing.md
```

Confirm:

- only the four planned files changed;
- the dependency is 9.x;
- `.releaserc` no longer has `publishCmd`;
- existing release commands, branch policy, and plugin order are intact;
- no historical release artifact was rewritten;
- no secret-looking values were added in the diff.

- [x] **Step 5: Final completion check**

Report the two commit subjects, the generator regression result, the Android verification result, and any environment-only warnings without claiming a full authenticated semantic-release dry-run unless CI credentials were available.

## Verification Matrix

| Requirement | Evidence |
|---|---|
| Future release notes include relevant commits | Direct generator probe over `v1.0.2..v1.0.3` contains `### Bug Fixes` and a known fix subject |
| Compatible preset remains installed | `package.json` requests `^9.1.0`; lockfile resolves 9.x |
| No-op release command removed | `.releaserc` has no `publishCmd` and retains prepare/success commands |
| Release documentation is accurate | `docs/releasing.md` documents preset compatibility and `npm ci --include=dev` |
| Android behavior remains intact | Gradle unit test, Android test compilation, and debug assembly pass |
| Diff is focused and safe | `git diff --check`, final diff review, and repository status inspection pass |

## Implementation record

- `524d96f fix(release): restore semantic release notes` pins
  `conventional-changelog-conventionalcommits` to `^9.1.0` and refreshes the
  lockfile.
- `0e9169a refactor(release): simplify semantic release commands` removes only
  the no-op `publishCmd` and documents the release-tooling compatibility and
  verification boundary.
- The real `v1.0.2..v1.0.3` generator probe now reports the `### Bug Fixes`
  section and the `reconcile optimistic mutations on failure` entry.
- `source .bin/env.sh && ./gradlew :app:testDebugUnitTest
  :app:compileDebugAndroidTestKotlin :app:assembleDebug` completed successfully.
- Final review confirmed the combined diff is limited to the four planned
  implementation files. npm emitted the existing Node engine warning for
  `@semantic-release/git@11.0.1`; no `npm audit fix` was run.

FILE_WRITTEN: .agents/plans/2026-08-16-semantic-release-notes-fix.md