---
id: 2026-08-15-copy-note-sequential-code-review-03-scalability
name: copy-note-sequential-code-review — Scalability findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Scalability review.
tags: [code-review, 03-scalability]
---

**Scope:** repository HEAD `cd2154a` on branch `chore/sequential-code-review`, with focus on updater redirect handling, SQLCipher/encrypted-storage migration, backup recovery, release metadata, and associated tests. Preserved awareness of the pre-existing local `init.sh` edit enabling the addyosmani skill repository; not reviewed as a finding.

**Axis:** Scalability

**Verification:**
- Reviewed repository contracts and relevant callers/boundaries in `README.md`, `docs/releasing.md`, `app/build.gradle.kts`, `gradle/libs.versions.toml`, `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`, `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt`, `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`, `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`, `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt`, `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`, and the associated tests under `app/src/test/java/com/copynote/app` and `app/src/androidTest/java/com/copynote/app`.
- No build/test commands were run for this review-only task.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| S-01 | HIGH | `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:177-182`, `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:194-218`, `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:233-259` | Backup import and export read each selected document into a single in-memory `String`. Large YAML/CSV backups scale poorly in memory and can fail on bigger credential sets even though the persistence layer is otherwise indexed and paged. | Stream decode/encode for backup formats, or enforce an explicit backup size ceiling with a user-facing error before allocating the full document text. | `importFrom()` and `previewImport()` call `reader.use { it.readText() }`; `exportTo()` writes the full generated text through a single writer call path. That makes backup operations proportional to entire file size, not row count. | required |
| S-02 | MEDIUM | `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:240-263`, `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt:21-38` | Offset pagination is implemented with `LIMIT ? OFFSET ?` after ordering. As the collection grows, deep page requests become increasingly expensive because SQLite still has to advance through skipped rows. | Prefer keyset/cursor pagination for next-page retrieval, or cap supported page depth and force search narrowing for very large collections. | `queryEntries()` feeds raw `OFFSET` into SQL, and the legacy in-memory repository mirrors the same drop/take pattern. This is acceptable for current pages but degrades with large offsets. | recommended |
| S-03 | MEDIUM | `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:146-162`, `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:228-238`, `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:365-398` | Opening a bookmarked account counts all preceding rows to compute the target index, which is linear in the number of matching accounts. For large datasets this can delay quick-access jumps and block the UI longer than the bounded window suggests. | Store and index a stable sortable position column, or compute the bookmark window directly from indexed keys so the target row does not require counting all prior matches. | `countBefore()` performs a count query over rows before the target, then `openWindow()` uses that result to derive the window start. The UI requests this path whenever a user opens an entry. | required |
| S-04 | LOW | `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:127-162`, `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:579-657` | Bulk import uses `Sequence` inputs but materializes imported rows into lists in the ViewModel for some paths, and persists them inside one transaction. That is fine for current sizes, but very large imports can still monopolize the single write path and delay other mutations. | If larger imports are expected, chunk writes and expose progress or cancellation between chunks. | `replaceAll()`/`appendAll()` run entire imports inside a single transaction, and `EntryListViewModel` sometimes converts imported data to `List` before passing it down, especially in preview-retained paths. | accepted-risk |

No additional scalability findings were found for this scope.
