---
id: 2026-08-16-release-review-axes-01-release-consistency
name: release-review-axes — Audit changelog and release artifact consistency
kind: plan
status: done
---

# Scope

Audited the release surface only: `CHANGELOG.md`, `app-release.json`, `app/release-trigger`, `app/gradle.properties`, `docs/releasing.md`, `.releaserc`, `.github/workflows/release.yml`, `.github/scripts/prepare-release.sh`, and `.github/scripts/publish-release-json.sh`. No application source, changelog, release artifact, or release configuration was edited.

# Evidence

## Easy release consistency check

- Current manifest version: `app-release.json` reports `"version": "1.0.2"` and the download URLs point to `v1.0.2/CopyNote-1.0.2.apk` and `.apk.asc`.
- Current Gradle release version: `app/gradle.properties` reports `version = 1.0.2`.
- Changelog head: `CHANGELOG.md` begins with `## [1.0.2](https://github.com/skynight137/copy-note/compare/v1.0.1...v1.0.2) (2026-08-16)`.
- Release trigger file: `app/release-trigger` contains a timestamp (`Current unix timestamp: 1774205688`) rather than release metadata; it is only a bump signal.
- Semantic-release config: `.releaserc` targets `main` and prerelease `dev`, and both release scripts are wired in `@semantic-release/exec` and `@semantic-release/github`.

## Release history and lineage

- `git log --oneline` shows the release sequence `3b515dc chore: Release v1.0.0`, `89fd3ee chore: Release v1.0.1`, `deb24f3 chore: Release v1.0.2`, and `63ff07c chore: Publish release v1.0.2`.
- `git show` confirms `app/gradle.properties` changed from `1.0.1` at `89fd3ee` to `1.0.2` at `deb24f3`.
- `git show` confirms `app-release.json` was updated at `63ff07c` to the current `1.0.2` URLs, digest, size, and timestamp.
- `git show` confirms `CHANGELOG.md` already contains the `1.0.2` and `1.0.1` headings with no bullet entries under either section.

## Manifest shape and trustworthiness

Current `app-release.json` fields:
- `created_at`: `2026-08-16T08:49:18.401Z`
- `description`: `Copy Note 1.0.0 release.`
- `download_url`: `https://github.com/skynight137/copy-note/releases/download/v1.0.2/CopyNote-1.0.2.apk`
- `signature_download_url`: `https://github.com/skynight137/copy-note/releases/download/v1.0.2/CopyNote-1.0.2.apk.asc`
- `sha256`: `d5880c5cffedb09549eac937e3337331483668d0a3ea353cb366d0380130ac80`
- `size_bytes`: `9095647`
- `version`: `1.0.2`

The digest shape is trustworthy locally: the value is a 64-character lowercase hex SHA-256 and matches the regex required by `docs/releasing.md` and `publish-release-json.sh`. The URLs are syntactically consistent with the version and filename. The timestamp and file size are present, but the actual artifact bytes are not locally validated here, so those values remain unverifiable without fetching or rebuilding the APK.

# Conclusions by review axis

## 1) Correctness

Required finding:
- `app-release.json` has a stale description. The manifest says `"Copy Note 1.0.0 release."` while the manifest version is `1.0.2`. That is inconsistent with the release version and should be corrected at the next safe metadata refresh.

Required finding:
- `CHANGELOG.md` contains empty sections for `1.0.2` and `1.0.1`. This is not a syntax error, but it means the changelog is release-correct only at the heading level and does not currently describe the actual changes. Because the repo history shows the release commits, the entries are structurally present but content-empty.

Optional suggestion:
- Add a release-note content check or a minimum-body check in the release process if empty semantic-release notes are not intentional.

## 2) Readability

Required finding:
- The manifest description is misleading and makes the release artifact harder to understand during review because it refers to the wrong version.

Optional suggestion:
- Keep `CHANGELOG.md` headings and notes synchronized with the release commit messages, or add a release note template that discourages empty sections.

## 3) Architecture

Required finding:
- The current release architecture is internally consistent: semantic-release updates `CHANGELOG.md` and `app/gradle.properties`, `prepare-release.sh` rewrites `app-release.json`, and `publish-release-json.sh` republishes the manifest after the APK appears. The workflow and scripts agree on the same release filename pattern (`CopyNote-<version>.apk`) and SHA-256 shape.

Optional suggestion:
- If the manifest is intended to be generated only from release data, consider deriving the `description` from the release notes or making it explicitly optional in the publishing script to avoid stale text carrying forward.

## 4) Security

Required finding:
- The same-origin transport invariant is documented in `.agents/memory/update-release-origin.md` and reinforced in `docs/releasing.md`. Release metadata must keep manifest and download origins aligned. The current manifest URLs satisfy that same-origin pattern locally because both URLs are GitHub release assets under the same `github.com/skynight137/copy-note` origin.

Required finding:
- The manifest’s description is not security-sensitive by itself, but it is stale metadata and therefore not fully trustworthy.

Optional suggestion:
- Add a local validation step that checks the manifest URLs and release asset origin before publishing.

## 5) Performance

Required finding:
- No performance regression is visible in the audited release files. `docs/releasing.md` still documents the universal APK size and confirms the release build uses R8 and resource shrinking.

Optional suggestion:
- Keep the existing size reporting in the manifest, but validate it against the produced APK before publish if release automation ever changes.

# Verification summary

Trustworthy locally:
- `version` alignment across `CHANGELOG.md`, `app/gradle.properties`, and `app-release.json`.
- URL filename/version alignment in `app-release.json`.
- SHA-256 shape in `app-release.json`.
- Release workflow and script wiring in `.releaserc` and `.github/workflows/release.yml`.
- Release history in git for versions `1.0.0`, `1.0.1`, and `1.0.2`.

Stale or unverifiable locally:
- `app-release.json.description` is stale (`1.0.0` text on a `1.0.2` manifest).
- `size_bytes` and `created_at` are present but not independently re-measured here against the built APK.
- `CHANGELOG.md` sections are empty, so the descriptive content for those releases is missing even though the headings exist.

# Smallest safe follow-up actions

1. Refresh only `app-release.json.description` to match the current release version when the next release metadata update is allowed.
2. Populate the empty changelog sections with actual release notes, or confirm that empty sections are intentional for this repo’s release policy.
3. Add a release validation step that rejects stale manifest descriptions and optionally warns on empty changelog sections.
4. Keep the existing same-origin release boundary unchanged unless the updater and documentation are updated together.

FILE_WRITTEN: .agents/plans/2026-08-16-release-review-axes-01-release-consistency.md
