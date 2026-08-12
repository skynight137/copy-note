# Copy Note Template Alignment Implementation Plan

**Status:** Implemented; automated verification complete

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the remaining Base App template identity with accurate Copy Note documentation and release metadata while preserving the current repository's maintainable Gradle and GitHub automation structure.

**Architecture:** Keep the existing current-template build system, version catalog, semantic-release plugins, CI workflows, and `.github` directory. Update project-facing documentation and every runtime/release-facing name or URL that still identifies the project as Base App. Do not change the already-migrated Copy Note domain implementation or its tests.

**Tech Stack:** Android/Kotlin, Gradle Kotlin DSL, Jetpack Compose, semantic-release, GitHub Actions, Markdown, YAML, JSON, shell scripts.

## Global Constraints

- Preserve the current `.github` directory and workflow architecture; update its project-specific references in place instead of replacing it with `/tmp/copy-note/.github`.
- Keep the Android package and application ID as `com.copynote.app`.
- Keep the current template's version catalog and Gradle conventions.
- Keep release signing credentials, tokens, and private URLs out of source files.
- Use `CopyNote` as the Gradle project/archive identity and `Copy Note` as the human-facing app name.
- Keep historical release entries intact while correcting repository links to `skynight137/app-note`.
- Do not modify the Copy Note domain source files unless verification proves a documentation/configuration change requires it.

---

### Task 1: Replace project-facing Base App documentation

**Files:**
- Modify: `README.md`
- Modify: `docs/README.md`
- Modify: `docs/releasing.md`
- Modify: `CONTRIBUTING.md`
- Modify: `SECURITY.md`
- Modify: `NOTICE`
- Modify: `CHANGELOG.md` (repository links only; preserve release entries and dates)

**Interfaces:**
- Consumes: Copy Note behavior and release rules already implemented in `app/src/main/java/com/copynote/app/` and the current `.github` release scripts.
- Produces: Documentation that describes Copy Note as an offline account-list app and gives commands that work with the current template infrastructure.

- [x] **Step 1: Rewrite the root README around Copy Note**

Document the actual app capabilities: app-private local persistence, search/list management, pinning, one-tap copy, password reveal, YAML/CSV import, and YAML/CSV export. Keep the current toolchain build command and link to the release/contribution docs.

- [x] **Step 2: Update the documentation index and release guide**

Remove references to the deleted `com.example.baseapp.update` implementation and template adaptation instructions. Document the actual Copy Note release flow, current semantic-release dry run, debug build, release-signing requirements, generated `app-release.json`, and the current `CopyNote-<version>.apk` artifact naming.

- [x] **Step 3: Update contribution, security, and notice identity**

Replace Base App wording with Copy Note. Point repository-specific security links at `https://github.com/skynight137/app-note/security/advisories/new` and replace the placeholder origin URL in `NOTICE` with the repository identity without adding credentials.

- [x] **Step 4: Correct changelog repository links without rewriting history**

Replace only `skynight137/base-app` links in existing release headings with `skynight137/app-note`; preserve all version headings, dates, and release content.

- [x] **Step 5: Review the documentation diff**

Run:

```bash
git diff --check
rg -n 'Base App|base-app|baseapp|com\.example\.baseapp|OWNER/REPOSITORY' \
  README.md docs CONTRIBUTING.md SECURITY.md NOTICE CHANGELOG.md
```

Expected: `git diff --check` exits successfully, and the search returns no remaining template or placeholder references in the targeted docs.

- [x] **Step 6: Commit the documentation unit**

```bash
git add README.md docs CONTRIBUTING.md SECURITY.md NOTICE CHANGELOG.md
git commit -m "docs: align project documentation with Copy Note"
```

---

### Task 2: Align build, release, and repository metadata

**Files:**
- Modify: `settings.gradle.kts`
- Modify: `package.json`
- Modify: `package-lock.json`
- Modify: `.releaserc`
- Modify: `app-release.json`
- Modify: `.github/workflows/release.yml`
- Modify: `.github/ISSUE_TEMPLATE/bug_report.yml`
- Modify: `.github/ISSUE_TEMPLATE/feature_request.yml`
- Modify: `.github/scripts/test-github-repository.sh`
- Modify: `app/src/main/res/values/themes.xml` or delete it if it is unused after review

**Interfaces:**
- Consumes: The current `.github` release workflow, `.github/scripts/prepare-release.sh`, `.github/scripts/publish-release-json.sh`, and `app/build.gradle.kts` archive naming.
- Produces: A coherent Copy Note project identity where generated artifacts, release assets, repository tests, and metadata agree.

- [x] **Step 1: Set the Gradle project identity**

