---
name: Android Keystore AES-GCM IV handling
description: Android Keystore randomized encryption rejects caller-provided AES-GCM IVs.
---

For AES-GCM encryption with an Android Keystore-backed key, initialize the cipher
in encrypt mode with the key only, then read `cipher.iv` and store that IV with
the ciphertext. Supply the stored IV only when initializing decrypt mode.

**Why:** Android Keystore can reject a caller-provided encryption IV with
`InvalidAlgorithmParameterException: Caller-provided IV not permitted`, which
otherwise makes every local save fail on device.

**How to apply:** Keep the Keystore initialization rule behind an injectable
cipher boundary so JVM tests can assert the contract without constructing the
unavailable `AndroidKeyStore` provider.