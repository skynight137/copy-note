# Plan: Prevent password exposure after copying

**Status:** Implemented; automated verification complete; device matrix pending
**Task panel:** #1 — Prevent password exposure after copying
**Target app:** Copy Note, Android Jetpack Compose

## Goal

Reduce the time a copied password remains available in the Android clipboard
without breaking the existing one-tap copy flow.

Username copying should remain available as it is today. Password copying
should be marked as sensitive where the Android version supports it and should
be cleared after a short delay when the copied value is still the current
clipboard value.

This is a best-effort privacy improvement. It must not claim that the app can
control clipboard history, keyboard history, screenshots, or clipboard behavior
owned by another app or by the Android system.

## Current implementation

- `ClipboardGateway` in
  `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt` exposes one
  `copy(context, label, text)` method.
- `AndroidClipboardGateway` writes `ClipData.newPlainText(...)` directly to the
  system clipboard.
- `copyUser` and `copyPass` both call the shared `copyField` helper.
- Every successful copy updates the entry’s `lastUsedAt`, persists the entry
  list, and shows the existing `Copied` notice.
- `EntryListViewModelTest` uses `FakeClipboard`, so clipboard behavior can be
  tested without a device.

## Privacy and compatibility requirements

- Never log, persist, or include the password in a user-facing message.
- Keep username copying unchanged except for the new explicit sensitivity
  classification.
- Do not clear the clipboard if the user or another app has replaced the
  copied password.
- A newer password copy must invalidate the cleanup responsibility of an older
  password copy.
- Keep the current minimum SDK of 26.
- Use Android’s sensitive clipboard metadata on API levels that support it, but
  retain the timed cleanup guard for compatible older versions.
- Do not require a new dependency, database, authentication system, or
  persistence format.
- Do not block the UI while copying or cleaning the clipboard.

## Architecture decision

Keep the existing `ClipboardGateway` seam and make sensitivity explicit rather
than creating a second clipboard implementation.

Use a small value such as `ClipboardSensitivity.NORMAL` or
`ClipboardSensitivity.PASSWORD` in the gateway API. The Android implementation
will:

1. Create the clipboard item as it does today.
2. Mark password content as sensitive using the platform-supported clipboard
   metadata on newer Android versions.
3. Capture an internal, non-sensitive identity for the clipboard item so a
   delayed cleanup can compare the current clipboard before clearing it.
4. Schedule cleanup using an application/main-thread scheduler owned by the
   clipboard gateway, not `viewModelScope`. This allows cleanup to remain
   effective if the ViewModel is destroyed while the app process remains alive.
5. Clear only when the current clipboard still matches the item created by this
   gateway. If matching is unavailable or the clipboard has changed, do
   nothing.

The cleanup delay should be a short internal constant, initially 60 seconds,
and should be easy to adjust after device testing. The implementation must
avoid replacing a user’s newer clipboard content with an empty value.

## Implementation phases

### Phase 1: Add explicit copy sensitivity

Update:

- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

Tasks:

1. Add a small sensitivity type or equivalent boolean to the clipboard seam.
2. Update `copyUser` to pass normal sensitivity.
3. Update `copyPass` to pass password sensitivity.
4. Preserve the shared `copyField` behavior for timestamps, persistence, and
   the `Copied` notice.
5. Update `FakeClipboard` to record whether each copy was normal or sensitive.

### Phase 2: Mark sensitive clipboard content

Update the Android clipboard implementation in
`app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`, or extract it to
a focused clipboard file if that improves testability.

Tasks:

1. Keep the existing label and plain-text clipboard behavior.
2. On supported Android API levels, set the platform sensitive-content
   metadata before publishing the password clip.
3. Guard all newer API calls with the appropriate SDK checks.
4. Keep API 26–27 behavior functional without reflection or a new dependency.
5. Ensure the sensitive flag is applied only to passwords, never usernames.

### Phase 3: Add guarded delayed cleanup

Tasks:

1. Introduce an injectable cleanup scheduler or clock seam for JVM tests.
2. Schedule cleanup only for password copies.
3. Give each scheduled cleanup a unique internal token.
4. Before clearing, verify that the clipboard still contains the exact clip
   created by this gateway.
5. If another password, username, or external app has changed the clipboard,
   leave it untouched.
6. Make duplicate or stale cleanup callbacks harmless.
7. Use an API-compatible clear operation for the supported minimum SDK.
8. Cancel or no-op pending cleanup when the gateway is no longer usable, while
   ensuring no callback can clear an unrelated later clipboard value.

### Phase 4: Update user-facing documentation

Update:

- `README.md`
- `replit.md` if the clipboard behavior is described there

Document that:

- Password copying is temporary and the app attempts to clear its clipboard
  value after a short delay.
- Android or other apps may still maintain clipboard history or previews.
- Users should avoid copying passwords on shared or untrusted devices.
- Username copying remains available normally.

Do not include password examples, clipboard contents, or implementation tokens
in logs or documentation.

### Phase 5: Verify the change

Run the JVM suite, lint, formatting, and debug build:

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
```

Perform device checks on at least one API 26–32 device/emulator and one API
33+ device/emulator.

## Acceptance criteria

- [x] `copyPass` marks clipboard content as sensitive.
- [x] `copyUser` remains available and is not marked as a password.
- [x] Password clipboard content is scheduled for cleanup after the configured
      delay.
- [x] Cleanup does not overwrite a newer clipboard value.
- [x] Cleanup does not clear a username or external-app clipboard value.
- [x] Multiple rapid password copies leave only the newest value eligible for
      cleanup.
- [x] No password appears in logs, notices, persisted data beyond the existing
      entry storage, or test diagnostics.
- [x] Existing `lastUsedAt`, persistence, and `Copied` behavior remains intact.
- [x] API 26 remains supported.
- [x] Supported newer Android versions expose sensitive clipboard metadata.
- [x] README privacy guidance reflects the best-effort behavior.
- [x] Formatting, unit tests, lint, and debug APK compilation pass.

## Expected files

- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`, or a new
  focused clipboard implementation file.
- `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`
- Potentially a new clipboard-focused JVM test file.
- `README.md`
- Potentially `replit.md`

No changes are expected to `Entry`, local storage, YAML/CSV codecs, or the
Android manifest.
