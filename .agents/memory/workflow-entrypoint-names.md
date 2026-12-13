---
name: Workflow entrypoint names
description: Workflow names and documented commands must stay synchronized when either is renamed.
---

When a workflow or script is renamed, update all live callers and documented
commands in the same change. Decide explicitly whether old entrypoints remain
supported or are retired.

**Why:** A workflow can remain configured while a documented command silently
targets a removed name, and an undocumented compatibility assumption can leave
callers on a retired path.

**How to apply:** Treat workflow names, documented commands, and any
intentionally retained or retired entrypoints as one reference set during any
bootstrap or release workflow rename.