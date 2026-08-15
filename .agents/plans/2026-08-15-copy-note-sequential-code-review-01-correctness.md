---
id: 2026-08-15-copy-note-sequential-code-review-01-correctness
name: copy-note-sequential-code-review — 01-correctness findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the 01-correctness review.
tags: [code-review, 01-correctness]
---

Scope: Current checkout at HEAD 2fde83f on branch chore/sequential-code-review, focusing on app/src/main/java/com/copynote/app, app/src/test/java, app/src/androidTest, app/build.gradle.kts, build.gradle.kts, settings.gradle.kts, gradle/libs.versions.toml, app-release.json, .releaserc, package.json/package-lock.json, README.md, SECURITY.md, NOTICE, docs/, .github/, and .bin/.

Axis: Correctness

Verification: Reviewed release/update/storage code paths and related tests; confirmed app-release.json and .releaserc parse; node --check of the review plan passed; git diff --check was reported as passing in the provided baseline. I did not rerun the known failing Gradle build because the baseline already reports :app:spotlessKotlinCheck failures in UpdateChecker.kt and UpdateCheckerTest.kt.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| CN-01 | HIGH | app/src/main/java/com/copynote/app/update/UpdateChecker.kt:199-209 | A 3xx response with an HTTPS `Location` header is accepted as a redirect target without validating that the original response is actually from a trusted release host. This lets any HTTPS endpoint returned by the manifest URL redirect chain become the APK source, which weakens the updater redirect fix and can pull an update from an unexpected origin. | Restrict redirects to the expected release host/repository or require the redirect target to stay within an allowlist derived from the manifest source; add tests for cross-host HTTPS redirects. | `HttpUrlConnectionTransport.open()` follows any HTTPS redirect via `resolveHttpsRedirect(currentUrl, location)` and only rejects non-HTTPS targets. The existing test suite covers relative redirects and http downgrades, but not cross-host HTTPS redirects. | required |
| CN-02 | MEDIUM | app/src/main/java/com/copynote/app/update/UpdateChecker.kt:150-160 and app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:29-31 | Versions with build metadata compare incorrectly for update detection: `SemanticVersion.parse()` strips `+metadata` before comparing, while `ReleaseManifest.parse()` explicitly allows it. A manifest such as `1.2.3+build.1` will be treated as equal to `1.2.3`, so a newer release could be hidden. | Either reject build metadata in release manifests or compare it correctly according to SemVer precedence/metadata rules; add a test that `1.2.3+build.1` is handled as intended. | `ReleaseManifest.parse()` accepts versions matching the semantic-version regex including build metadata, but `SemanticVersion.parse()` uses `substringBefore('+')`, discarding it before comparison. `check()` uses that comparison to decide `UpdateAvailable` vs `NoUpdate`. | required |

