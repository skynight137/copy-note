---
name: Review plan status semantics
description: Distinguishes completion of an agent-generated review artifact from completion of the implementation work it recommends.
---

For review dispatchers that require `kind: plan` and `status: done`, interpret
`status: done` as “the assigned report or plan artifact was written and
verified.” It is not an implementation-completion signal.

**Why:** Review plans can be generated before remediation commits exist, and a
single artifact status otherwise makes an unfinished implementation look
complete.

**How to apply:** Reconcile implementation separately using the current source
tree, `git log`, and focused verification. Track implementation as planned,
partial, implemented, or verified in the current remediation ledger. Preserve
historical review evidence instead of rewriting it to match later commits.