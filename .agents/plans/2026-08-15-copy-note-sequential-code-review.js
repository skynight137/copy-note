// ============================================================================
// PLAN: .agents/plans/2026-08-15-copy-note-sequential-code-review.js
//
// Resumable ten-axis review of the current Copy Note checkout.
// Run this file in a Code Execution block. Update DONE_IDS only after
// validating the durable result files.
// ============================================================================

const WORKSPACE = process.env.REPLIT_WORKSPACE || process.cwd();
const PLAN_ROOT = ".agents/plans";
const PLAN_DIR = `${WORKSPACE}/${PLAN_ROOT}`;
const DATE = "2026-08-15";
const SLUG = "copy-note-sequential-code-review";
const MODE = "sequential";
const DONE_IDS = [
  "01-correctness",
  "02-performance",
  "03-scalability",
  "04-infra-fit",
  "05-library-hygiene",
  "06-security",
  "07-data-concurrency",
];
const FINAL_DONE = false;

const PROJECT_CONTEXT = `
## Project context
Stack: Android application; Kotlin 2.4.10; Gradle Kotlin DSL; Jetpack Compose
Material 3; AndroidX ViewModel/StateFlow; app-private SQLCipher-backed SQLite
storage; JVM unit tests and Android instrumentation tests; Node/npm release
tooling. Primary verification is:
source .bin/env.sh && ./gradlew check :app:assembleDebug
plus git diff --check and release JSON/config parsing.

Review scope: the complete current checkout at HEAD 5d9251b on branch
chore/sequential-code-review. The branch contains the resumable review
dispatcher, the reconciled plan, the validated Performance result, and the
historical Correctness and Scalability result files from the prior
reconciliation. The tracked working tree is clean; .bin/ is generated and
ignored, and the addyosmani skill repository entry in init.sh is already
committed and is part of the current checkout. Review the whole app and
repository contracts,
paying particular attention to the latest updater redirect fix and the
preceding SQLCipher/encrypted-storage migration, backup recovery flow, release
metadata, and tests. This is a review-only run: do not modify application
source.

Reconciled references: replit.md#stack, replit.md#project-structure,
README.md, CONTRIBUTING.md, docs/releasing.md, .releaserc,
gradle/libs.versions.toml, app/build.gradle.kts, .bin/env.sh, and the current
.agents/plans implementation plans for encrypted storage, safer backup recovery,
and signed app updates. Relevant memory topics are
.agents/memory/patch-file-newline.md and
.agents/memory/compose-account-list-performance.md.

Relevant source scope: app/src/main/java/com/copynote/app, app/src/main/res,
app/src/test/java, app/src/androidTest when present, app/build.gradle.kts,
build.gradle.kts, settings.gradle.kts, gradle/libs.versions.toml,
app-release.json, .releaserc, package.json/package-lock.json, README.md,
SECURITY.md, NOTICE, docs/, .github/, and .bin/.

Verified baseline at current reconciliation: generated .bin/env.sh was
bootstrapped successfully and the tracked working tree was clean;
release JSON/config parsing, shell syntax, and git diff --check passed. The
documented source .bin/env.sh && ./gradlew check :app:assembleDebug command was
run and failed at :app:spotlessKotlinCheck because
app/src/main/java/com/copynote/app/update/UpdateChecker.kt and
app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt have formatting
violations. Do not claim a clean build unless it is rerun successfully. The
existing 2026-08-15-copy-note-sequential-code-review-02-performance.md result
was validated against the plan contract before this run and remains the only
confirmed DONE_IDS entry; the older Correctness and Scalability files must be
revalidated against this checkout before aggregation.
`;

const AXES = [
  ["01-correctness", "Correctness", "bugs, edge cases, incorrect assumptions, regressions"],
  ["02-performance", "Performance", "bottlenecks, unnecessary work, latency, memory, hot paths"],
  ["03-scalability", "Scalability", "failure or degradation under growth, concurrency, larger inputs"],
  ["04-infra-fit", "Infrastructure", "existing project wiring, boundaries, and operations"],
  ["05-library-hygiene", "Library hygiene", "dependencies, supported APIs, versions, and usage"],
  ["06-security", "Security", "input handling, auth, secrets, injection, SSRF, XSS, abuse"],
  ["07-data-concurrency", "Data integrity and concurrency", "atomicity, idempotency, races, ordering, retries"],
  ["08-observability", "Observability", "logs, metrics, traces, alerts, diagnostics, failure visibility"],
  ["09-maintainability", "Maintainability", "coupling, cohesion, change risk, duplication, architecture"],
  ["10-readability", "Readability", "naming, control flow, local comprehension, cognitive load"],
];

const fs = await import("node:fs/promises");
const path = await import("node:path");
const { fileURLToPath, pathToFileURL } = await import("node:url");
const finalOutput = `${PLAN_DIR}/${DATE}-${SLUG}-FINAL.md`;

