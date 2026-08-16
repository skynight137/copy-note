---
id: 2026-08-16-release-review-axes-02-correctness
name: release-review-axes — Review correctness
kind: plan
status: done
---

# Scope

Reviewed the release surface from commits 3b515dc through 63ff07c, starting from the existing release-consistency result and focusing only on behavioral correctness. I inspected the release metadata, release scripts, workflow, Gradle release wiring, update implementation, and update tests. No source or release metadata was edited.

# Evidence reviewed

- `CHANGELOG.md`
- `app-release.json`
- `app/gradle.properties`
- `.releaserc`
- `.github/workflows/release.yml`
- `.github/scripts/prepare-release.sh`
- `.github/scripts/publish-release-json.sh`
- `app/build.gradle.kts`
- `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt`
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`
- supporting guidance in `docs/releasing.md` and `.agents/memory/update-release-origin.md`

# Findings

## Required — high severity: release metadata is internally inconsistent across the current release surface

The release commit pair leaves the repository in a state where the release artifact metadata, changelog, and application version disagree about what was published:

- `CHANGELOG.md:1-4` advertises `1.0.2` and `1.0.1` as releases.
- `app/gradle.properties:1` sets the app version to `1.0.2`.
- `app-release.json:2-8` reports `version: "1.0.2"`, but its human description still says `Copy Note 1.0.0 release.` and its URLs point at the `v1.0.2` artifact.

This is correctness-impacting because the release scripts and updater use these fields as the source of truth for user-visible update selection and artifact retrieval. The current state can mislead update UI, release notes, and any downstream automation that trusts the manifest description or changelog to match the announced version. The inconsistency is visible without having to infer any missing tag objects.

Structural remedy: make the release pipeline derive `CHANGELOG.md`, `app/gradle.properties`, and `app-release.json` from one authoritative version source in the same release step, and add a test or validation gate that rejects a manifest whose description/version pair does not match the actual released version.

## Required — high severity: release artifact naming can silently select the wrong APK when multiple release APKs exist

`prepare-release.sh` renames the first file matching `app/build/outputs/apk/release/*-release.apk` that is not already the target name:

- `.github/scripts/prepare-release.sh:31-39`

The selector is `find ... | head -1`, which is order-dependent and does not verify that the chosen APK is the freshly built universal release artifact. If Gradle ever leaves behind more than one release APK in that directory, the script can rename the wrong file, causing the published release asset, the generated digest, and `app-release.json` to describe an artifact that was not actually produced by the current build.

This is especially risky because the release workflow later uploads `CopyNote-*.apk` as a broad wildcard, so an incorrectly selected file can propagate all the way to GitHub release assets.

Structural remedy: have the build emit the expected file name directly or assert exactly one matching APK before renaming, and fail the release if there are zero or multiple candidates.

## Required — medium severity: manifest size claims are updated, but the app never validates or consumes them

The release manifest writer populates `size_bytes`:

- `.github/scripts/prepare-release.sh:47-67`

However, the runtime manifest parser merely stores the field and does not validate it against the downloaded APK or use it for any user-facing protection:

- `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:20-24,38-45`
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:151-188`

The update tests also cover digest verification and redirect/origin behavior, but they do not assert that a nonzero `size_bytes` value is propagated into the update flow or that a mismatch would be detected. As a result, the manifest can advertise a size claim that becomes stale or wrong without any failure signal.

Structural remedy: either remove `size_bytes` from the release contract if it is purely informational, or add runtime validation/tests that check the advertised size matches the downloaded APK and that the manifest writer and parser keep the field consistent.

## Required — medium severity: release ordering depends on semantic-release side effects, but the workflow does not guard against stale JSON publication after a failed prepare step

The release pipeline relies on `semantic-release` ordering to run prepare before success publication:

- `.releaserc:31-36`
- `.releaserc:49-57`

`prepare-release.sh` mutates `app/gradle.properties` and `app-release.json`, then signs the APK. `publish-release-json.sh` later re-checks that the manifest version matches `${VERSION}` before waiting for assets and committing the JSON back to the branch:

- `.github/scripts/prepare-release.sh:25-70`
- `.github/scripts/publish-release-json.sh:13-29,55-74`

But the workflow itself has no independent guard that the manifest was successfully regenerated before asset attestation or release publication:

- `.github/workflows/release.yml:86-104`

If prepare fails after changing the version file but before writing the new manifest, the repo can be left with a partially updated working tree and no explicit workflow-level cleanup. The tests do not cover this failure path. The consequence is a release run that may leave the repository in an ambiguous intermediate state if the job is retried or resumed outside semantic-release’s normal execution path.

Structural remedy: make the prepare step write to temporary files and atomically replace the release metadata only after signing succeeds, and add an explicit workflow or script assertion that the manifest, version file, and asset filename were all updated together.

# Verification performed

- Read the canonical release policy and security invariant before inspecting implementation.
- Reviewed the release workflow, semantic-release configuration, release scripts, manifest generation, and update runtime.
- Compared current branch HEAD against the release range `3b515dc..63ff07c` to confirm the review target.
- Checked the update test suite for coverage of version, digest, and redirect behavior.
- Confirmed the current repository state contains a visible version/description mismatch in release metadata and a filename-selection path that is not deterministic when more than one release APK exists.

# Remaining risks

- I did not execute the build or release workflow, per task scope.
- The shallow checkout limits historical tag inspection, so conclusions are based on the current tree and commit diff surface only.
- The runtime update path currently validates HTTPS origin and digest, but not release metadata size claims or cross-file release atomicity; those gaps remain unless the pipeline is tightened.

FILE_WRITTEN: .agents/plans/2026-08-16-release-review-axes-02-correctness.md
