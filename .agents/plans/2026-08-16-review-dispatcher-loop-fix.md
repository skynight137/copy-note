# Review Dispatcher Loop Fix Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Prevent sequential review dispatchers from re-dispatching a failed task forever while preserving durable, cross-session result validation.

**Architecture:** Keep the existing dependency graph and `DONE_IDS` contract. Add an in-run attempt set to each dispatcher that lacks a progress guard; select only runnable, not-yet-attempted tasks, mark the task before invoking the subagent, and report unresolved tasks when the run cannot make further progress. The release review driver already has equivalent progress protection and is not changed.

**Tech Stack:** JavaScript executed as an injected `AsyncFunction` in Replit Code Execution, workspace `readFile`/`shellExec` callbacks, durable Markdown plan files.

**Spec:** User request in the current conversation: sequential ten-axis review, durable plan results, cross-session handoff, and no dispatcher loops.

## Global Constraints

- Review workers write results only to `.agents/plans/*.md`.
- Existing application source, build configuration, release metadata, documentation, and tests remain untouched by review workers.
- Reruns confirm only result files explicitly listed in `DONE_IDS`.
- A failed or invalid worker attempt must not be retried automatically in the same run.
- Verification must include JavaScript syntax/parsing checks, diff inspection, and a conventional commit.

---

### Task 1: Guard sequential review dispatch loops

**Files:**
- Modify: `.agents/plans/2026-08-16/full-code-review-axes.js` — prevent repeated dispatch after a failed task.
- Modify: `.agents/plans/2026-08-16-setup-script-relocation-review.js` — apply the same safety invariant to the older reusable driver.

**Interfaces:**
- Consumes: Existing `TASKS`, `DONE_IDS`, `dependenciesConfirmed`, `report`, and `subagent` callback.
- Produces: At-most-once dispatch per task per run; durable unresolved output for tasks that fail or remain blocked.

- [ ] **Step 1: Add an in-run attempt set**

Initialize `const attempted = new Set();` beside `pending` and `unresolved`.

- [ ] **Step 2: Select only runnable unattempted tasks**

Use:

```js
const task = pending.find(
  (candidate) =>
    !attempted.has(candidate.id) && dependenciesConfirmed(candidate, doneSet),
);
```

- [ ] **Step 3: Mark before dispatch**

Immediately before invoking `subagent`, add:

```js
attempted.add(task.id);
```

This prevents a thrown callback or invalid result from re-entering the same dispatch path.

- [ ] **Step 4: Stop when no new task can run**

Retain the existing unresolved-task reporting, but include the attempted task ids in the no-runnable diagnostic so a failed task is not misreported as an unresolved dependency.

- [ ] **Step 5: Verify the changed drivers**

Run:

```bash
node --check <temporary-commonjs-wrapper>
git diff --check
```

Because the drivers use injected callbacks and top-level `await`, parse them through an `AsyncFunction` constructor in a temporary Node check rather than executing the plan or dispatching workers.

- [ ] **Step 6: Review the diff and commit**

Confirm only the two dispatcher files and this plan changed, then commit:

```bash
git add .agents/plans/2026-08-16-full-code-review-axes.js \
  .agents/plans/2026-08-16-setup-script-relocation-review.js \
  .agents/plans/2026-08-16-review-dispatcher-loop-fix.md
git commit -m "fix(review): stop sequential dispatcher retry loops"
```

**Acceptance criteria:**

- A worker that throws or returns an invalid result is attempted once and recorded as unresolved.
- A dependent task is not dispatched until its dependency has a validated durable result.
- Rerunning after updating `DONE_IDS` resumes at the next confirmed task.
- No application, release, or documentation files are changed.

FILE_WRITTEN: .agents/plans/2026-08-16-review-dispatcher-loop-fix.md
