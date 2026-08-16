const WORKSPACE = "";
const PLAN_ROOT = ".agents/plans";
const PLAN_DIR = PLAN_ROOT;
const DATE = "2026-08-16";
const SLUG = "release-review-axes";
const MODE = "sequential";
const DONE_IDS = [];
const FINAL_DONE = false;

const PROJECT_CONTEXT = `
## Project context
Stack: Android application, Kotlin, Gradle Kotlin DSL, Jetpack Compose, JVM unit tests.
Branch and scope: clean dev branch at HEAD 63ff07c, reviewing the current tree and the
release surface around commits 3b515dc through 63ff07c. The local checkout is shallow
and has no v1.0.1 tag, so do not assume missing tag objects exist.
Primary release files: CHANGELOG.md, app-release.json, app/release-trigger,
app/gradle.properties, .releaserc, docs/releasing.md, .github/workflows/release.yml,
and .github/scripts/{prepare-release.sh,publish-release-json.sh}.
Project guidance: replit.md is the stack/structure index; docs/releasing.md is the
release policy; .agents/memory/update-release-origin.md is a security invariant.
User constraint: investigate CHANGELOG.md and the release artifact without editing
release information. Review results must be durable Markdown plans in .agents/plans.
Use the addyosmani/code-review-and-quality five axes: correctness, readability,
architecture, security, and performance. Start with the easy release consistency
check, review axes sequentially, and distinguish required findings from optional
suggestions. Do not modify application source, CHANGELOG.md, app-release.json, or
release configuration during review.
`;

const TASKS = [
  {
    id: "01-release-consistency",
    label: "Audit changelog and release artifact consistency",
    focus: `Read CHANGELOG.md, app-release.json, app/release-trigger, app/gradle.properties,
docs/releasing.md, .releaserc, the release workflow, and the two release scripts. Compare
the current manifest version, URLs, filename, digest shape, size, timestamp, description,
changelog entries, Gradle version, and release history. Confirm the known description and
empty-section discrepancies with exact file evidence. Do not edit anything. Record which
metadata is trustworthy, which is stale or unverifiable locally, and the smallest safe
follow-up actions.`,
    dependsOn: [],
  },
  {
    id: "02-correctness",
    label: "Review correctness",
    focus: `Review the current release implementation and recent release commits for
behavioral correctness. Start from the result of 01-release-consistency, then inspect
the relevant Kotlin update/release code, tests, Gradle properties, shell scripts, and
workflow. Check version propagation, artifact naming, manifest digest/size claims,
branch behavior, release ordering, failure paths, and whether tests would catch the
observed inconsistencies. Do not edit source or metadata. Write severity-labeled
findings with exact file/line evidence and concrete structural remedies.`,
    dependsOn: ["01-release-consistency"],
  },
  {
    id: "03-readability",
    label: "Review readability and simplicity",
    focus: `Review release-related code, scripts, configuration, and documentation for
clear names, straightforward control flow, duplicated or stale instructions, misleading
comments, dead or no-op artifacts, and unnecessary complexity. Use 01 and 02 as context,
but verify every claim against the current files. Do not make edits. Report only
actionable findings, with Nit/Optional/FYI labels where appropriate and exact evidence.`,
    dependsOn: ["02-correctness"],
  },
  {
    id: "04-architecture",
    label: "Review architecture",
    focus: `Review whether semantic-release, Gradle versioning, APK preparation, release
metadata publication, branch selection, and updater consumption have clean boundaries
and follow replit.md plus docs/releasing.md. Check whether the current release artifact
flow duplicates or relocates complexity, whether generated metadata is committed at the
right boundary, and whether the release-origin invariant remains coherent. Do not edit.
Use prior result plans, validate claims from source, and propose structural remedies
rather than generic concerns.`,
    dependsOn: ["03-readability"],
  },
  {
    id: "05-security",
    label: "Review security",
    focus: `Review release and updater boundaries for secrets exposure, artifact
substitution, digest/signature trust, HTTPS and same-origin enforcement, redirect
handling, workflow permissions, shell injection, untrusted metadata, and accidental
logging. Read the update-release-origin memory and current updater implementation/tests
before concluding. Do not edit. Prioritize Critical and Required findings, cite exact
files/lines, and explicitly record controls that are present.`,
    dependsOn: ["04-architecture"],
  },
  {
    id: "06-performance",
    label: "Review performance and operational cost",
    focus: `Review release preparation and updater behavior for unbounded work, repeated
network calls, retry loops, artifact size regressions, unnecessary rebuilds, daemon or
worker pressure, and operational bottlenecks. Check current code and release scripts,
including the known APK size fields, without changing anything. Use prior plans for
context, cite evidence, and separate real risks from non-issues.`,
    dependsOn: ["05-security"],
  },
  {
    id: "07-compile-diff-verification",
    label: "Run the review verification gate",
    focus: `Read all prior result plans. Run non-mutating verification using the managed
toolchain after sourcing .bin/env.sh: relevant Gradle compile/test checks, git diff
--check, release JSON/schema checks, semantic-release config parsing, and shell syntax
checks. Do not run release publication, do not edit generated metadata, and do not
create a commit. If a Gradle task is resource-sensitive, apply the bounded-worker
retry guidance from memory only as a command-line setting. Record exact commands and
outputs, limitations caused by the shallow checkout, and whether the review is
verifiable.`,
    dependsOn: ["06-performance"],
  },
];

