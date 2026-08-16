---
id: 2026-08-16-update-trust-boundary-hardening
name: Update trust-boundary hardening implementation plan
kind: plan
category: security
status: complete
description: Keep update metadata, APK downloads, and redirects on the configured HTTPS release origin.
---

# Prevent Unsafe Update Downloads from Crossing Release Hosts Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ensure release metadata, APK downloads, and every HTTP redirect remain on the configured HTTPS release origin before an update can be verified or installed.

**Architecture:** Keep `UpdateChecker` responsible for the policy decision because it knows the configured manifest URL and can reject manifest-provided URLs even when a test transport is injected. Keep `HttpUrlConnectionTransport` responsible for enforcing the same origin on every redirect so the network boundary cannot bypass the checker. Represent the approved origin as normalized HTTPS scheme/host/port data derived from `BuildConfig.RELEASE_MANIFEST_URL`, which preserves separate main and debug release endpoints without adding a dependency.

**Tech Stack:** Kotlin 2.4.10, Android Gradle Plugin 9, JVM unit tests with JUnit 4, `java.net.URI`, `HttpURLConnection`, existing `UpdateTransport`, `ReleaseManifest`, and Gradle/Spotless verification.

**Source context:** The completed sequential code-review record that motivated this plan was removed during plan cleanup. This plan retains the updater trust-boundary requirements and verification record.

## Global Constraints

- Preserve the existing HTTPS-only requirement for manifest, download, signature, and redirect URLs.
- Main release metadata remains `https://raw.githubusercontent.com/skynight137/copy-note/main/app-release.json`.
- Debug release metadata remains `https://raw.githubusercontent.com/skynight137/copy-note/dev/app-release.json`.
- Do not add a networking, URL-validation, or cryptography dependency.
- Keep SHA-256 digest verification and the 100 MiB APK limit unchanged.
- Do not log release URLs, manifest contents, digests, or downloaded account data as new sensitive diagnostics.
- Preserve the current `UpdateResult` failure categories and user-facing behavior unless a test requires a more specific internal failure path.
- Run `source .bin/env.sh && ./gradlew check :app:assembleDebug`, `git diff --check`, and release JSON parsing before each implementation commit.

---

### Task 1: Define and test normalized release-origin policy

**Files:**
- Modify: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- Modify: `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt` only if the shared URL helper must move there
- Test: `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`

**Interfaces:**
- Consumes: `manifestUrl: String` from `UpdateChecker` and `downloadUrl: String` from `ReleaseManifest`.
- Produces: an internal normalized origin value used by both `UpdateChecker` and `HttpUrlConnectionTransport`; suggested shape:

```kotlin
internal data class UpdateOrigin(
    val host: String,
    val port: Int,
)

internal fun httpsOrigin(url: String): UpdateOrigin
```

- `httpsOrigin` must parse with `URI`, require scheme `https`, require a nonblank host, reject user info, and normalize the port to `443` when the URI has no explicit port.
- Suggested same-origin comparison:

```kotlin
internal fun String.matchesUpdateOrigin(origin: UpdateOrigin): Boolean {
    val uri = URI(this)
    return uri.scheme.equals("https", ignoreCase = true) &&
        uri.userInfo == null &&
        uri.host != null &&
        (uri.port.takeIf { it >= 0 } ?: 443) == origin.port &&
        uri.host.equals(origin.host, ignoreCase = true)
}
```

- [x] **Step 1: Add failing unit tests for origin normalization and rejection**

Add tests to `UpdateCheckerTest` that establish these exact behaviors:

```kotlin
@Test
fun `foreign-host manifest url is rejected before transport access`() {
    val transport = RecordingTransport(emptyMap())
    val checker =
        UpdateChecker(
            manifestUrl = MANIFEST_URL,
            installedVersion = "1.0.0",
            cacheDirectory = temporaryFolder.root,
            transport = transport,
        )
    val manifest = ReleaseManifest(
        version = "1.1.0",
        description = "Update",
        downloadUrl = "https://cdn.example.test/update.apk",
        sha256 = "0".repeat(64),
    )

    val result = checker.downloadAndVerify(manifest)

    assertTrue(result is UpdateResult.DownloadFailure)
    assertFalse(transport.opened)
}
```

Also add a manifest-check case using an injected response whose `download_url` points to a different host. Assert that `checker.check()` returns `MetadataFailure` or `UpdateAvailable` only after the manifest itself is accepted, and that the foreign download is rejected when `downloadAndVerify` is called. Add direct helper tests for:

- same host with an omitted port matching HTTPS port 443;
- same host with explicit port 443 matching;
- a different host being rejected;
- a subdomain being rejected;
- `http`, user-info, malformed, and blank-host URLs being rejected.

