# Copy Note update flow

Copy Note intentionally uses a simple manual update flow instead of an
in-app updater.

## How updates work

1. Open **More actions → Open release page** in the app.
2. The app opens the repository's GitHub Releases page in the device browser.
3. Download the desired APK from the release.
4. Open the downloaded APK and follow Android's installation prompts.

The app does not poll for releases, fetch release manifests, download APKs,
resume partial downloads, verify detached signatures, or manage an update
dialog. Android remains responsible for the final package-signature check during
manual installation.

## Why this is simpler

The previous design duplicated release-page behavior inside the app with
metadata parsing, origin validation, resumable transport, digest checking,
detached-signature verification, cache cleanup, and installer handoff. That
created a large failure surface for a feature that GitHub Releases and Android
already provide.

The current app only needs one generated build value:

- `RELEASE_PAGE_URL` is derived from `release.repository` as
  `https://github.com/<owner>/<repository>/releases`.

If no browser can handle the release-page intent, the app shows a short error
instead of silently ignoring the action.

## Release automation

Semantic-release still builds and publishes the APK and may publish detached
signatures and `app-release.json` for release tooling or distribution records.
Those artifacts are not consumed by the Android app's update flow.

Canonical implementation pointers:

- [Release page action](../app/src/main/java/com/copynote/app/ui/EntryListScreen.kt)
- [Release URL build configuration](../app/build.gradle.kts)
- [Release procedure](releasing.md)