const finalOutput = `${PLAN_DIR}/${DATE}-${SLUG}-FINAL.md`;

function fail(message) {
  throw new Error(`Invalid delegation plan: ${message}`);
}

async function validResultFile(output, taskId) {
  const result = await readFile({ path: output, maxBytes: 1000000 });
  if (!result.ok) return { ok: false, reason: `${taskId} output is missing` };
  const content = result.content;
  if (content.split(/\r?\n/).length < 6) return { ok: false, reason: `${taskId} output is too short` };
  if (!/^---\s*[\s\S]*^kind:\s*plan\s*$[\s\S]*^status:\s*done\s*$/m.test(content)) {
    return { ok: false, reason: `${taskId} output lacks kind: plan and status: done frontmatter` };
  }
  if (!content.trimEnd().endsWith(`FILE_WRITTEN: ${output}`)) {
    return { ok: false, reason: `${taskId} output lacks its final FILE_WRITTEN marker` };
  }
  return { ok: true };
}

function validateConfiguration() {
  if (!Array.isArray(TASKS) || TASKS.length === 0) fail("TASKS must contain at least one task");

  const ids = new Set();
  const outputs = new Set();
  for (const task of TASKS) {
    if (!/^\d{2}-[a-z0-9]+(?:-[a-z0-9]+)*$/.test(task.id)) {
      fail(`task ID must look like 01-descriptive-name: ${task.id}`);
    }
    if (ids.has(task.id)) fail(`duplicate task ID: ${task.id}`);
    ids.add(task.id);
    task.output = `${PLAN_DIR}/${DATE}-${SLUG}-${task.id}.md`;
    if (!task.output.startsWith(`${PLAN_ROOT}/`)) fail(`${task.id} output must remain inside ${PLAN_ROOT}`);
    if (outputs.has(task.output)) fail(`duplicate output path: ${task.output}`);
    outputs.add(task.output);
    task.dependsOn ??= [];
    if (!Array.isArray(task.dependsOn)) fail(`${task.id}.dependsOn must be an array`);
    for (const dependency of task.dependsOn) {
      if (dependency === task.id) fail(`${task.id} cannot depend on itself`);
      if (!TASKS.some((candidate) => candidate.id === dependency)) {
        fail(`${task.id} depends on unknown task: ${dependency}`);
      }
    }
  }
  if (!/^\d{4}-\d{2}-\d{2}$/.test(DATE)) fail(`invalid plan date: ${DATE}`);
  if (!/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(SLUG)) fail(`invalid plan slug: ${SLUG}`);
  if (!["sequential", "parallel"].includes(MODE)) fail(`invalid plan mode: ${MODE}`);
  for (const doneId of DONE_IDS) if (!ids.has(doneId)) fail(`DONE_IDS contains unknown task: ${doneId}`);
}

async function validateDoneIds() {
  for (const task of TASKS.filter((candidate) => DONE_IDS.includes(candidate.id))) {
    const result = await validResultFile(task.output, task.id);
    if (!result.ok) {
      fail(`DONE_IDS includes ${task.id}, but its result is invalid: ${result.reason}`);
    }
  }
  if (FINAL_DONE) {
    const result = await validResultFile(finalOutput, "FINAL");
    if (!result.ok) fail(`FINAL_DONE is true, but the final report is invalid: ${result.reason}`);
  }
}

function dependenciesConfirmed(task, doneSet) {
  return task.dependsOn.every((dependency) => doneSet.has(dependency));
}

