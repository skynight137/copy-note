---
id: 2026-08-15-copy-note-sequential-code-review-01-correctness
name: 2026-08-15-copy-note-sequential-code-review — Correctness findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Correctness review.
tags: [code-review, 01-correctness]
---

**Scope:** Reconciled the original correctness review against the current `dev` checkout, including the updater trust-boundary and Compose prefetch changes recorded in commits `3b45497`, `ff27a55`, `c9912e6`, and `fc28aca`, plus the current source, tests, plans, memory, and release configuration.

**Axis:** Correctness

**Verification:** Re-read the affected updater and prefetch implementations/tests; ran `source .bin/env.sh && ./gradlew check :app:assembleDebug` and the focused updater/prefetch/ViewModel tests successfully. The current build reports `BUILD SUCCESSFUL`.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| COR-01 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:264-278` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt:304-330` | Redirect handling previously checked only HTTPS and could cross to another HTTPS host. | Enforce the normalized configured origin for every resolved redirect and cover same-origin and cross-host cases. | Resolved by `resolveHttpsRedirect(..., allowedOrigin)` and `HttpUrlConnectionTransport.open(..., allowedOrigin)`; the cross-host redirect test confirms the foreign host is not opened. | resolved |
| COR-02 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:78-105` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt:92-142` | Manifest-provided download URLs previously accepted arbitrary HTTPS origins, weakening update provenance. | Bind manifest/download URLs to the normalized configured release origin and test foreign-host rejection before transport access. | Resolved by `matchesUpdateOrigin`; the foreign-host manifest/download tests pass and the injected transport is not opened for a rejected URL. | resolved |
| COR-03 | LOW | `app/build.gradle.kts:48-69` | Debug builds hardcode a GitHub raw manifest on the `dev` branch, so any accidental branch change or remote edit affects in-app update discovery during debugging. This is intentional for release testing, but it is still a correctness risk if the branch content drifts from expected test metadata. | Keep debug update discovery pointed at a dedicated test manifest or test host distinct from production and shared branches. | `debug` build type injects `https://raw.githubusercontent.com/skynight137/copy-note/dev/app-release.json` while the app requests update metadata over the network. | accepted-risk |

No additional correctness findings were identified in the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-01-correctness.md
