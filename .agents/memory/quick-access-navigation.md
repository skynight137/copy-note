---
name: Quick access navigation
description: Product behavior for jumping from the pinned Quick access panel into the ordered main account list.
---

Opening a pinned account must clear the active search without replacing the main list with a small surrounding window. Preserve the list ordering and move only the scroll target; if the target is not loaded, load ordered pages through it.

**Why:** Users use Quick access to resume browsing the main list, so a windowed replacement loses the surrounding context and makes scrolling appear to stop after only a few rows.

**How to apply:** Keep already-loaded rows unchanged when they contain the target. Otherwise load from the unfiltered ordered page in bounded chunks, retain pagination after the target, and expose the target index relative to the rendered rows.