---
name: Gradle shell environment
description: Gradle verification requires loading the repository-managed Java and Android SDK paths in a fresh shell.
---

Source `.bin/env.sh` before invoking Gradle from a fresh shell.

**Why:** The base shell may not expose `java` or `JAVA_HOME`, while the repository-managed JDK and Android SDK are available under `.bin`.

**How to apply:** Run `source .bin/env.sh` before focused tests, full test suites, lint, or other Gradle verification commands.