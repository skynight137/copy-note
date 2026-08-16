---
id: 2026-08-16-release-review-axes-03-readability
name: release-review-axes — Review readability and simplicity
kind: plan
status: done
---

# Scope

Reviewed the release-facing files only: `CHANGELOG.md`, `app-release.json`, `app/release-trigger`, `app/gradle.properties`, `.releaserc`, `docs/releasing.md`, `.github/workflows/release.yml`, `.github/scripts/prepare-release.sh`, and `.github/scripts/publish-release-json.sh`. No source code or release configuration was edited.

# Evidence

## Easy release consistency check

- `CHANGELOG.md` and `app/gradle.properties` are version-aligned at `1.0.2`, while `app-release.json` also reports `version: 1.0.2` and URLs for `CopyNote-1.0.2.apk`.
- `app/release-trigger` is only a timestamp marker with a note telling maintainers to modify it when an out-of-tree change needs a release; it does not participate in release logic directly.
- `.releaserc` routes release work through two shell scripts, which means readability depends on those scripts staying simple and explicit.

## Readability and simplicity review

### `.github/scripts/prepare-release.sh`

- The script is straightforward overall: it computes names, updates `app/gradle.properties`, builds the APK, renames the artifact, computes metadata, updates `app-release.json`, and signs the APK.
- The line `echo "Updated ${RELEASE_JSON:-app-release.json} for ${REPOSITORY} v${VERSION}"` is misleading because `RELEASE_JSON` is never set in this script. The fallback always resolves to `app-release.json`, so the parameter expansion adds noise without value.
- `ROOT_PROJECT_NAME` is extracted with a `sed`/`head` pipeline from `settings.gradle.kts`. This works, but it is more brittle and harder to read than a single purpose-built source of truth or a small helper that already knows the root project name.
- The `APK_SOURCE` lookup uses `find ... | head -1` after building. Because the release output directory should contain one matching APK, this is acceptable, but the control flow is slightly indirect for a single expected artifact.

### `.github/scripts/publish-release-json.sh`

- `read_field()` embeds JSON keys directly into a Node command string. The helper is compact, but the shell-to-Node string interpolation is harder to read than a small here-document or a reusable Node snippet with explicit arguments.
- `wait_for_asset()` is readable, but the duplicated `APK_ATTEMPTS` and `SIGNATURE_ATTEMPTS` constants are only differentiated by count. The naming is clear enough; no cleanup needed beyond maybe a short comment about why signature polling is shorter.
- The fallback `BRANCH="${GITHUB_REF_NAME:-$(git rev-parse --abbrev-ref HEAD)}"` is concise, but the branch derivation is a little dense for a script whose job is otherwise simple.

### `.github/workflows/release.yml`

- The workflow is mostly linear and easy to follow.
- The `Import GPG key` and `Verify release signing configuration` steps overlap somewhat: the first imports and verifies the key fingerprint, while the second separately checks env presence. This is not wrong, but it splits one concept across two steps and makes the release preflight feel more verbose than necessary.
- `subject-name: 'Copy Note ${{ steps.release.outputs.new_release_git_tag }}'` is clear, but the artifact path `app/build/outputs/apk/release/CopyNote-*.apk` is broad. The wildcard is functional, though not especially precise.

### `docs/releasing.md`

- The document is comprehensive, but it mixes policy, operational commands, artifact size notes, and manifest format in one long page. That makes it harder to scan than it needs to be for a release checklist.
- The `Release manifest` section includes a full JSON example with values that are clearly illustrative, yet the prose around it does not explicitly label the example as sample data. This is easy to misread during quick review.
- The `APK size and reduction options` section is detailed and helpful, but it is longer than the rest of the release instructions and can bury the actual release steps.
- The local verification commands are useful, but the same section combines validation, dry-run planning, and throwaway-test cleanup in a way that makes the sequence feel denser than necessary.

### `.releaserc`

- The semantic-release configuration is compact, but the `@semantic-release/exec` block packs three different shell hooks into one array entry. That is standard for semantic-release, though not especially self-explanatory to a casual reader.
- The release rule `{ "type": "build", "scope": "Needs bump", "release": "patch" }` is terse without explanation. It is clear to someone already familiar with the repo, but not very discoverable.

# Conclusions by axis

## Readability

Required findings:
- `prepare-release.sh` contains a misleading `${RELEASE_JSON:-app-release.json}` expansion in its success message. It implies a configurable variable that does not exist, which adds avoidable noise.
- `docs/releasing.md` is structurally correct but too dense: it combines release policy, secret setup, artifact-size analysis, manifest specification, and verification in one document, which makes the release path harder to scan quickly.

Optional suggestions:
- Replace the `ROOT_PROJECT_NAME` `sed`/`head` extraction with a clearer source of truth or a small helper to reduce brittleness.
- Consider making the manifest example explicitly marked as sample data so readers do not mistake it for a live release artifact.
- Split the release guide into a short checklist plus deeper reference sections if the document keeps growing.

## Simplicity

Required findings:
- The workflow and scripts are functionally simple, but `release.yml` duplicates GPG configuration checks across two steps, which makes the preflight path longer than necessary.
- `publish-release-json.sh` uses compact shell-to-Node interpolation for JSON field reads; it works, but it is more complex to parse than a more explicit helper would be.

Optional suggestions:
- Keep the artifact polling and signing logic as-is, but add short comments where the control flow is intentionally indirect.
- Prefer explicit helper variables over fallback expansions that do not materially change behavior.

## Architecture

FYI:
- The release layout is coherent: semantic-release drives versioning, the prepare script builds and signs the APK, and the publish script waits for assets before publishing the manifest.
- No architectural dead ends or no-op release artifacts were found in the reviewed files.

## Security

FYI:
- The same-origin release boundary remains documented elsewhere and is not weakened by the readability issues above.
- The review did not identify any release-script names, comments, or control flow that would obviously encourage unsafe transport behavior.

## Performance

FYI:
- No performance concern is introduced by the readability issues found here.
- The release docs and scripts do not show any unnecessary runtime work beyond the expected build, sign, and publish flow.

# Verification

Checked the current file contents directly for:
- version alignment in `CHANGELOG.md`, `app/gradle.properties`, and `app-release.json`
- control flow and helper naming in `.github/scripts/prepare-release.sh` and `.github/scripts/publish-release-json.sh`
- release-step structure in `.github/workflows/release.yml`
- document density and section layout in `docs/releasing.md`
- release-rule clarity in `.releaserc`

# Remaining risks

- The review is text-based and did not execute the release workflow, so any hidden shell portability issues remain out of scope.
- `docs/releasing.md` may be intentionally comprehensive; the density finding is about readability, not correctness.

FILE_WRITTEN: .agents/plans/2026-08-16-release-review-axes-03-readability.md
