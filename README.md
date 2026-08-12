# Copy Note

Copy Note is a local, offline Android account list for storing user and
password entries. It provides a searchable list, pinning, one-tap copy
actions, password reveal, and YAML/CSV import and export.

Entries are persisted in encrypted app-private storage using Android Keystore
backed AES-GCM encryption. Explicit YAML and CSV exports remain plaintext
backups under the user's control.

## App behavior

- Entries save automatically to encrypted local storage.
- Legacy `entries.yml` data is migrated on first load.
- Entries can be searched, edited, pinned, copied, and deleted.
- Passwords are masked until the reveal action is selected.
- YAML and RFC 4180 CSV files can be imported by replacing or merging the list.
- YAML and CSV exports use Android's Storage Access Framework.

## Build locally

The repository-managed toolchain is installed by `init.sh`:

```bash
./init.sh
source .bin/env.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to:
`app/build/outputs/apk/debug/CopyNote-debug.apk`.

## Releases

Releases use semantic-release and Conventional Commits:

```text
dev  ── releasable commit ──> prerelease
main ── stable release ─────> release
```

Semantic-release updates the version metadata and changelog, builds the
signed `CopyNote-<version>.apk`, publishes the GitHub release, and updates
`app-release.json`. Do not hand-edit release versions or push release tags.
See [docs/releasing.md](docs/releasing.md) for signing and verification
details.

## Documentation

- [Documentation index](docs/README.md)
- [Release configuration](docs/releasing.md)
- [Contribution guidelines](CONTRIBUTING.md)

## License

Copy Note is distributed under the [GNU General Public License v3.0](LICENSE).
See [NOTICE](NOTICE) for additional origin-identification terms.