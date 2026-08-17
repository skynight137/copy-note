---
name: Backup import contract
description: Safety and consistency invariants for user-selected YAML and CSV backups.
---

Backup imports are user-provided plaintext and must fail closed: malformed
input is distinct from an empty backup, required `user` and `pass` values are
validated, and document/row ceilings protect memory and replacement safety.
Interactive confirmation must use the same validated preview snapshot rather
than silently reparsing with different rules.

**Why:** Treating malformed or oversized input as empty can destroy existing
data during replace imports or exhaust the app while parsing.

**How to apply:** Preserve typed validation reasons, bounded parsing, password-
free summaries, and preview/confirm consistency when changing codecs,
repositories, migration, or ViewModel import flows. Keep deprecated direct
import paths isolated until they are removed.