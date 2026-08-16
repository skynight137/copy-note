---
name: Update release-origin boundary
description: Security invariant for the manual Android updater's release metadata and artifact transport.
---

The updater derives one normalized HTTPS origin from its configured manifest URL.
Manifest-provided APK URLs and every redirect must match that origin by
scheme, host, and effective port; same-origin relative and absolute redirects
remain allowed.

**Why:** HTTPS alone does not prevent a trusted manifest or redirect from
crossing to an attacker-controlled host.

**How to apply:** Preserve this boundary when changing release endpoints,
transport seams, manifest validation, or update tests. Keep the configured
`main`/`dev` endpoints and custom endpoints documented as same-origin
requirements.
