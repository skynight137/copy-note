# Validation plan: prevent password exposure after copying

**Status:** Automated verification complete; device matrix pending
**Parent plan:** `.agents/plans/2026-08-12-prevent-password-exposure-after-copying.md`

## Automated tests

### Copy classification

- Copying a username calls the clipboard gateway with normal sensitivity.
- Copying a password calls the gateway with password sensitivity.
- Both copy actions still update only the selected entry’s `lastUsedAt`.
- Both copy actions still persist the updated entry list and show `Copied`.
- Fake clipboard assertions never expose the fixture password in diagnostic
  output.

### Cleanup scheduling

- A password copy schedules one cleanup callback.
- A username copy schedules no password cleanup.
- A cleanup clears the clipboard when the original clip is still current.
- A cleanup does nothing after another password is copied.
- A cleanup does nothing after a username is copied.
- A cleanup does nothing after an external clipboard replacement.
- Two stale callbacks cannot clear the newest clipboard value.
- Cleanup failures are contained and do not crash the ViewModel.

### Platform metadata

- The Android implementation uses the sensitive clipboard metadata only on
  supported API levels.
- API 26–27 take the compatible path without loading unavailable APIs.
- Username clips do not receive the password-sensitive marker.

## Manual device matrix

### Older Android

On API 26–27:

1. Copy a username and paste it into a safe test field.
2. Copy a password and paste it into a safe test field.
3. Confirm the existing copy flow remains functional.
4. Confirm the delayed cleanup does not replace a newer clipboard value.
5. Confirm leaving and reopening the screen does not cause a stale callback to
   clear unrelated clipboard content.

### Android 13 or newer

On API 33+:

1. Copy a password.
2. Inspect the system clipboard preview behavior.
3. Confirm the password is treated as sensitive by the platform path.
4. Copy unrelated text from another app before the cleanup delay ends.
5. Confirm the app does not clear the unrelated text.
6. Copy a username after a password and confirm the password cleanup does not
   clear the username.

### User experience and privacy

- The confirmation remains concise and does not display the copied value.
- Password cleanup does not interrupt typing or scrolling.
- Copy, edit, pin, delete, import, export, and persistence still work.
- No credentials appear in the exported debug log.
- Documentation accurately explains that clipboard history may be controlled by
  Android or other apps and is outside the app’s control.

## Verification command

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
```

## Completion evidence

Automated verification completed on August 12, 2026:

- Copy classification, delayed cleanup, stale callbacks, username invalidation,
  and clipboard inspection failure handling are covered by JVM tests.
- `./gradlew check :app:assembleDebug --no-daemon --stacktrace` passed,
  including Spotless, unit tests, lint, and debug APK assembly.

Still pending:

- API levels used for manual checks.
- Confirmation that username copying remains unchanged on device.
- Confirmation that no newer clipboard value was cleared on device.