async function loadValidationCore() {
  const candidates = [
    path.join(WORKSPACE, "skills/delegation-mode/scripts/plan-validation-core.js"),
    path.join(WORKSPACE, ".agents/skills/replit/skills/delegation-mode/scripts/plan-validation-core.js"),
    path.join(WORKSPACE, ".agents/skills/delegation-mode/scripts/plan-validation-core.js"),
    path.join(path.dirname(fileURLToPath(import.meta.url)), "../skills/skynight137/delegation-mode/scripts/plan-validation-core.js"),
  ];
  for (const candidate of candidates) {
    try {
      return await import(pathToFileURL(candidate).href);
    } catch (error) {
      if (error?.code !== "ERR_MODULE_NOT_FOUND") throw error;
    }
  }
  throw new Error("Unable to locate shared plan-validation-core.js");
}

const { createPlanValidation } = await loadValidationCore();
const validation = createPlanValidation({
  fs,
  path,
  planDir: PLAN_DIR,
  errorPrefix: "Invalid review plan",
});
const { fail } = validation;

function outputFor([id]) {
  return `${PLAN_DIR}/${DATE}-${SLUG}-${id}.md`;
}

async function readValidAxis(task) {
  const output = outputFor(task);
  const result = await validation.validateDurableFile({
    output,
    label: `${task[0]} output`,
    expectedFrontmatter: { kind: "plan", category: "review", status: "done" },
    missingReason: "axis result file does not exist",
    notFileReason: "axis result is not a regular file",
    frontmatterReason: "missing truthful review-plan frontmatter",
    markerReason: "completion marker is missing, duplicated, or not final",
    requiredText: [`**Scope:**`, `**Axis:** ${task[1]}`, "**Verification:**"],
    forbiddenText: ["<the exact scope reviewed>", "<the commands and results actually run>"],
  });
  return result.ok ? { ...result, axis: task[1] } : result;
}

function parseFindingRows(text) {
  return text
    .split("\n")
    .map((line) => line.trim())
    .filter((line) => line.startsWith("|") && line.endsWith("|"))
    .map((line) => line.split("|").slice(1, -1).map((cell) => cell.trim()))
    .filter((cells) => cells.length === 7 && /^(CRITICAL|HIGH|MEDIUM|LOW)$/.test(cells[1]));
}

function unresolvedBlockers(axisResults) {
  return axisResults.flatMap((result) =>
    parseFindingRows(result.text)
      .filter((cells) => ["CRITICAL", "HIGH"].includes(cells[1]) && cells[6] !== "resolved")
      .map((cells) => ({ axis: result.axis, severity: cells[1], id: cells[0], status: cells[6] })),
  );
}

async function readValidFinal(axisResults) {
  const artifact = await validation.validateDurableFile({
    output: finalOutput,
    label: "final output",
    expectedFrontmatter: { kind: "plan", category: "review", status: "done" },
    missingReason: "final report does not exist",
    notFileReason: "final report is not a regular file",
    frontmatterReason: "missing truthful final-review frontmatter",
    markerReason: "final completion marker is missing, duplicated, or not final",
  });
  if (!artifact.ok) return artifact;
  const verdict = artifact.text.match(
    /\*\*Verdict:\*\*\s*(APPROVE|APPROVE_WITH_FOLLOW_UP|REQUEST_CHANGES)\b/,
  );
  if (!verdict) return { ok: false, reason: "final report has no valid verdict" };
  const blockers = unresolvedBlockers(axisResults);
  if (blockers.length && verdict[1] !== "REQUEST_CHANGES") {
    return {
      ok: false,
      reason: `final verdict ${verdict[1]} ignores unresolved ${blockers.map((item) => `${item.severity} ${item.axis}/${item.id}`).join(", ")}`,
    };
  }
  return { ok: true, verdict: verdict[1], blockers };
}

function validateConfiguration() {
  validation.validatePlanConfiguration({
    date: DATE,
    slug: SLUG,
    projectContext: PROJECT_CONTEXT,
    mode: MODE,
    doneIds: DONE_IDS,
    knownIds: AXES.map(([id]) => id),
    outputPaths: AXES.map((task) => ({ output: outputFor(task), label: `${task[0]} output` })),
    finalOutput,
  });
}

function axisPrompt([id, label, focus]) {
  const output = `${PLAN_DIR}/${DATE}-${SLUG}-${id}.md`;
  return `${PROJECT_CONTEXT}
## Assigned axis: ${label}
Focus only on: ${focus}.

Read the complete relevant files and tests first. Trace callers, boundaries,
configuration, and dependencies. Do not modify application source. Write the
complete result to this exact path: ${output}

Use this frontmatter:
---
id: ${DATE}-${SLUG}-${id}
name: ${SLUG} — ${label} findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the ${label} review.
tags: [code-review, ${id.replace(/^\d+-/, "")}]
---

Include:
**Scope:** the exact scope reviewed
**Axis:** ${label}
**Verification:** commands actually run and results, or explicit unavailable checks

Then include a seven-column findings table with columns ID, Severity, Location,
Impact, Recommended fix, Evidence, and Status. Use severity CRITICAL, HIGH,
MEDIUM, or LOW and status required, recommended, optional, accepted-risk, or
resolved. Every finding must be evidence-based and actionable. An empty result
must explicitly state that no findings were found for this scope. Include
dead-code or dependency conclusions when relevant.

The final non-empty line in the file and response must be:
FILE_WRITTEN: ${output}`;
}

