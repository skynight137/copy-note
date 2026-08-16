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

**Scope:** Reviewed the current checkout on branch `chore/sequential-code-review`, focusing on `app/src/main/java/com/copynote/app`, `app/src/main/res`, `app/src/test/java`, `app/src/androidTest`, `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml`, `app-release.json`, `.releaserc`, `package.json`, `package-lock.json` (not fully read; validated via targeted search), `README.md`, `SECURITY.md`, `NOTICE`, `docs/`, `.github/`, and `.bin/`, plus the linked implementation plans for encrypted storage, safer backup recovery, and signed app updates.

**Axis:** Security

**Verification:**
- `pwd && git status --short && rg --files ...` — confirmed reviewed files and repo state.
- Read: `replit.md`, `README.md`, `CONTRIBUTING.md`, `docs/releasing.md`, `.releaserc`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `.bin/env.sh`, `SECURITY.md`, `app/src/main/AndroidManifest.xml`, `app-release.json`, `package.json`, `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`, `ReleaseManifest.kt`, `UpdateUiState.kt`, `EntryListViewModel.kt`, `SQLiteAccountRepository.kt`, `StorageFailure.kt`, `AccountRepository.kt`, `EntryStore.kt`, `update_file_paths.xml`, `backup_rules.xml`, `data_extraction_rules.xml`, `MainActivity.kt`, `EntryListScreen.kt`, `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`, `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`, `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt`, `app/src/androidTest/java/com/copynote/app/ui/EntryListViewModelStorageRecoveryTest.kt`.
- Targeted search: `rg -n "allowBackup|dataExtractionRules|fullBackupContent|file_paths|releaseManifestUrl|UpdateChecker|downloadAndVerify|isHttpsUrl|sha256|INTERNET" ...`.
- `package-lock.json` was too large for full read in one call; no security-relevant issue was found in targeted release-tooling validation paths, and the lockfile was not a blocker for the reviewed application/security surfaces.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| SEC-01 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:221-224` | `resolveHttpsRedirect()` only checks that the final resolved URL uses HTTPS. It does not restrict host or path, so a trusted HTTPS endpoint can redirect the updater to an arbitrary HTTPS origin. That preserves transport encryption but expands the trust boundary and can be abused if the configured manifest host is compromised or returns an open redirect. | Constrain redirects to the expected release host/repository, or explicitly validate the redirect destination against an allowlist derived from the manifest origin before following it. Add tests for cross-host HTTPS redirects. | `HttpUrlConnectionTransport.open()` follows redirects manually and `resolveHttpsRedirect()` only enforces `https://` on the resolved URL; there is no host allowlist or origin check. | required |
| SEC-02 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:38-65`, `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:14-46` | Manifest parsing and download verification treat any HTTPS URL as acceptable and do not verify that the manifest/download URLs remain on the repository’s release domain. A malicious or compromised manifest endpoint could direct the app to download attacker-controlled content from another HTTPS origin. SHA-256 helps integrity only after the download is fetched, not source authenticity. | Bind manifest acceptance to a fixed release origin or signed metadata, and validate `download_url`/`signature_download_url` hosts against that origin before enabling update UI or downloads. | `ReleaseManifest.parse()` accepts any HTTPS `download_url`/`signature_download_url`; `UpdateChecker.check()` trusts the fetched manifest and surfaces it when the version is newer. | required |
| SEC-03 | LOW | `app/build.gradle.kts:48-69` and `app/src/main/AndroidManifest.xml:4-19` | The debug build points `RELEASE_MANIFEST_URL` at the `dev` branch raw JSON and the manifest grants `INTERNET` to the app. That is intentional for update checking, but it also means any network-path manipulation or malicious branch change can influence the update UI in debug builds. | Keep debug/update testing isolated to test endpoints and ensure production release builds never inherit the debug manifest URL. Consider a dedicated test manifest constant or signature-verified metadata for release discovery. | `debug` build type hardcodes a GitHub raw URL on `dev`, while the app has general network access enabled. No code path limits update checks to trusted hosts beyond HTTPS. | accepted-risk |

No additional security findings were identified for the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-06-security.md
