# Validation plan: floating pinned entries panel

**Status:** Automated verification complete; device checks pending
**Parent plan:** `.agents/plans/2026-08-12-floating-pinned-entries-panel.md`

## Purpose

Validate the pinned panel as a fixed Compose layer without regressing existing
entry management, persistence, search, or import/export behavior.

## Test matrix

### State and content

- Empty pinned set hides the panel completely.
- One pinned entry renders the correct count.
- Multiple pinned entries render every pinned entry exactly once in the panel.
- Unpinned entries never appear in the expanded panel.
- The regular list retains the current entry ordering and search behavior.

### Interaction

- Header tap expands the panel.
- Header tap again collapses the panel.
- The expand/collapse affordance and accessibility state update together.
- Pinning a row updates the panel without reopening the screen.
- Unpinning a row removes the panel entry without deleting the underlying entry.
- Copy actions from the panel update the same entry’s `lastUsedAt` metadata.

### Scrolling and layout

- Scroll the regular list before expanding; the first visible regular entry and
  offset remain stable after expansion.
- Collapse after scrolling; the same regular-list position remains visible.
- Scroll with the panel collapsed and expanded; the header remains fixed.
- Confirm regular rows are not hidden behind the panel’s opaque surface.
- Confirm no nested vertical scroll container is introduced.
- Confirm the panel remains usable on a narrow viewport and with large font
  settings.

### Regression coverage

- Add, edit, delete, pin, copy, import, and export continue to work.
- Entries still reload from app-private storage after an app restart.
- YAML and CSV formats remain unchanged.
- `./gradlew check :app:assembleDebug` passes.

## Manual device checks

Run on at least one Android emulator or device:

1. Add enough entries to require scrolling.
2. Pin several entries.
3. Scroll the regular list to a non-zero position.
4. Expand and collapse the panel repeatedly.
5. Pin and unpin entries while the list is scrolled.
6. Search for a subset of entries and confirm the panel follows the chosen
   filtering rule.
7. Rotate or recreate the activity if supported by the current screen state and
   confirm the intended collapsed state and list position behavior.
8. Test TalkBack or accessibility inspection for the header and actions.

## Completion evidence

Automated verification completed on August 12, 2026:

- The fixed panel uses one regular `LazyColumn` and a remembered
  `LazyListState`; no nested vertical scrolling was introduced.
- Search-filtered pinned content, collapsed/expanded state, copy actions, and
  pin/unpin callbacks are wired to the existing ViewModel.
- `./gradlew check :app:assembleDebug --no-daemon --stacktrace` passed,
  including Spotless, unit tests, lint, and debug APK assembly.

Still pending:

- Device observations for empty, collapsed, expanded, scrolled, filtered, and
  pin/unpin states.
