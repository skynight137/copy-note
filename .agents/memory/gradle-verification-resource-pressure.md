---
name: Gradle verification resource pressure
description: How to distinguish Android Gradle daemon loss from a source or task failure in this workspace.
---

When a combined Android Gradle gate loses its daemon without a task-level
failure, retry the same check with one worker and a bounded Gradle heap before
changing project code or build configuration.

**Why:** This workspace has limited memory and no swap; concurrent lint,
compilation, dexing, and packaging can kill the single-use daemon even when
the code and individual tasks are healthy.

**How to apply:** First inspect the daemon tail and current memory, then use
`--no-daemon -Dorg.gradle.jvmargs='-Xms512m -Xmx2048m -Dfile.encoding=UTF-8'
-Dorg.gradle.workers.max=1` for the verification retry. Report both the
unconstrained failure and constrained result rather than treating daemon loss
as a source failure.