---
id: 2026-08-17-update-release-supply-chain-hardening
name: Updater and release supply-chain hardening
kind: plan
status: planned
implementation_status: partial
---

# Updater and Release Supply-Chain Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ensure the APK updater verifies the published signature and make release/setup automation fail closed against mutable or ambiguous inputs.

**Architecture:** Keep `UpdateChecker` responsible for manifest/download policy and add detached-signature verification at the same-origin transport boundary. Keep release scripts deterministic and atomic, and keep workflow/setup hardening separate from runtime updater changes so each commit is independently reviewable.

**Tech Stack:** Kotlin/Android `java.security`, GPG-backed release scripts, GitHub Actions, Node.js semantic-release, repository-managed `.bin` toolchain.

**Spec:** `docs/releasing.md`, `.agents/memory/update-release-origin.md`, `.agents/plans/2026-08-16-full-code-review-axes-06-security.md`, and `.agents/plans/2026-08-16-release-review-axes-02-correctness.md`.

## Global Constraints

- Preserve HTTPS, normalized same-origin checks, five-redirect limit, 100 MiB download cap, temporary files, and SHA-256 verification.
- Never embed a private key or secret in source, logs, metadata, or committed workflow files.
- Pin external actions and setup artifacts to reviewable immutable references.
- Do not silently fall back to unsigned APK installation.
- Do not publish or retag a release during implementation verification.

---

## Current reconciliation

- **Task 1 — implemented:** release manifests now require same-origin
  detached-signature metadata and a 40-character fingerprint; the updater
  verifies the downloaded APK's SHA-256 and OpenPGP signature against the
  configured public key/fingerprint before caching it. Signature transport,
  redirect, size, cleanup, and failure paths are covered by focused tests.
- **Task 2 — implemented:** release preparation requires exactly one universal
  APK, signs and validates artifacts before publication, replaces metadata
  atomically, and uses a fixed Node JSON reader. Shell coverage protects the
  zero/multiple artifact, signing failure, malformed metadata, and hostile
  JSON cases.
- **Task 3 — partial:** workflow preflight now validates required keystore/GPG
  inputs, base64 payloads, fingerprint format, and decoded-keystore output
  before setup. Mutable third-party action/setup references and remote skill
  sources are still open hardening work.

Implementation status is based on the current source tree, git history, and
fresh verification, not on the plan artifact's `status` field.

---

### Task 1: Verify detached APK signatures in the updater

**Files:**
- Modify: `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt`
- Modify: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- Modify: `app/src/main/java/com/copynote/app/update/UpdateResult.kt`
- Test: `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`
- Test: `app/src/test/java/com/copynote/app/update/ReleaseManifestTest.kt`
- Update: `docs/releasing.md`

**Interfaces:**
- Manifest validation requires a nonblank same-origin `signature_download_url` and a configured public-key fingerprint or equivalent pinned verification material.
- Update verification returns a distinct signature failure and never caches or installs an APK whose detached signature is absent or invalid.

- [x] **Step 1: Write failing tests** for valid signature, missing signature, invalid signature, cross-origin signature URL, and signature mismatch after an otherwise valid SHA-256 download.
- [x] **Step 2: Run focused update tests** and confirm the new signature cases fail because the current implementation only checks SHA-256.
- [x] **Step 3: Implement signature verification** with a pinned public verification key/fingerprint, same-origin URL enforcement, temporary signature handling, and cleanup on every failure path. Keep the existing digest check.
- [x] **Step 4: Run focused update tests** and inspect that existing redirect/origin tests remain green.
- [x] **Step 5: Commit**:

```bash
git add app/src/main/java/com/copynote/app/update/ReleaseManifest.kt app/src/main/java/com/copynote/app/update/UpdateChecker.kt app/src/main/java/com/copynote/app/update/UpdateResult.kt app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt app/src/test/java/com/copynote/app/update/ReleaseManifestTest.kt docs/releasing.md
git commit -m "fix(update): verify detached APK signatures"
```

### Task 2: Make release artifact generation deterministic and atomic

**Files:**
- Modify: `.github/scripts/prepare-release.sh`
- Modify: `.github/scripts/publish-release-json.sh`
- Modify: `.github/workflows/release.yml`
- Test: `.github/scripts/test-github-repository.sh` or a new shell test beside the existing script
- Update: `docs/releasing.md`

**Interfaces:**
- Prepare fails unless exactly one expected universal release APK exists.
- Manifest/version/artifact metadata is written to temporary files and replaced only after signing and digest/size validation succeed.
- JSON parsing uses a fixed Node program with safely passed arguments, not interpolated executable source.

- [x] **Step 1: Write failing shell tests** for zero/multiple APK candidates, prepare failure before metadata replacement, malformed metadata values, and hostile JSON field content.
- [x] **Step 2: Run the shell tests** and confirm current `find ... | head -1` and interpolated `node -e` paths are permissive.
- [x] **Step 3: Implement exact artifact selection, atomic metadata replacement, safe JSON parsing, and cleanup traps** without changing release filenames or version semantics.
- [x] **Step 4: Run `bash -n`, the shell tests, and local JSON validation**.
- [x] **Step 5: Commit**:

```bash
git add .github/scripts/prepare-release.sh .github/scripts/publish-release-json.sh .github/workflows/release.yml .github/scripts/test-github-repository.sh docs/releasing.md
git commit -m "fix(release): harden artifact publication checks"
```

### Task 3: Fail closed on mutable release infrastructure

#### Progress: early secret validation slice

- [x] Added a workflow preflight that checks every keystore and GPG input
  before processing.
- [x] Added non-printing base64 validation for keystore and GPG payloads,
  fingerprint-format validation, and a non-empty decoded-keystore check.
- [x] Added `.github/scripts/test-release-workflow.sh` to guard validation
  ordering and coverage.
- [ ] Pin third-party actions and setup artifacts, and pin remote skill
  sources.

**Files:**
- Modify: `.github/workflows/release.yml`
- Modify: `scripts/setup.sh`
- Modify: `package.json`
- Modify: `package-lock.json` only through the package manager
- Update: `docs/releasing.md`

**Interfaces:**
- `dev` prerelease behavior is either wired into the workflow with explicit permissions or removed from the documented release contract; do not leave config and workflow contradictory.
- Every third-party action uses a full commit SHA.
- Setup downloads use exact versions and vendor checksums; remote skill installation uses pinned sources.
- Keystore/GPG inputs are validated before decoding/import and temporary secret-derived files are cleaned up.

- [ ] **Step 1: Add static assertions/tests** that fail on mutable action tags, unpinned setup URLs, missing signing/keystore inputs, and undocumented branch behavior.
- [ ] **Step 2: Run the assertions** against the current files and confirm each intended finding is reproduced.
- [ ] **Step 3: Pin actions/tool artifacts, move secret validation before processing, add cleanup traps, and update the release guide with the exact operator contract.**
- [ ] **Step 4: Run shell syntax checks, JSON parsing, `npm ci --include=dev`, and the global Gradle gate.**
- [x] **Step 5: Commit**:

```bash
git add .github/workflows/release.yml scripts/setup.sh package.json package-lock.json docs/releasing.md
git commit -m "chore(security): pin release tooling inputs"
```

## Deferred follow-ons

- Add dependency advisory scanning as a separate, authenticated CI change.
- Replace broad caret ranges only after reviewing semantic-release compatibility and lockfile impact one package at a time.
- Add release signing key rotation documentation without changing the pinned runtime key in the same commit.

FILE_WRITTEN: .agents/plans/2026-08-17-update-release-supply-chain-hardening.md