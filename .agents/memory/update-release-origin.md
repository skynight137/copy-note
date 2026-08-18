---
name: Update release-origin boundary
description: Security invariant for the manual Android updater's release metadata and artifact transport.
---

The updater derives a normalized HTTPS metadata origin from its configured
manifest URL and a separate normalized HTTPS artifact origin from configuration.
The manifest URL must match the metadata origin; APK, signature, and every
redirect must match the artifact origin by scheme, host, and effective port.
Same-origin relative and absolute redirects remain allowed within that boundary.

**Why:** Release metadata is hosted separately from GitHub release artifacts,
while HTTPS alone does not prevent either trusted source or a redirect from
crossing to an attacker-controlled host.

**How to apply:** Preserve both origin boundaries when changing release
endpoints, transport seams, manifest validation, or update tests. Keep the
configured `main`/`dev` metadata endpoints and artifact endpoint explicitly
configured, normalized, HTTPS-only, and covered by non-production fixtures.
