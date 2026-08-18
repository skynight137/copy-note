Changed files:
- app/build.gradle.kts
- app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt
- app/src/main/java/com/copynote/app/update/UpdateChecker.kt
- app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt

Commands run and results:
- `source .bin/env.sh && ./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.update.UpdateCheckerTest' --no-daemon` — red before implementation; compilation failed because the artifact-origin constructor parameter and release-track helper did not yet exist.
- `source .bin/env.sh && ./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.update.UpdateCheckerTest' --no-daemon` — initially compiled with one assertion failure in the new signature-origin test; the checker correctly rejected the third-host signature before opening any URL, so the test expectation was corrected.
- `source .bin/env.sh && ./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.update.UpdateCheckerTest' --no-daemon` — green after the correction: 27 tests completed successfully.
- `source .bin/env.sh && ./gradlew :app:spotlessCheck :app:compileDebugKotlin --no-daemon` — green after formatting fixes.
- `source .bin/env.sh && ./gradlew :app:generateReleaseBuildConfig -Pversion=1.0.4 --no-daemon` — green; release generated `stable`, `main`, and the configured GitHub artifact origin.
- `source .bin/env.sh && ./gradlew :app:generateDebugBuildConfig -Pversion=1.0.4 --no-daemon` — green; debug generated `development`, `dev`, and the same configured GitHub artifact origin.
- `git diff --check` — clean before commit.
- `git add app/build.gradle.kts app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/main/java/com/copynote/app/update/UpdateChecker.kt app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt && git commit -m "fix(update): align release tracks and artifact origins"` — passed.

Commit hash:
- 5612cfeeb8c9a17874a108d1eeaba04f2b3d4a78

Concerns:
- No known concerns. Existing same-origin unit fixtures retain the default artifact-origin behavior, and digest, signature, redirect, HTTPS, and typed failure protections remain covered.