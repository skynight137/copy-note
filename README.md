# Copy Note

Copy Note is a private, offline Android app for keeping account details
available when you need to copy them quickly. Entries can be searched, pinned,
edited, copied one field at a time, and backed up through YAML or CSV files.

> Copy Note stores data locally. It does not provide cloud sync or an online
> account service.

## Features

- Add, edit, and delete entries without preparing an import file.
- Search entries case-insensitively.
- Pin important entries to the top of the list.
- Copy usernames or passwords with one tap.
- Mask passwords until they are explicitly revealed.
- Import YAML or CSV files with replace or merge behavior.
- Export YAML or CSV files through Android's file picker.
- Export a credential-free app log for troubleshooting through the labeled
  **Export app log** action.
- Migrate legacy local data to encrypted storage automatically.

## Security and privacy

- Entries remain in app-private local storage.
- Internal storage uses Android Keystore-backed AES-GCM encryption.
- Legacy plaintext `entries.yml` data is migrated once after a successful
  encrypted write.
- YAML and CSV files explicitly exported by the user are plaintext backups.
- Copy Note does not send entries to a server or log credential values. The
  optional app log contains event metadata and sanitized error details only.

## Troubleshooting local storage

- Restarting the app is safe and does not reset or replace local data.
- If encrypted entries cannot be opened, use the **Import backup** action and
  choose a YAML or CSV backup.
- Exported YAML and CSV files are plaintext. Protect them like any other
  credential backup.
- If support asks for diagnostics, use **Export app log** in the top bar and
  share only the resulting log file.
- Reinstalling the app or clearing its data can remove the Android Keystore key,
  which may make existing encrypted local data unrecoverable.

## Requirements

For users:

- Android 8.0 or newer (API 26+).

For development:

- JDK 24.
- Android SDK platform 37.
- Android SDK Build Tools installed and available to Gradle.
- Node.js and npm for release tooling.

## Build and run

Clone the repository and build the debug APK:

```bash
source .bin/env.sh
./gradlew :app:assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/CopyNote-debug.apk
```

The debug application ID is `com.copynote.app.debug`. Install it from Android
Studio or with a connected device:

```bash
./gradlew :app:installDebug
```

Development Gradle commands use the persistent daemon for faster repeat runs.

## Verification

Run the unit tests, Android lint, and debug build together:

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
```

The test suite covers:

- YAML and CSV round trips.
- Encrypted storage helpers.
- Legacy plaintext migration.
- Entry ordering, search, copy state, import, and persistence transitions.
- Add, edit, delete, and Android ViewModel construction behavior.

## Releases

Releases use Conventional Commits and semantic-release:

```text
dev  ──> prerelease
main ──> stable release
```

The release pipeline:

1. Calculates the next version from commit messages.
2. Updates the Android version and changelog.
3. Builds and signs `CopyNote-<version>.apk`.
4. Publishes the APK, detached signature, and release metadata.

Release builds require the configured Android signing keystore and release
secrets. See [docs/releasing.md](docs/releasing.md) for the complete release
process and local verification commands.

Published builds are available from the
[GitHub Releases page](https://github.com/skynight137/app-note/releases).

## Contributing

Development happens on the `dev` branch. For substantial changes, open an issue
before implementation, keep commits focused, use Conventional Commit messages,
and include tests and verification details in the pull request.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the contribution guidelines.

## License

See [LICENSE](LICENSE).