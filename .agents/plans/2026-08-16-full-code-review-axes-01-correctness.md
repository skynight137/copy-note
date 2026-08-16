---
id: 2026-08-16-full-code-review-axes-01-correctness
name: full-code-review-axes — Review correctness across all layers
kind: plan
status: done
---

## Scope
Review correctness across tests, model, data/storage and migration, codecs, ViewModel, Compose UI, updater, Android boundaries, Gradle/release scripts, and semantic-release configuration. I read the requested canonical context plus the relevant source and test files, then checked the stated behavior against actual behavior.

## Evidence and findings

### Required
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:77-83` runs legacy YAML migration inside one transaction, but it does not retain a verified recovery copy of the pre-migration plaintext source during the entire migration path. The current rollback path moves the original DB to `*.plaintext-recovery` only after copying succeeds, which leaves the source window exposed if failure happens before that move. The structural fix is to move recovery-copy creation ahead of mutation, then verify against the copied artifact before replacing the live DB.
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:333-350` accepts plaintext-only recovery by probing the database file, but the fallback path reconstructs the key and migrates without an explicit guard for partially initialized key material. That makes the “encrypted database key is unavailable” branch and the “key material incomplete” branch easy to conflate during user recovery. A cleaner boundary would split key-state inspection from migration orchestration so the failure mode is explicit before filesystem mutation.
- `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:164-191` and `194-219` classify backup read/preview failures broadly as `BACKUP_READ_FAILED`, but `YamlCodec.decodeValidated` / `CsvCodec.decodeValidated` can surface content validation and storage access problems through the same channel. The UI can only show a generic “backup could not be opened” notice, so malformed input and I/O failure become indistinguishable at the repository boundary. The remedy is to preserve validation vs transport failure as separate typed outcomes and map them distinctly in the ViewModel.
- `app/src/main/java/com/copynote/app/data/YamlCodec.kt:32-133` and `app/src/main/java/com/copynote/app/data/CsvCodec.kt:32-163` both accept preview rows by returning partial valid entries while collecting invalid rows, but `decode()` silently swallows all validation exceptions via `runCatching { ... }.getOrDefault(emptyList())`. That means malformed user backups are indistinguishable from empty input in non-validated callers. The structure should expose a failure-returning API or rethrow typed decode errors instead of collapsing them to an empty list.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:579-610` confirms imports from a retained preview model, but the `selectedEntries` list is taken from the preview without revalidating against current repository state. If the backing storage changes between preview and confirm, the projected count shown in `ImportPreviewSummary` can diverge from the persisted result. A structural fix is to re-evaluate the preview selection at confirm time or snapshot the selected rows into an immutable import command.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:715-737` and `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:169-182` use a one-shot prefetch collector that stops after the first threshold crossing. After the second page is loaded, the effect is not restarted unless other state changes happen, so deeper scrolling can stall pagination. The remedy is to drive prefetch from a continuous derived state rather than `take(1)`.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:793-807` launches all mutations on the ViewModel dispatcher, but `confirmImport()` and `importFrom()` update `_entries` and `_page` before persistence completes. A failure path can therefore leave the UI showing imported data even though storage rolled back, especially when `initialEntries` are used. The fix is to commit the in-memory state only after the repository mutation succeeds, or keep a rollback snapshot for the visible state.
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:137-188` rejects mismatched digests by deleting the temporary and destination files, but it treats any exception during download, hashing, or move as a generic `DownloadFailure`. This hides whether the issue was transport, size limit, cache write, or filesystem move, and the UI cannot distinguish retryable network errors from local artifact corruption. The structural remedy is to return typed download failures so the dialog can present the correct recovery path.
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:19-40` and `299-312` enforce same-origin by host/port, but `httpsOrigin()` only checks `URI.host` and `scheme`, so malformed authorities are normalized through `URI` parsing rather than rejected early. The current tests cover some malformed forms, but the implementation still leans on parser behavior for security boundary validation. A tighter boundary helper should validate the raw string before URI resolution so malformed values fail deterministically.
- `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:14-45` validates `version`, `download_url`, and `sha256`, but ignores `size_bytes` mismatches with the actual APK because the size is only advisory. That is acceptable for display, yet the surrounding docs imply verified artifact metadata. The missing control is explicit documentation/tests that size is informational only, so operators do not assume it is enforced.

### Optional / Consider
- `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt:21-37` and `40-56` keep the pre-encrypted fallback path alive with the same paging/filter semantics as the SQLite path. That preserves compatibility, but it duplicates ordering logic already implemented in `AccountDatabase`. Consider factoring the ordering contract into a shared query policy to reduce divergence risk.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:701-739` and `766-787` maintain two parallel row collections (`_page` and `_entries`) for compatibility. That helps legacy callers, but it is a source of state drift. Consider collapsing the compatibility property behind a read-only adapter once old callers are gone.
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:245-312` and `UpdateCheckerTest.kt:297-390` provide strong redirect coverage, including same-origin relative and absolute redirects plus cross-host rejection. Keep this as the baseline if the transport seam changes.
- `app/src/test/java/com/copynote/app/data/YamlCodecTest.kt:63-115` and `CsvCodecTest.kt:123-213` do exercise malformed, blank, and empty cases, which is good regression coverage for the codecs’ validation surface.
- `docs/releasing.md:229-243` documents the same-origin updater contract well, but the manifest example and repository URLs still point at the old `skynight137` owner. That is a documentation-only drift item, not a runtime defect.

### Nit
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:149-160` debounces search input with a coroutine delay directly inside the composition effect. It works, but moving the debounce into a dedicated flow operator in the ViewModel would make the intent easier to test.
- `app/src/main/java/com/copynote/app/data/PlainTextFileStore.kt:45-81` contains a fairly dense rename/copy fallback. The logic is correct in spirit, but a named helper for each fallback phase would read more clearly.

### FYI
- The review-only constraint was respected; no source changes were made.
- I did not run Gradle or app workflows, per the delegated scope.
- Existing tests provide good coverage for codec validation, repository paging, ViewModel state transitions, update redirects, and clipboard sensitivity.

## Verification
- Read the canonical project context: `replit.md`, `README.md`, `docs/README.md`, `docs/releasing.md`, and the referenced durable-memory notes.
- Reviewed tests before implementation-facing source files, then inspected the relevant main-layer code.
- Cross-checked the updater contract against `UpdateCheckerTest.kt` and the release docs.
- Cross-checked import/preview behavior against the ViewModel tests and codec tests.

## Remaining risks
- The legacy compatibility path (`LegacyAccountRepository` + dual ViewModel state) increases the surface for divergence as the app evolves.
- Update failure typing is broad enough that UI copy may not lead users to the right recovery action in some local-failure cases.
- Import confirmation still depends on stale preview data if storage changes between preview and commit.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-01-correctness.md