- [x] **Step 2: Run the focused test and confirm it fails**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests com.copynote.app.update.UpdateCheckerTest
```

Expected: the new origin-policy tests fail because `UpdateChecker` currently checks HTTPS but does not compare the manifest/download host to the configured release host.

- [x] **Step 3: Implement the minimal normalized-origin policy**

Derive the expected origin once from `manifestUrl` inside `UpdateChecker`. Reject a malformed or non-HTTPS configured manifest URL as `MetadataFailure`. Before opening a manifest-provided APK URL, require it to match the configured origin. Keep the existing digest and size checks unchanged.

Do not use string prefix matching. Compare parsed scheme, host, and normalized port so `raw.githubusercontent.com.attacker.test` cannot pass as a prefix of the approved host.

- [x] **Step 4: Run the focused test and confirm it passes**

Run the same focused Gradle command. Expected: all `UpdateCheckerTest` tests pass, including the new foreign-host and normalization cases.

- [x] **Step 5: Run formatting and commit the policy slice**

```bash
source .bin/env.sh && ./gradlew :app:spotlessKotlinCheck :app:testDebugUnitTest --tests com.copynote.app.update.UpdateCheckerTest
git diff --check
git add app/src/main/java/com/copynote/app/update/UpdateChecker.kt app/src/main/java/com/copynote/app/update/ReleaseManifest.kt app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt
git commit -m "fix(update): enforce configured release origin"
```

Expected: formatting and focused tests pass; the commit contains only updater policy and unit-test changes.

### Task 2: Enforce origin policy across redirects

**Files:**
- Modify: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- Test: `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`

**Interfaces:**
- Consumes: `UpdateOrigin` from Task 1 and the existing `HttpUrlConnectionTransport.open(url: String)`.
- Produces: a transport signature that carries the policy:

```kotlin
internal interface UpdateTransport {
    fun open(url: String, allowedOrigin: UpdateOrigin? = null): InputStream
}
```

The default `null` keeps the transport reusable in tests that only exercise HTTPS behavior, while `UpdateChecker` always passes the configured origin.

- [x] **Step 1: Add failing redirect-policy tests**

Extend the existing `FakeHttpURLConnection` tests with:

```kotlin
@Test
fun `http transport rejects cross-host https redirect`() {
    val openedUrls = mutableListOf<String>()
    val transport = HttpUrlConnectionTransport { url ->
        openedUrls += url.toString()
        when (url.toString()) {
            "https://example.test/start.apk" ->
                FakeHttpURLConnection(url, 302, location = "https://cdn.example.test/final.apk")
            else -> error("cross-host redirect must not be opened")
        }
    }

    val error =
        runCatching {
            transport.open(
                "https://example.test/start.apk",
                UpdateOrigin(host = "example.test", port = 443),
            )
        }.exceptionOrNull()

    assertTrue(error is IllegalArgumentException)
    assertEquals(listOf("https://example.test/start.apk"), openedUrls)
}
```

Add a same-origin absolute redirect test and retain the existing relative redirect and HTTP downgrade tests.

- [x] **Step 2: Run the focused test and confirm it fails**

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests com.copynote.app.update.UpdateCheckerTest
```

Expected: the cross-host redirect test fails because `resolveHttpsRedirect` currently checks HTTPS only.

- [x] **Step 3: Thread the policy through the transport**

Update `HttpUrlConnectionTransport.open` to:

1. Parse and validate the initial HTTPS URL.
2. Check the initial URL against `allowedOrigin` when present.
3. Resolve each `Location` with `URI(currentUrl).resolve(location)`.
4. Require HTTPS and the same normalized origin before opening the next connection.
5. Disconnect every nonterminal connection exactly as the current implementation does.
6. Preserve the five-redirect maximum, timeout values, and response handling.

Update `UpdateChecker.check()` and `downloadAndVerify()` to pass the configured origin. Update `RecordingTransport` in the test file to accept the optional origin parameter and continue recording opened URLs.

- [x] **Step 4: Run the focused test and confirm it passes**

Run the focused test command again. Expected: same-origin redirects pass, cross-host redirects fail before the foreign host is opened, HTTP downgrade fails, and existing digest/download tests remain green.

- [x] **Step 5: Run the full verification gate**

```bash
source .bin/env.sh && ./gradlew check :app:assembleDebug
git diff --check
node -e "for (const f of ['app-release.json','.releaserc']) { JSON.parse(require('fs').readFileSync(f, 'utf8')); console.log(f + ': valid JSON'); }"
```

Expected: Gradle reports `BUILD SUCCESSFUL`; diff check and JSON parsing exit successfully.

- [x] **Step 6: Commit the redirect enforcement**

```bash
git add app/src/main/java/com/copynote/app/update/UpdateChecker.kt app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt
git commit -m "fix(update): constrain redirect destinations"
```

### Self-review checklist

- [x] Manifest URLs and download URLs are compared against the configured release origin, not merely checked for `https://`.
- [x] Cross-host HTTPS redirects are rejected before opening the foreign host.
- [x] Same-origin relative and absolute redirects still work.
- [x] Debug builds continue using the `dev` host and release builds continue using the `main` host.
- [x] No dependency was added.
- [x] Existing digest verification, size limits, and `UpdateResult` categories remain intact.

## Reconciliation record

- Reconciled against the current updater implementation, tests, release configuration,
  and git history before changing this plan.
- Normalized configured-origin validation and foreign-host download rejection are
  implemented in commit `3b45497`.
- Same-origin redirect enforcement, optional transport policy propagation, and
  redirect regression coverage are implemented in commit `ff27a55`.
- The focused updater test and Kotlin formatting gate pass with
  `source .bin/env.sh && ./gradlew :app:testDebugUnitTest --tests com.copynote.app.update.UpdateCheckerTest :app:spotlessKotlinCheck`.
- The complete `check :app:assembleDebug` gate, diff check, and release JSON
  validation are rerun before the reconciliation commit.
