---
name: Gradle shell environment
description: Gradle verification needs the operator-provided JDK/Android SDK on PATH; there is no repo-managed setup script.
---

The repository has no setup script and no `.bin/env.sh` (removed with the
Replit-era bootstrap). The local toolchain (JDK 24, Android SDK platform 37)
comes from the operator's environment (toolskit).

**Why:** A fresh shell may not expose `java` or `JAVA_HOME`, and there is no
repo-local fallback to source anymore.

**How to apply:** Confirm `java -version` and the Android SDK location before
focused tests, full test suites, lint, or other Gradle verification commands.
When the local toolchain is unavailable, CI (`build_pull_request.yml`) is the
authoritative verification.
