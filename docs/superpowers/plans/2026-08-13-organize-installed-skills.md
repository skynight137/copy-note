# Organize Installed Skills by Owner Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make `init.sh` install the requested skill repositories into owner-scoped,
ignored `.agents/skills` directories while relocating the existing Replit skill
trees and keeping their internal references valid.

**Architecture:** Each external repository is installed in an isolated temporary
project using the `skills` CLI's Codex target, then copied with `rsync` into
`.agents/skills/<owner>`. Existing `.local/skills` and
`.local/secondary_skills` trees are copied into the Replit-owned destinations
and path references are rewritten only in the organized copy.

**Tech Stack:** Bash, `npx skills`, `rsync`, Git, Gradle verification.

**Spec:** User-provided skill installation brief in the current session.

## Global Constraints

- Install exactly `obra/superpowers`, `addyosmani/agent-skills`,
  `affaan-m/everything-claude-code`, and `remotion-dev/skills`.
- Use `.agents/skills/<owner>` for external packages.
- Use `.agents/skills/replit/skills` and
  `.agents/skills/replit/secondary_skills` for existing Replit trees.
- Keep generated skill contents out of Git with `.agents/skills`.
- Do not expose or modify secrets.
- Preserve the existing Android setup and release behavior.
- Finish with syntax checks, installer reconciliation, Gradle verification,
  diff review, and a Conventional Commit.

---

### Task 1: Add owner-scoped skill installation to `init.sh`

**Files:**

- Modify: `init.sh`

**Interfaces:**

- Consumes: the `skills` CLI, `npx`, `rsync`, and the workspace-local
  `.local/skills` trees.
- Produces: populated `.agents/skills/<owner>` directories and a repeatable,
  noninteractive bootstrap.

- [x] **Step 1: Define the requested repositories and installation roots**

  Add arrays/constants for the four repository identifiers, the generated
  skill root, the Replit source roots, and a temporary staging directory.

- [x] **Step 2: Add command checks and cleanup**

  Require `npx` and `rsync`, create the temporary staging directory, and remove
  it with a shell trap on exit.

- [x] **Step 3: Install and synchronize each external repository**

  For each `owner/repository`, run:

  ```bash
  npx -y skills add "$repository" \
    --agent codex --skill '*' --yes --copy
  ```

  Run from that repository's temporary project and synchronize only its
  `.agents/skills` result into `.agents/skills/<owner>/` with
  `rsync -a --delete`.

- [x] **Step 4: Synchronize Replit's existing skill trees**

  Copy `.local/skills` to `.agents/skills/replit/skills` and
  `.local/secondary_skills` to
  `.agents/skills/replit/secondary_skills`, deleting stale files within each
  destination so repeated setup reconciles the trees.

- [x] **Step 5: Rewrite copied Replit references**

  In the organized Replit copy only, replace `.local/skills` with
  `.agents/skills/replit/skills` and `.local/secondary_skills` with
  `.agents/skills/replit/secondary_skills`.

- [x] **Step 6: Run shell checks**

  Run `bash -n init.sh`, inspect the changed installer section, and verify no
  stale installer path references remain in tracked project files.

### Task 2: Protect generated skill directories and update context references

**Files:**

- Modify: `.gitignore`
- Modify: `replit.md`

- [x] **Step 1: Normalize the ignore rule**

  Replace the existing contents-only rule with the explicit directory rule
  `.agents/skills` so the generated owner tree is excluded as requested.

- [x] **Step 2: Document the new skill layout**

  Add a concise linked reference in `replit.md` pointing to `init.sh` and the
  owner-scoped external/Replit destinations without duplicating installer
  behavior.

- [x] **Step 3: Verify ignore behavior**

  Confirm both `.agents/skills` and a nested generated skill file are ignored
  with `git check-ignore`.

### Task 3: Reconcile, compile, review, and commit

**Files:**

- Test/verification only; no additional source files.

- [x] **Step 1: Run the installer workflow**

  Execute `bash init.sh` (or restart the configured `init` workflow) and verify
  all four owners plus the Replit destinations exist.

- [x] **Step 2: Verify organized references**

  Search `.agents/skills/replit` for `.local/skills` and
  `.local/secondary_skills`; expect no matches.

- [x] **Step 3: Compile and check the Android project**

  Run the repository's documented verification:

  ```bash
  source .bin/env.sh
  ./gradlew check :app:assembleDebug
  ```

- [x] **Step 4: Review the complete diff**

  Run `git diff --check`, inspect `git diff`, and confirm generated skill files
  remain untracked/ignored and only intended tracked files are changed.

- [x] **Step 5: Commit using Conventional Commits**

  ```bash
  git add init.sh .gitignore replit.md docs/superpowers/plans/2026-08-13-organize-installed-skills.md
  git commit -m "chore: organize installed skills by owner"
  ```