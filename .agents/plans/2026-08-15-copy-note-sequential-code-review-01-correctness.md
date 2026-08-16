---
id: 2026-08-15-copy-note-sequential-code-review-01-correctness
name: 2026-08-15-copy-note-sequential-code-review — Correctness findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Correctness review.
tags: [code-review, 01-correctness]
---

**Scope:** Reviewed `replit.md`, `README.md`, `CONTRIBUTING.md`, `docs/releasing.md`, `.releaserc`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `.bin/env.sh`, `app-release.json`, `SECURITY.md`, `.agents/memory/MEMORY.md`, the relevant implementation plans under `.agents/plans/`, and the complete current source/test tree under `app/src/main/java/com/copynote/app/**`, `app/src/main/res/**`, `app/src/test/java/com/copynote/app/**`, and `app/src/androidTest/java/com/copynote/app/**`.

**Axis:** Correctness

**Verification:** Ran `git rev-parse --short HEAD`, `git branch --show-current`, `git status --short`, `git diff --stat`, `git diff --check`, `find`, and `sed`/file reads for the requested docs, config, memory, plans, and complete app source/tests. Also inspected `app-release.json` and `.releaserc` contents for correctness. I did not run `source .bin/env.sh && ./gradlew check :app:assembleDebug` in this review-only pass, so the documented build/test verification remains unavailable here.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| COR-01 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:221-224` | Redirect handling only checks that the final resolved URL is HTTPS. A trusted HTTPS manifest or download endpoint can still redirect the updater to any other HTTPS host, widening the trust boundary and allowing a compromised release host or open redirect to serve update metadata or APKs from an unrelated origin. | Enforce an origin allowlist for redirects, or compare the resolved redirect destination against the expected release host/path before following it. Add tests for cross-host HTTPS redirects. | `resolveHttpsRedirect()` returns any HTTPS URI; there is no host or origin comparison after `URI(currentUrl).resolve(location)`. | required |
| COR-02 | LOW | `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:14-46` and `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:68-85` | Manifest parsing accepts arbitrary HTTPS `download_url` and `signature_download_url` values. A compromised manifest source can point the app at attacker-controlled HTTPS origins, which is still a correctness issue for update provenance even though transport is encrypted and the APK digest is later verified. | Bind acceptable manifest/download hosts to the release origin, or require signed metadata that authenticates the download URLs. Add validation tests for foreign-host URLs in manifest fields. | `ReleaseManifest.parse()` only checks HTTPS syntax; `UpdateChecker.downloadAndVerify()` only checks `manifest.downloadUrl.isHttpsUrl()` before downloading. | required |
| COR-03 | LOW | `app/build.gradle.kts:48-69` | Debug builds hardcode a GitHub raw manifest on the `dev` branch, so any accidental branch change or remote edit affects in-app update discovery during debugging. This is intentional for release testing, but it is still a correctness risk if the branch content drifts from expected test metadata. | Keep debug update discovery pointed at a dedicated test manifest or test host distinct from production and shared branches. | `debug` build type injects `https://raw.githubusercontent.com/skynight137/copy-note/dev/app-release.json` while the app requests update metadata over the network. | accepted-risk |

No additional correctness findings were identified in the reviewed scope.

FILE_WRITTEN: /home/runner/workspace/.agents/plans/2026-08-15-copy-note-sequential-code-review-01-correctness.md
