---
name: Patch-added file endings
description: The patch helper can create Kotlin files without the terminal newline required by Spotless.
---

Patch-added Kotlin files may pass compilation but fail Spotless only because the
file ends without a newline. Prefer updating an existing formatted file or
verify the new file ending immediately before running the Gradle check.

**Why:** The repository's Spotless gate enforces terminal newlines, and the
patch helper's add-file path can preserve a missing final newline.

**How to apply:** When adding a new Kotlin file, run `git diff --check` and the
Kotlin formatter check before committing; if the add-file path cannot normalize
the ending, fold the focused code into an existing formatted source file.

The same Spotless gate also catches import ordering and Kotlin line wrapping
after edits to existing files, so a successful compile is not sufficient.

**Why:** The repository’s complete verification gate runs formatting checks
before packaging, and those checks can fail independently of compilation.

**How to apply:** Run `./gradlew spotlessApply` before the final
`check :app:assembleDebug` pass when Kotlin sources have changed.
