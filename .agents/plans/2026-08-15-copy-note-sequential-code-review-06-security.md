---
id: 2026-08-15-copy-note-sequential-code-review-06-security
name: copy-note-sequential-code-review — Security findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Security review.
tags: [code-review, security]
---

**Scope:** Reconciled the original security review against the current `dev` checkout after updater origin hardening, focusing on the update transport/manifest policy, related tests, release configuration, storage boundaries, and the existing application security surfaces.

**Axis:** Security

**Verification:** Re-read the updater policy, redirect transport, release configuration, and security tests; ran `source .bin/env.sh && ./gradlew check :app:assembleDebug` and the focused updater tests successfully.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| SEC-01 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:264-278` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt:304-330` | The redirect transport previously allowed a trusted HTTPS endpoint to redirect to an arbitrary HTTPS origin. | Compare each resolved redirect with the normalized configured release origin before opening it, and cover cross-host rejection. | Resolved by `resolveHttpsRedirect(..., allowedOrigin)`; the cross-host redirect test confirms only the initial URL is opened. | resolved |
| SEC-02 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:78-105` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt:92-142` | Manifest/download validation previously accepted any HTTPS host, so a compromised manifest could direct the updater outside the release origin. | Validate manifest and download URLs against the configured normalized origin before transport access or APK verification. | Resolved by `httpsOrigin`/`matchesUpdateOrigin`; foreign-host metadata and download tests pass without opening the rejected URL. | resolved |
| SEC-03 | LOW | `app/build.gradle.kts:48-69` and `app/src/main/AndroidManifest.xml:4-19` | The debug build points `RELEASE_MANIFEST_URL` at the `dev` branch raw JSON and the manifest grants `INTERNET` to the app. That is intentional for update checking, but it also means any network-path manipulation or malicious branch change can influence the update UI in debug builds. | Keep debug/update testing isolated to test endpoints and ensure production release builds never inherit the debug manifest URL. Consider a dedicated test manifest constant or signature-verified metadata for release discovery. | `debug` build type hardcodes a GitHub raw URL on `dev`, while the app has general network access enabled. No code path limits update checks to trusted hosts beyond HTTPS. | accepted-risk |

No additional security findings were identified for the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-06-security.md
