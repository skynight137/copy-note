---
name: Compose account list performance
description: Tradeoffs for keeping large local account navigation responsive.
---

Use Compose `LazyColumn` for the account list rather than introducing
`RecyclerView`; virtualization is already provided by the Compose list, while
the primary scalability boundary is bounded repository pages and query work.

**Why:** Replacing the list widget would not address database scans, repeated
search requests, or duplicate prefetches, and would add interop complexity.

**How to apply:** Keep search input debounced at the UI boundary, trigger only
one near-end page request at a time, use stable row keys/content types, and
never widen the rendered state to the full account collection.