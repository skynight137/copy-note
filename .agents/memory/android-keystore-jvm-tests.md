---
name: Android Keystore JVM test boundary
description: The local JVM test environment does not provide AndroidKeyStore.
---

Android Keystore-backed persistence cannot be constructed reliably in local JVM unit tests because the `AndroidKeyStore` provider is unavailable there.

**Why:** Attempting to instantiate the production encrypted store in a JVM test reports a misleading keystore-unavailable failure before the test reaches file encryption or persistence behavior.

**How to apply:** Keep local tests focused on pure crypto helpers and injected persistence fakes. Reserve real Keystore/file-boundary verification for an Android emulator or physical device.