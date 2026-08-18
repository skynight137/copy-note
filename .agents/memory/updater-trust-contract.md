---
name: Updater trust contract
description: Why Copy Note's updater must not be simplified by comparing it to a release-asset downloader.
---

Copy Note's updater is intentionally a closed-world supply-chain boundary:
separate metadata and artifact origins, bounded HTTPS redirects and downloads,
SHA-256 verification, detached OpenPGP verification, atomic cache promotion,
and Android package installation are separate protections.

**Why:** The Morphe Manager reference resolves and downloads a release asset
with a narrower app-side artifact trust contract. Matching its apparent
simplicity would remove security guarantees, not merely refactor code.

**How to apply:** Use the reference for release discovery, polling, and UX
ideas only. Preserve the current verification contract unless a deliberate
product/security decision explicitly changes the threat model and its tests.
