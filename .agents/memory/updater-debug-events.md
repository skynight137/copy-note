---
name: Updater debug events
description: Durable logging boundary for diagnosing manual update checks and downloads.
---

The updater's exported app log is assembled from in-memory ViewModel events. Every
user-triggered update check and download must record its request, start, and
terminal result before the log snapshot is taken. Result events should identify
the release version or a bounded failure classification without copying URLs,
credentials, or untrusted server text.

**Why:** A generic update dialog is not enough to diagnose release transport
failures, and an exporter cannot recover events that the updater boundary never
recorded.

**How to apply:** When changing updater states or result variants, add the
corresponding safe event and a ViewModel export regression test. Keep the
metadata and event log credential-free.