function workerPrompt(task) {
  return `${PROJECT_CONTEXT}
## Assigned task: ${task.label}
Focus only on: ${task.focus}
Dependencies already confirmed: ${task.dependsOn.join(", ") || "none"}

Read complete relevant files. Do not rely on chat context. Write the complete
result to this exact path:
${task.output}

Use valid Markdown plan frontmatter:
---
id: ${DATE}-${SLUG}-${task.id}
name: ${SLUG} — ${task.label}
kind: plan
status: done
---

Record scope, evidence, conclusions, verification, and remaining risks. Mark status:
done only after the result is complete and verified. If safe completion is blocked,
use status: blocked, explain the blocker, omit the completion marker, and do not claim
the task is done.

Include this exact completion line as the final non-empty line in the file:
FILE_WRITTEN: ${task.output}

After actually writing a valid completed file, end your response with exactly:
FILE_WRITTEN: ${task.output}
Do not include that marker unless the file exists and is complete.`;
}

async function report(task, result) {
  const text = result?.text ?? "";
  console.log(text || `(no response from ${task.id})`);
  const artifact = await validResultFile(task.output, task.id);
  const responseMarker = `FILE_WRITTEN: ${task.output}`;
  const responseConfirmed = text.trimEnd().endsWith(responseMarker);
  if (artifact.ok) {
    if (!responseConfirmed) console.log(`⚠ ${task.id} file confirmed; response marker was unavailable`);
    console.log(`✓ ${task.id} confirmed from durable file: ${task.output}`);
    return { id: task.id, ok: true };
  }
  console.log(`⚠ ${task.id} unresolved: ${artifact.reason}`);
  return { id: task.id, ok: false, reason: artifact.reason };
}

validateConfiguration();
await validateDoneIds();

const doneSet = new Set(DONE_IDS);
console.log(`Plan: ${DATE}-${SLUG}`);
console.log(`Mode: ${MODE}`);
console.log(`Already confirmed: ${doneSet.size}/${TASKS.length}`);

let pending = TASKS.filter((task) => !doneSet.has(task.id));
const unresolved = [];
let progress = true;

while (pending.length && progress) {
  progress = false;
  const runnable = pending.filter((task) => dependenciesConfirmed(task, doneSet));
  if (!runnable.length) break;

  const task = runnable[0];
  console.log(`Dispatching ${task.id} sequentially...`);
  try {
    const outcome = await report(task, await subagent({
      name: `${SLUG}-${task.id}`,
      task: workerPrompt(task),
      config: { $kind: "general" },
    }));
    if (outcome.ok) {
      doneSet.add(task.id);
      progress = true;
    } else {
      unresolved.push(outcome);
    }
  } catch (error) {
    unresolved.push({ id: task.id, reason: String(error?.message ?? error) });
  }
  pending = TASKS.filter((candidate) => !doneSet.has(candidate.id));
}

if (pending.length) {
  pending.forEach((task) => {
    if (!unresolved.some((item) => item.id === task.id)) {
      unresolved.push({
        id: task.id,
        reason: `dependencies unresolved: ${task.dependsOn.filter((id) => !doneSet.has(id)).join(", ") || "worker did not complete"}`,
      });
    }
  });
}

if (unresolved.length) {
  console.log("Unresolved tasks:");
  unresolved.forEach(({ id, reason }) => console.log(`- ${id}: ${reason}`));
} else if (doneSet.size === TASKS.length && !FINAL_DONE) {
  console.log("All task files are valid. Dispatching final aggregation...");
  const summary = await subagent({
    name: `${SLUG}-summary`,
    task: `Read every confirmed task result:
${TASKS.map((task) => `- ${task.output}`).join("\n")}

Write a deduplicated final plan to ${finalOutput}. Include the completed scope, a
five-axis verdict, release metadata findings, prioritized required/optional actions,
compile/diff verification evidence, explicit blockers and limitations, and whether
any source or release metadata was intentionally left unchanged. Use valid plan
frontmatter with status: done.

Include this exact completion line as the final non-empty line in the file:
FILE_WRITTEN: ${finalOutput}

After actually writing the file, end your response with exactly:
FILE_WRITTEN: ${finalOutput}`,
    config: { $kind: "general" },
  });
  const finalResult = await validResultFile(finalOutput, "FINAL");
  if (finalResult.ok) {
    console.log(`✓ Final plan confirmed: ${finalOutput}`);
    console.log("Set FINAL_DONE = true only after independently reviewing this file.");
  } else {
    console.log(`⚠ Final aggregation unresolved: ${finalResult.reason}`);
    console.log(summary?.text ?? "");
  }
} else if (FINAL_DONE) {
  console.log("All tasks and the independently validated final plan are confirmed.");
}