Change `rootProject.name` from `base-app` to `CopyNote`. Keep `app/build.gradle.kts`'s `namespace` and `applicationId` as `com.copynote.app`. Confirm `base.archivesName.set(rootProject.name)` continues to produce `CopyNote-<version>.apk`.

- [x] **Step 2: Rename release tooling metadata**

Change the npm package name to a private Copy Note release-tooling name, regenerate only the lockfile root metadata using `npm install --package-lock-only --ignore-scripts`, and keep all semantic-release dependencies unchanged.

- [x] **Step 3: Update semantic-release and generated manifest asset paths**

Change `.releaserc`'s GitHub asset glob to `app/build/outputs/apk/release/CopyNote-*.apk*`. Update `app-release.json`'s example/current URLs to the `app-note` repository and `CopyNote-<version>.apk` naming while preserving its schema.

- [x] **Step 4: Update preserved `.github` references in place**

Keep all workflows/scripts and their permissions/triggers intact. Update only hardcoded Base App names, repository fixtures, attestation subject text, and release APK globs so the existing automation targets Copy Note and `skynight137/app-note`.

- [x] **Step 5: Remove the unused Base App theme resource**

Confirm the manifest no longer references `Theme.BaseApp`. Delete `app/src/main/res/values/themes.xml` if no source references it; do not remove launcher resources unless they are proven unused and unrelated to the requested identity migration.

- [x] **Step 6: Validate metadata and shell syntax**

Run:

```bash
node -e "const p=require('./package.json'); if (p.name !== 'copy-note-release-tooling') process.exit(1); console.log(p.name)"
node -e "JSON.parse(require('fs').readFileSync('app-release.json','utf8')); JSON.parse(require('fs').readFileSync('.releaserc','utf8')); console.log('metadata valid')"
bash -n init.sh .github/scripts/*.sh
rg -n 'Base App|base-app|baseapp|com\.example\.baseapp|skynight137/base-app|OWNER/REPOSITORY' \
  --hidden --glob '!/.git/**' --glob '!/.gradle/**' --glob '!/.bin/**' --glob '!/app/build/**' .
```

Expected: metadata and shell syntax commands exit successfully, and the final search reports no stale identity or placeholder references outside intentionally historical text explicitly documented in the plan.

- [x] **Step 7: Commit the metadata unit**

```bash
git add settings.gradle.kts package.json package-lock.json .releaserc app-release.json .github app/src/main/res/values/themes.xml
git commit -m "chore: align release metadata with Copy Note"
```

---

### Task 3: Run the complete verification gate

**Files:**
- Test: `app/src/test/java/com/copynote/app/**/*.kt`
- Verify: all files changed by Tasks 1–2

**Interfaces:**
- Consumes: The two committed migration units.
- Produces: Fresh evidence that the app compiles, tests pass, formatting is valid, and the worktree is clean.

- [x] **Step 1: Run formatting and compile checks**

```bash
source .bin/env.sh 2>/dev/null || true
./gradlew :app:testDebugUnitTest :app:assembleDebug --no-daemon --stacktrace
```

Expected: exit code 0, all unit tests pass, and a debug APK is assembled.

- [x] **Step 2: Validate the final diff**

```bash
git diff HEAD~2..HEAD --check
git status --short --branch
git diff HEAD~2..HEAD -- .github
```

Expected: no whitespace errors, no uncommitted changes, and `.github` changes are limited to identity/path updates without workflow deletion or replacement.

- [x] **Step 3: Record the final result**

Report the two commit hashes, verification commands and results, and whether `dev` is pushed. Do not claim a push unless the branch actually moves upstream.

---

## Completion Evidence

- Project-facing documentation and release metadata already describe Copy Note,
  `com.copynote.app`, `CopyNote-<version>.apk`, and `skynight137/app-note`.
- Crowdin's remaining `/BaseApp/strings.xml` destination was updated to
  `/CopyNote/strings.xml`.
- `CHANGELOG.md` and `app/src/main/res/values/themes.xml` are absent from the
  current tree, so their planned updates/removal were not applicable.
- Metadata parsing, shell syntax, and the live identity scan passed on August
  12, 2026.

## Self-Review

- **Spec coverage:** Root docs, supporting docs, legal/project metadata, release configuration, generated manifest links, package metadata, preserved `.github` references, stale theme resource, compile/test, diff, and commit status are covered.
- **Placeholder scan:** The plan contains concrete file paths, commands, expected outcomes, and commit messages; no `TBD`, `TODO`, or unspecified “add validation” steps remain.
- **Scope check:** The plan does not alter Copy Note domain behavior or replace the current template infrastructure; it only aligns identity and documentation surfaces.