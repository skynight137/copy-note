# Base App

Base App is a minimal Android Compose starter template with a built-in release
update check. It is designed to be copied and adapted for a new application.

## What is included

- A neutral Jetpack Compose starter screen
- Semantic-versioned release metadata
- An HTTPS update manifest checker
- Visible loading, current, available, and error states
- Generic semantic-release automation
- Crowdin synchronization for Android strings

## Build locally

The repository-managed toolchain is installed by `init.sh`:

```bash
./init.sh
source .bin/env.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

## Configure a copied project

See [docs/releasing.md](docs/releasing.md) for the values to change when
adapting this template, including the application ID, update manifest URL,
repository ownership, Crowdin project, and signing configuration.

## Documentation

- [Documentation index](docs/README.md)
- [Release configuration](docs/releasing.md)
- [Contribution guidelines](CONTRIBUTING.md)

## License

Base App is distributed under the [GNU General Public License v3.0](LICENSE).
See [NOTICE](NOTICE) for additional origin-identification terms.