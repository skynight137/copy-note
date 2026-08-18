# Copy Note updater architecture

## Why the updater is more involved than the Morphe reference

The Morphe Manager project is a useful release-flow reference, but its manager
update path is not an equivalent trust model. At the inspected
[Morphe Manager repository](https://github.com/MorpheApp/morphe-manager), the
app resolves a release asset through its API/repository layer, downloads it,
and hands it to Android's installer. Its release metadata contains the version,
description, timestamp, APK URL, and optional signature URL, but does not
advertise a SHA-256 digest or a pinned signing-key fingerprint for app-side
artifact verification.

Copy Note intentionally adds a closed-world verification boundary:

1. The build selects the stable (`main`) or development (`dev`) manifest.
2. The manifest is bounded, parsed, and checked for semantic-version and
   release-signature metadata validity.
3. Metadata and artifact URLs have separate configured HTTPS origins.
4. The transport follows only bounded, same-origin HTTPS redirects.
5. The APK is streamed to a temporary file with a size limit while computing
   SHA-256.
6. A digest mismatch or detached OpenPGP signature failure deletes the
   temporary file and prevents installation.
7. Only the atomically promoted verified file is passed to Android's
   `PackageInstaller` through the app's `FileProvider`.

That is why the current implementation spans manifest parsing, bounded
transport, version comparison, cryptographic verification, cache management,
ViewModel state, diagnostics, UI handoff, release scripts, and release tests.
Each layer protects a different failure mode; the code is not complexity
created by the download itself.

## Side-by-side scope

| Concern | Morphe-style reference flow | Copy Note |
| --- | --- | --- |
| Release discovery | API/repository release asset resolution | Branch-specific committed manifest |
| Release channels | API/repository and build configuration | `main` stable, `dev` prerelease/debug |
| URL trust | HTTP client/API policy and Android installer | Explicit metadata/artifact origins and redirect checks |
| Artifact integrity | No digest field in the inspected release JSON | Required SHA-256 verified before install |
| Artifact authenticity | Android package signature is the final gate | Detached OpenPGP signature plus Android package signature |
| Resource safety | Downloader/client behavior | Bounded manifest, APK, signature, and redirect inputs |
| Failure behavior | Download/install error handling | Typed failures, cleanup, atomic promotion, and diagnostics |
| Release automation | Build/sign/publish scripts and workflows | Semantic-release, keystore signing, GPG signing, manifest validation, and artifact checks |

The reference project also has substantial update-related behavior elsewhere,
including background polling and resumable downloads. “Simple” therefore means
that its app-update trust contract is narrower, not that the overall project
has no update infrastructure.

## What can and cannot be simplified

The implementation can be simplified only by changing an explicit requirement.
For example, removing detached OpenPGP verification would reduce dependencies
and code, but it would also remove the independently published artifact
authenticity check. Replacing the two origins with one would reduce
configuration, but would reopen the cross-host trust boundary that protects
manifest and artifact transport.

The safe conclusion from the comparison is therefore:

- keep the current updater contract when the goal is verified, fail-closed
  updates;
- use the Morphe project as a reference for release discovery, polling, and
  download UX rather than as a security-equivalent implementation;
- document the security contract before changing updater layers.

Canonical implementation pointers:

- [Release manifest and parser](../app/src/main/java/com/copynote/app/update/ReleaseManifest.kt)
- [Verified transport and download flow](../app/src/main/java/com/copynote/app/update/UpdateChecker.kt)
- [Updater UI state](../app/src/main/java/com/copynote/app/update/UpdateUiState.kt)
- [Release and signing procedure](releasing.md)
