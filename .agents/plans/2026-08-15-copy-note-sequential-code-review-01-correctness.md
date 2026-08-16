---
id: 2026-08-15-copy-note-sequential-code-review-01-correctness
name: copy-note-sequential-code-review — Correctness findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Correctness review.
tags: [code-review, 01-correctness]
---

**Scope:** Complete current checkout on branch `chore/sequential-code-review`, focused on `app/src/main/java/com/copynote/app`, `app/src/main/res`, `app/src/test/java`, `app/src/androidTest`, `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml`, `app-release.json`, `.releaserc`, `package.json/package-lock.json`, `README.md`, `SECURITY.md`, `NOTICE`, `docs/`, `.github/`, and `.bin/`.

**Axis:** Correctness

**Verification:** Read the canonical docs and the relevant production/tests/update/release files; ran repository file discovery and targeted reads; searched updater, storage, and release references with `rg`; did not rerun Gradle because this is a review-only run and the known prior failure was formatting-related rather than correctness-related. Shell checks run: `ls -la`, `find app/src/main/java/com/copynote/app -type f | sort`, `find app/src/test/java -type f | sort`, `find app/src/androidTest -type f | sort`, and targeted `sed`/`rg` reads of the files listed above. No source modifications were made.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| C-01 | MEDIUM | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:178-213`, especially `resolveHttpsRedirect()` and redirect handling in `HttpUrlConnectionTransport.open()` | Redirect resolution accepts any `Location` header that `URI.resolve()` produces and only validates HTTPS after resolution. This leaves malformed redirect targets, scheme-relative URLs, and non-HTTP URI forms to fail as generic exceptions rather than a controlled redirect rejection, which makes updater failure handling less precise and can hide server-side misconfiguration. | Validate redirect targets before resolution, reject non-HTTP(S) and malformed locations explicitly, and add tests for malformed `Location` values and scheme-relative redirects so the updater reports a deterministic metadata/download failure. | The transport follows 3xx responses by reading `Location`, disconnecting, then calling `resolveHttpsRedirect(currentUrl, location)`; `resolveHttpsRedirect()` simply resolves the URI and checks `isHttpsUrl()` afterward. Existing tests cover relative HTTPS redirects and HTTPS downgrades, but not malformed or scheme-relative values. | required |

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-01-correctness.md