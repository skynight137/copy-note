---
name: Bouncy Castle OpenPGP runtime
description: The explicit runtime modules required for Android release shrinking when using Bouncy Castle OpenPGP APIs.
---

When using Bouncy Castle OpenPGP APIs on Android, declare `bcutil-jdk18on` explicitly alongside `bcpg-jdk18on`; the OpenPGP artifact does not provide this dependency transitively even though its classes reference bcutil ASN.1 types.

**Why:** Release R8 reports missing `CryptlibObjectIdentifiers`, `EdECObjectIdentifiers`, and `GNUObjectIdentifiers` when only `bcpg-jdk18on` and its transitive `bcprov-jdk18on` are present. Those classes are supplied by bcutil.

**How to apply:** Keep the bcutil version aligned with the resolved bcprov patch line, and verify the signed/minified release build rather than relying only on debug or unit-test builds.