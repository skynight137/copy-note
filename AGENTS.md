# Copy Note — Agent Context

Short, implementation-focused context for working in this repository. Keep
product behavior, requirements, release instructions, and contribution policy
in their canonical documents instead of duplicating them here.

## Canonical references

- Product scope, behavior, privacy, requirements, build, and verification:
  `README.md`
- Documentation index: `docs/README.md`
- Release automation and signing: `docs/releasing.md`
- Contribution workflow: `CONTRIBUTING.md`
- Repository memory (lessons from earlier work, read before touching the
  areas they cover): `.agents/memory/MEMORY.md`

## Toolchain

There is no repo-managed setup script. The local toolchain (JDK 24, Android
SDK platform 37, Node.js/npm for release tooling) is provided by the
operator's environment (toolskit); use the versions in `README.md`
Requirements and do not maintain a second version list here. CI is the
authoritative build/test verification: `build_pull_request.yml` gates on
Spotless (ktfmt, pinned in `app/build.gradle.kts` — bump the pin together
with any local ktfmt CLI), Android lint, unit tests, and the APK build.

## Stack

- **Platform:** Android application, module `app`
- **Language:** Kotlin; Gradle Kotlin DSL
- **UI:** Jetpack Compose with Material 3
- **State:** AndroidX Lifecycle `ViewModel` with Kotlin `StateFlow`
- **Persistence:** app-private encrypted indexed storage through the account
  repository; legacy plaintext database/YAML data is migrated once and YAML/CSV
  remain explicit backup formats.
- **Import/export:** YAML and CSV codecs using Kotlin serialization where
  applicable; codec implementations live in
  `app/src/main/java/com/copynote/app/data`
- **System integration:** Android Storage Access Framework for user-selected
  backup files and an Android clipboard gateway
- **Updates:** GitHub Releases page opened for manual APK downloads
- **Testing:** JVM unit tests under `app/src/test/java/com/copynote/app` and
  Android instrumentation/Compose tests under
  `app/src/androidTest/java/com/copynote/app`
- **Dependency and plugin source of truth:** `gradle/libs.versions.toml`
- **Module/build configuration:** `settings.gradle.kts` and
  `app/build.gradle.kts`

## Project structure

```text
CopyNote/
├── app/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   ├── java/com/copynote/app/
│   │   │   ├── MainActivity.kt
│   │   │   ├── debug/
│   │   │   ├── model/
│   │   │   ├── data/
│   │   │   ├── ui/
│   │   └── res/
│   │       ├── values/strings.xml
│   │       └── xml/
│   ├── src/androidTest/java/
│   ├── src/test/java/
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── gradle/libs.versions.toml
├── scripts/
│   └── generate-keystore.sh
├── docs/
├── build.gradle.kts
├── settings.gradle.kts
├── package.json
└── README.md
```

### Where changes belong

- **Domain model:** `app/src/main/java/com/copynote/app/model/Entry.kt`
- **Local storage and document I/O:**
  `app/src/main/java/com/copynote/app/data/AccountRepository.kt`,
  `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`,
  `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`, and the other
  files in `app/src/main/java/com/copynote/app/data`
- **Serialization formats:**
  `app/src/main/java/com/copynote/app/data/YamlCodec.kt` and
  `app/src/main/java/com/copynote/app/data/CsvCodec.kt`
- **Screen state, validation, persistence coordination, and clipboard
  actions:** `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- **Compose rendering and user interaction:**
  `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt` and
  `app/src/main/java/com/copynote/app/ui/EntryEditorDialog.kt`
- **Application composition root:**
  `app/src/main/java/com/copynote/app/MainActivity.kt`
- **Release-page update action:**
  `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- **Tests:** JVM tests mirror the production package under
  `app/src/test/java/com/copynote/app`; Android instrumentation and Compose
  tests live under `app/src/androidTest/java/com/copynote/app`

## Branches and releases

`dev` is the development/prerelease branch, `main` carries stable releases
via semantic-release (see `docs/releasing.md`). The `dev` → `main` pull
request is opened manually (the "Open a PR to main" workflow is
`workflow_dispatch`-only since 2026-12-31); merging it never deletes `dev`.
Dependabot version updates are off (`open-pull-requests-limit: 0`) and the
Dependabot auto-merge workflow is manual-only and disabled; only the CI
test (build) and Release workflows run automatically.

## Architecture decisions

### 1. Local-first, offline storage

Entries are owned by the device and persisted through an app-private encrypted
SQLite account index. Existing plaintext database data is migrated through a
temporary encrypted database, and legacy `entries.yml` data is migrated once
and retained as a recovery source. There is intentionally no server, cloud
account, or sync layer. YAML/CSV backup access happens only after an explicit
user file picker action.

**Why:** privacy and reliable offline access are core product constraints.
The user-facing security and recovery implications belong in the
`README.md` security/privacy and storage-troubleshooting sections.

### 2. Keep format codecs separate from storage orchestration

`SQLiteAccountRepository` and `AccountDatabase` coordinate the default indexed
local storage path, while the user-selected document boundary handles current
backup I/O. `EntryStore` and `LegacyAccountRepository` remain compatibility
code for the legacy file-backed storage path. `YamlCodec` and `CsvCodec`
encode/decode entry lists independently of Android UI state. Adding a format
should follow the existing `FileFormat` plus codec pattern and include
round-trip tests. Imports always go through `previewImport` and commit the
retained selection; there is no direct-import path.

**Why:** format parsing stays deterministic and testable, while Android
`Context`, `Uri`, and file-provider concerns remain in the data boundary.

### 3. ViewModel owns application state and side effects

`EntryListViewModel` exposes observable state and handles validation, ordering,
CRUD transitions, asynchronous I/O, import/export, clipboard actions, and
sanitized debug events. Compose functions render state and send user intents;
they should not become a second persistence or business-logic layer.

**Why:** the single-screen app remains easy to reason about, and stateful
behavior can be tested without rendering Compose UI.

### 4. Depend on small interfaces at Android boundaries

Storage, clipboard behavior, and dispatchers are injected through narrow
interfaces or constructor parameters. `MainActivity` remains a
small composition root that installs the theme and entry-list screen.

**Why:** Android APIs and asynchronous behavior can be replaced with test
doubles, as demonstrated by the ViewModel and storage tests, without adding a
dependency-injection framework for this small application.

### 5. Treat clipboard handling as a platform capability, not domain state

Copy operations live behind `ClipboardGateway`; the clipboard is never treated
as durable application storage.

**Why:** clipboard contents are controlled by Android and other apps, not by
Copy Note's local entry store.

### 6. Keep build and release policy declarative

Gradle configuration and dependency versions are Kotlin DSL plus the version
catalog. Formatting, lint, tests, packaging, semantic-release, and signing are
configured in the existing build/release files rather than encoded as agent
conventions in this document.

**Why:** one executable source of truth prevents the project context from
drifting away from the build.

## Working rule for future changes

1. Read the relevant canonical reference above before changing documented
   behavior.
2. Preserve the model → data → ViewModel → Compose direction of dependencies.
3. Add or update tests beside the layer whose behavior changed.
4. Update this file only when stack, structure, or an architectural decision
   changes; link to other Markdown documents instead of copying their content.
5. Record durable lessons in `.agents/memory/` and index them in
   `.agents/memory/MEMORY.md`.
