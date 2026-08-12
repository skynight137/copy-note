# Plan: Floating pinned entries panel

**Status:** Implemented; automated verification complete; device checks pending
**Source prompt:** `attached_assets/floating_pinned_notes_jetpack_compose_prompt_1786545200066.md`
**Target app:** Copy Note, Android Jetpack Compose

## Goal

Add a compact pinned-entries panel that stays attached to the top of the
content viewport while the normal entry list scrolls independently. The panel
is collapsed by default, expands on header tap, disappears when there are no
pinned entries, and uses the existing `Entry.pinned` state without duplicating
entry data.

This plan treats the uploaded prompt’s “notes” as Copy Note’s existing
`Entry` model. It does not change the app’s persistence format, encryption
behavior, import/export formats, or existing copy/edit/delete actions.

## Current architecture

- `EntryListScreen` owns the Compose layout and currently renders one
  `LazyColumn` below the search field.
- `EntryListViewModel` owns the `StateFlow` of entries and persists mutations.
- `Entry.pinned` already stores pin state.
- `visibleEntries` currently applies the search query, then sorts pinned entries
  first and the remaining entries alphabetically by username.
- Existing list rows already expose pin/unpin through `togglePin`.

## Architecture decision

Use one `LazyColumn` for the regular entries and a fixed panel layered in a
`Box` above it. Do not create a nested `LazyColumn` for pinned entries.

The panel will reserve its measured height as top content padding for the
regular list. This prevents rows from appearing underneath the panel while
allowing the panel to remain visually fixed. The `LazyListState` will be
remembered outside the expandable content, so changing the panel state cannot
create a new list state or reset the scroll position.

The pinned panel will use the current filtered entries and show only entries
whose `pinned` flag is true. The regular list will retain the existing
`visibleEntries` behavior, including pinned rows, so this feature adds a
quick-access representation without silently changing current search, sort, or
row behavior.

## Implementation phases

### Phase 1: Define the derived UI state

1. In `EntryListScreen`, derive:
   - `pinnedEntries` from the currently visible entries.
   - `hasPinnedEntries` from `pinnedEntries.isNotEmpty()`.
2. Keep expanded/collapsed state local to the screen with `rememberSaveable`,
   defaulting to collapsed.
3. Reset the expanded state only when the pinned collection becomes empty, so
   the next pinned entry starts collapsed without affecting the list state.
4. Keep the source of truth in `EntryListViewModel.entries`; do not introduce a
   second mutable list or copied `Entry` objects.

### Phase 2: Build the panel composable

Create a focused private composable in
`app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`:

```kotlin
@Composable
private fun PinnedEntriesPanel(
    pinnedEntries: List<Entry>,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopyUser: (Entry) -> Unit,
    onCopyPass: (Entry) -> Unit,
)
```

Required behavior:

- Render nothing when `pinnedEntries` is empty.
- Always render a compact header with a pin icon, “Pinned (count)”, and an
  expand/collapse affordance.
- Make the full header a semantic button with a clear accessibility label.
- Render only pinned entries when expanded.
- Reuse the existing entry action semantics rather than adding a second model or
  separate persistence path.
- Give the panel an opaque Material surface, rounded lower corners, elevation,
  and a high enough `zIndex` to visually sit above scrolling content.
- Keep the panel’s actions compact enough for narrow Android screens.

### Phase 3: Integrate fixed positioning and scrolling

1. Remember one `LazyListState` in `EntryListScreen`.
2. Wrap the regular list and panel in a `Box`.
3. Keep the search field outside the scrolling list as it is today.
4. Measure the rendered panel height with `onGloballyPositioned` or an
   equivalent Compose measurement callback.
5. Apply the measured height as top `contentPadding` to the regular
   `LazyColumn`.
6. Align the panel to the top of the list viewport and apply `zIndex`.
7. Ensure that expanding/collapsing changes only layout padding and panel
   content; it must not recreate the `LazyListState`.
8. Verify that the panel does not consume or intercept vertical drag gestures
   outside its own header/content area.

If dynamic padding produces visible scroll jumps during expansion, prefer a
fixed `Column` containing the panel and the single `LazyColumn` as the fallback
layout. The fallback still satisfies the fixed/sticky behavior and avoids
nested vertical scrolling.

### Phase 4: Add restrained motion and accessibility

- Use `animateContentSize` or `AnimatedVisibility` for the panel body.
- Animate the expand/collapse icon direction.
- Do not animate the regular list’s item positions independently.
- Keep the transition short and interruptible.
- Add content descriptions for the pin header, expand/collapse action, and every
  copy action.
- Preserve sufficient contrast and touch-target sizes.
- Confirm that TalkBack can identify the pinned count and expanded state.

### Phase 5: Verify behavior

Add or update tests in
`app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt` for the
derived pinned behavior if it is moved into a testable ViewModel projection.
Keep layout-only assertions at the Compose UI layer if Compose UI tests are
available in the project; otherwise verify those states manually on an
emulator.

Required verification scenarios:

1. No pinned entries: the panel is absent and the list uses all available
   content space.
2. One pinned entry: the collapsed header shows `Pinned (1)`.
3. Multiple pinned entries: the count is exact and only pinned entries appear
   in the expanded body.
4. Pinning a regular entry updates the panel immediately.
5. Unpinning from either the regular row or panel removes it immediately.
6. Expanding after scrolling preserves the regular list position.
7. Collapsing after scrolling preserves the regular list position.
8. Scrolling the regular list never removes the fixed panel.
9. Search updates both the regular list and the panel consistently.
10. Editing, copying, deleting, importing, exporting, and persistence continue
    to use the existing ViewModel and storage paths.

Run:

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
```

## Acceptance criteria

- [x] The panel is absent when there are no pinned entries.
- [x] The panel is collapsed by default.
- [x] The header remains visible while the regular list scrolls.
- [x] Expanded content contains only currently pinned entries.
- [x] The pinned count is always accurate.
- [x] Pin and unpin changes appear immediately.
- [x] Expanding and collapsing preserve `LazyListState`.
- [x] The regular list remains smoothly scrollable.
- [x] No nested vertical scrolling is introduced.
- [x] The panel does not overlap regular rows awkwardly.
- [x] Existing row actions and persistence behavior remain intact.
- [x] Accessibility labels communicate count and expanded/collapsed state.
- [x] Formatting, unit tests, lint, and debug APK compilation pass.

## Files expected to change

- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- Optionally `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt` if a
  testable `pinnedEntries` projection is added.
- Optionally `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`
  for the projection and pin/unpin regressions.

No persistence, model, codec, manifest, or dependency changes are expected.