async function dispatch(axis) {
  return subagent({
    name: `${SLUG}-${axis[0]}`,
    task: axisPrompt(axis),
    config: { $kind: "general" },
  });
}

async function report(axis, result) {
  console.log(result?.text || `(no response from ${axis[0]})`);
  const artifact = await readValidAxis(axis);
  if (artifact.ok) {
    console.log(`✓ ${axis[0]} confirmed: ${artifact.output}`);
    return { id: axis[0], ok: true };
  }
  console.log(`⚠ ${axis[0]} unresolved: ${artifact.reason}`);
  return { id: axis[0], ok: false, reason: artifact.reason };
}

validateConfiguration();
await fs.mkdir(PLAN_DIR, { recursive: true });

const doneSet = new Set(DONE_IDS);
for (const axis of AXES.filter((candidate) => doneSet.has(candidate[0]))) {
  const result = await readValidAxis(axis);
  if (!result.ok) fail(`DONE_IDS includes ${axis[0]}, but its result is invalid: ${result.reason}`);
}
if (FINAL_DONE && doneSet.size !== AXES.length) {
  fail("FINAL_DONE requires every axis ID to be present in DONE_IDS");
}

console.log(`Review: ${DATE}-${SLUG}`);
console.log(`Mode: ${MODE}`);
console.log(`Already confirmed: ${doneSet.size}/${AXES.length}`);

const pending = AXES.filter(([id]) => !doneSet.has(id));
const unresolved = [];
for (const axis of pending) {
  console.log(`Dispatching ${axis[0]} sequentially...`);
  try {
    const outcome = await report(axis, await dispatch(axis));
    if (!outcome.ok) unresolved.push(outcome);
  } catch (error) {
    unresolved.push({ id: axis[0], reason: String(error?.message ?? error) });
    break;
  }
}

if (unresolved.length) {
  console.log("Unresolved axes:");
  unresolved.forEach(({ id, reason }) => console.log(`- ${id}: ${reason}`));
  process.exitCode = 1;
} else if (doneSet.size + pending.length === AXES.length && !FINAL_DONE) {
  const axisResults = [];
  for (const axis of AXES) {
    const result = await readValidAxis(axis);
    if (!result.ok) fail(`Final aggregation blocked: ${axis[0]} is invalid: ${result.reason}`);
    axisResults.push(result);
  }
  const blockers = unresolvedBlockers(axisResults);
  const summary = await subagent({
    name: `${SLUG}-summary`,
    task: `You are aggregating a ten-axis code review.

Read all ten source files:
${axisResults.map((result) => `- ${result.output}`).join("\n")}

Write a deduplicated final report to ${finalOutput}. Sort findings by severity,
group concrete priority work items, include scope and verification context,
change-size/decomposition, dependency hygiene, dead-code conclusions, and
next-session instructions. Use exactly one verdict:
APPROVE, APPROVE_WITH_FOLLOW_UP, or REQUEST_CHANGES.

Machine-detected unresolved blockers:
${blockers.length ? blockers.map((item) => `- ${item.severity}: ${item.axis}/${item.id} (${item.status})`).join("\n") : "- none"}

Do not use APPROVE or APPROVE_WITH_FOLLOW_UP while any CRITICAL or HIGH finding
is unresolved. Use REQUEST_CHANGES when blockers remain.

Use valid frontmatter:
---
id: ${DATE}-${SLUG}-FINAL
name: ${SLUG} — final review
kind: plan
category: review
status: done
reusable: false
description: Merged outcome of the ten-axis ${SLUG} review.
tags: [code-review]
---

Include the exact line **Verdict:** APPROVE | APPROVE_WITH_FOLLOW_UP | REQUEST_CHANGES
with one selected verdict, and end with:
FILE_WRITTEN: ${finalOutput}`,
    config: { $kind: "general" },
  });
  console.log(summary?.text || "(no response from summary)");
  const finalResult = await readValidFinal(axisResults);
  if (!finalResult.ok) {
    console.log(`⚠ Final aggregation unresolved: ${finalResult.reason}`);
    process.exitCode = 1;
  } else {
    console.log(`✓ Final review confirmed: ${finalOutput}`);
    console.log(`Verdict: ${finalResult.verdict}`);
  }
} else if (FINAL_DONE) {
  const axisResults = [];
  for (const axis of AXES) {
    const result = await readValidAxis(axis);
    if (!result.ok) fail(`FINAL_DONE requires a valid ${axis[0]} result: ${result.reason}`);
    axisResults.push(result);
  }
  const finalResult = await readValidFinal(axisResults);
  if (!finalResult.ok) fail(`FINAL_DONE report is invalid: ${finalResult.reason}`);
  console.log(`All ten axes and final report confirmed. Verdict: ${finalResult.verdict}`);
}