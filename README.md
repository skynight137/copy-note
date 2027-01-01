# Copy Note

Copy Note is a private, offline Android app for keeping account details
available when you need to copy them quickly. Entries can be searched, pinned,
edited, copied one field at a time, and backed up through YAML or CSV files.

> Copy Note stores data locally. It does not provide cloud sync or an online
> account service.

## Features

- Add, edit, and delete entries without preparing an import file.
- Search account numbers or usernames by prefix. The local index keeps searches
  bounded and responsive for large collections.
- Pin important entries to the Quick access panel without changing their
  position in the main list.
- Copy usernames or passwords with one tap.
- Mask passwords until they are explicitly revealed.
- Use the Quick access panel to keep frequently switched accounts together.
  Pin each account once with the pin button, then tap **Open** to jump to it or
  **User**/**Pass** to copy credentials without searching. Opening an account
  clears the search, preserves the main list and its ordering, and moves the
  scroll target to that account on every Open tap so you can continue to the
  next account. Pinning or unpinning also keeps the loaded list window in place.
  The panel stays at the top of the screen and marks the account most recently
  used.
- Import YAML or CSV files with replace or merge behavior.
- Validate backup previews and reject malformed, empty, or oversized input
  instead of silently treating it as an empty import.
- Export YAML or CSV files through Android's file picker.
- Export a credential-free app log for troubleshooting through the labeled
  **Export app log** action. The log includes safe package, build, device, and
  release-page metadata.
- Open the repository's GitHub Releases page from **Open release page** in the
  More actions menu to download and install updates manually.
- Report a bug from **Report Issues** in the More actions menu; it opens the
  GitHub bug form with the app version and device prefilled.
- Keep entries in app-private local data between app launches.

## Security and privacy

- Entries remain in app-private local storage.
- Internal storage uses an app-private indexed SQLCipher database. Its database
  passphrase is wrapped by an Android Keystore key and is never stored in
  plaintext preferences. Existing `accounts.db` data is migrated in place only
  after row verification, with a temporary recovery copy retained during the
  replacement.
- If Android Keystore key material is invalidated or the app is uninstalled,
  encrypted local data may be unrecoverable. Export a YAML or CSV backup before
  making device or app-data changes.
- Copied usernames and passwords are marked as sensitive clipboard content so
  Android can suppress them from clipboard previews and history where supported.
- YAML and CSV files explicitly exported by the user are plaintext backups.
- Copy Note does not send entries to a server or log credential values. The
  optional app log contains labeled package, version, build, update-channel,
  release-page, device, and ABI metadata plus sanitized error details only.
  Device fields are normalized and bounded; release-page credentials, query
  values, and fragments are removed before logging.

## Troubleshooting local storage

- Restarting the app is safe and does not reset or replace local data.
- If local entries cannot be opened, use the **Import backup** action and choose
  a YAML or CSV backup.
- If the Android Keystore key is lost or invalidated, the encrypted local
  database cannot be regenerated safely. Restore from an explicit backup
  instead; the app will not silently replace the database key.
- Exported YAML and CSV files are plaintext. Protect them like any other
  credential backup.
- If support asks for diagnostics, use **Export app log** in the top bar and
  share only the resulting log file.
- To update the app, open **Open release page**, download the desired APK from
  GitHub Releases, and follow Android's installer prompts.
- Clearing app data or uninstalling the app removes the app-private entries.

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
./gradlew check :app:assembleDebug
```

The test suite covers:

- YAML and CSV round trips.
- App-private local storage persistence.
- Entry ordering, search, copy state, import, and persistence transitions.
- Add, edit, delete, and Android ViewModel construction behavior.
- Encrypted account-database migration and release-page update navigation.
- Compose UI smoke coverage for the empty state and accessible entry actions.

Run the Android instrumentation and Compose tests with a connected device or
emulator:

```bash
./gradlew :app:connectedDebugAndroidTest
```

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
4. Publishes the APK, detached signature, and release metadata to GitHub.

Use **Open release page** in the app's More actions menu to open the GitHub
Releases page for manual update downloads. Android handles the APK installation
and package-signature checks.

Release builds require the configured Android signing keystore and release
secrets. See [docs/releasing.md](docs/releasing.md) for the complete release
process and local verification commands.

Published builds are available from the GitHub Releases page for the repository
declared by `release.repository` in `gradle.properties`.

## Contributing

Development happens on the `dev` branch. For substantial changes, open an issue
before implementation, keep commits focused, use Conventional Commit messages,
and include tests and verification details in the pull request.

See [CONTRIBUTING.md](CONTRIBUTING.md) for the contribution guidelines.

## License

See [LICENSE](LICENSE).
