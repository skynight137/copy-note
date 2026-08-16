---
id: 2026-08-16-full-code-review-axes-06-security
name: full-code-review-axes — Review security and trust boundaries
kind: plan
status: done
---

## Scope
Security and trust boundaries across storage, migration, YAML/CSV codecs, SAF URIs, clipboard, Compose rendering, updater manifest/APK/signature handling, redirects, shell scripts, Gradle properties, release workflow, dependencies, logs, backup rules, and error messages.

## Controls already present
- Encrypted local storage uses SQLCipher plus Android Keystore wrapping for the database passphrase (`app/src/main/java/com/copynote/app/data/DatabaseKeyStore.kt:55-98`, `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:327-351`).
- Legacy plaintext-to-encrypted migration verifies row counts before committing and retains a recovery copy during replacement (`app/src/main/java/com/copynote/app/data/AccountDatabase.kt:385-526`).
- Backup codecs reject malformed/empty imports and require user/pass fields (`app/src/main/java/com/copynote/app/data/YamlCodec.kt:32-132`, `app/src/main/java/com/copynote/app/data/CsvCodec.kt:32-163`).
- Update metadata and download URLs are constrained to HTTPS and same-origin before fetches; downloads are SHA-256 verified and size-bounded (`app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:29-45`, `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:19-40, 137-188, 245-312`).
- Clipboard copies are marked sensitive on supported Android versions (`app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:59-70`).
- Release scripts validate repository naming, digest format, and wait for artifact availability before publishing metadata (`.github/scripts/github-repository.sh:3-48`, `.github/scripts/publish-release-json.sh:13-74`).

## Findings

### Required — debug release origin still points to the stable branch in production code
Evidence:
- `app/build.gradle.kts:64-69` hardcodes the debug `RELEASE_MANIFEST_URL` to `https://raw.githubusercontent.com/skynight137/copy-note/dev/app-release.json`, but the project documents that `releaseManifestUrl` is customizable and that origin equality is a safety boundary.
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:83-90, 137-143` enforces same-origin between the configured manifest URL and the APK download.
- `docs/releasing.md:234-243` and `README.md:136-137` still reference the old `skynight137/copy-note` release origin, creating a trust-boundary mismatch between docs, build config, and current repository identity.
Impact:
- Debug builds trust a manifest from a repository that is not the canonical origin of this checkout, which undermines the same-origin control the updater relies on.
- If the remote path or repository ownership diverges, local testing can validate the wrong release feed and conceal a broken production boundary.
Remedy:
- Make debug and default manifest origins derive from the current repository identity or an explicit single source of truth, and update release docs to match.
- Keep same-origin verification strict; do not relax it to “allow any GitHub raw URL.”

### Required — release workflow accepts empty signing key inputs without failing early
Evidence:
- `.github/workflows/release.yml:44-66` imports `GPG_PRIVATE_KEY_B64`, but the import step does not assert that the secret is non-empty before piping it into `base64 --decode`.
- The same workflow validates those secrets later (`.github/workflows/release.yml:67-85`), but only after the import step has already run.
Impact:
- A misconfigured or missing signing secret can fail deep in the workflow or produce noisy, ambiguous errors instead of a controlled early stop.
- Release signing is a trust boundary; failing late increases the chance of partial workflow side effects and complicates operator judgment.
Remedy:
- Validate required secrets before import/decode steps, not after them.
- Prefer explicit `test -n` checks with actionable error text before any secret material is processed.

### Optional/Consider — SAF import/export accepts arbitrary URI schemes at the caller boundary
Evidence:
- `app/src/main/java/com/copynote/app/data/EntryStore.kt:34-40, 64-105` delegates directly to `ContentResolver.openInputStream/openOutputStream` for any `Uri`.
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:102-115, 332-346, 684-704, 707-738` launches SAF pickers, but the downstream storage layer does not re-check the scheme/authority.
Impact:
- The current UI path is user-mediated, so this is not a direct bug, but the storage boundary is broader than necessary and would accept unusual schemes if called from another entry point or test harness.
Remedy:
- Constrain accepted document URIs to `content://` at the storage boundary and fail with a clear import/export error for unsupported schemes.

### Optional/Consider — update downloads do not preflight the advertised size field
Evidence:
- `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:20-24` parses `size_bytes`, but `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:148-188` ignores it and relies only on the hard size cap plus digest comparison.
Impact:
- Not a security bypass by itself, but the manifest includes a size hint that could be used to detect truncation or bogus metadata earlier.
Remedy:
- Optionally compare the downloaded byte count to `sizeBytes` when present and reject mismatches with a dedicated message.

### Nit — release manifest line in docs still shows old repository URLs
Evidence:
- `docs/releasing.md:221-223` still uses `https://github.com/skynight137/copy-note/...` in the manifest example.
Impact:
- This is documentation drift, but it directly affects how operators reason about update-origin trust.
Remedy:
- Update the example URLs to the current repository and keep them consistent with the build-time default.

## Verification
Reviewed the canonical context files, the full source tree relevant to trust boundaries, and the release/update workflows. No code changes were made. I did not access secrets, run workflows, or publish releases.

## Remaining risks
- The updater’s same-origin guarantee is strong once the manifest URL is correct, but it depends on build-time configuration staying in sync with the repository’s actual hosting origin.
- Release workflow trust still depends on repository secret hygiene and manual review of the generated APK/signature pair.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-06-security.md
