/**
 * Main-agent handoff pattern:
 *
 * ```js
 * const planFile = await readFile({
 *   path: ".agents/plans/2026-08-16-full-code-review-axes.js",
 *   maxBytes: 1000000,
 * });
 * if (!planFile.ok) throw new Error(planFile.errorKind || "Unable to read review plan");
 * const AsyncFunction = Object.getPrototypeOf(async function () {}).constructor;
 * const runPlan = new AsyncFunction(planFile.content);
 * await runPlan();
 * ```
 *
 * Resumable sequential whole-tree review. Each worker writes a durable plan
 * result; rerun this file after updating DONE_IDS with only validated results.
 */

// Code Execution evaluates this file as an AsyncFunction without Node's
// process global; all file callbacks use workspace-relative paths.
const WORKSPACE = "";
const PLAN_ROOT = ".agents/plans";
const PLAN_DIR = PLAN_ROOT;
const DATE = "2026-08-16";
const SLUG = "full-code-review-axes";
const MODE = "sequential";
const DONE_IDS = [
  "00-context-reconciliation",
  "01-correctness",
  "02-performance",
  "03-scalability",
  "04-infrastructure",
  "05-library-hygiene",
  "06-security",
  "07-data-integrity-concurrency",
  "08-observability",
  "09-maintainability",
  "10-readability",
  "11-compile-diff-commit-gate",
  "12-remediation-plan",
];
const FINAL_DONE = true;

const PROJECT_CONTEXT = `
## Project context
Repository: CopyNote Android application on the dev branch.
Stack: Kotlin, Gradle Kotlin DSL, Jetpack Compose with Material 3, AndroidX
Lifecycle ViewModel + StateFlow, app-private encrypted indexed SQLite storage,
YAML/CSV backup codecs, Storage Access Framework, clipboard gateway, HTTPS
same-origin SHA-256-verified updater, JVM unit tests, and Node semantic-release
tooling.
Canonical context: replit.md, README.md, docs/README.md, docs/releasing.md,
CONTRIBUTING.md, .replit, gradle/libs.versions.toml, app/build.gradle.kts,
settings.gradle.kts, and the current source tree. Source .bin/env.sh before
Java/Android/Gradle verification.
Relevant durable memory: patch-file-newline.md, compose-account-list-performance.md,
update-release-origin.md, gradle-verification-resource-pressure.md, and
workflow-entrypoint-names.md. Read each relevant topic and verify it against
current source; current code wins if memory is stale.
User request: perform the addyosmani/code-review-and-quality review method across
the ten requested axes, sequentially and across all application/build/release
layers. The addyosmani skill is the primary review methodology; do not replace it
with the similarly named skynight137 review skill. Use severity labels:
Critical, Required/no prefix, Optional/Consider, Nit, and FYI. Prefer exact
file/line evidence and structural remedies that remove complexity.
Review-only scope: do not modify application source, build configuration,
release metadata, documentation, memory, or tests during review. Each worker
must write its result directly to its assigned .agents/plans/*.md file.
The coordinator will later decide which findings to implement. Do not publish a
release, access secrets, or push to a remote. In this dispatcher, status: done
means only that the assigned review artifact was written and verified. It must
not be interpreted as implementation completion; remediation progress must be
reconciled against the current source tree and git history separately.
`;

const TASKS = [
  {
    id: "00-context-reconciliation",
    label: "Reconcile saved context with the current project",
    focus: `Start with the easiest read-only pass. Inspect git status and HEAD,
the current repository file map, replit.md, the relevant README/docs sections,
.replit, .bin/env.sh, Gradle and npm entrypoints, current tests, and the five
listed memory topics. Search for renamed workflows, stale paths, generated
artifacts, and existing review plans. Record what is current, what is stale or
historical, the exact review scope, and the verification commands the later
axes must use. Do not edit anything.`,
    dependsOn: [],
  },
  {
    id: "01-correctness",
    label: "Review correctness across all layers",
    focus: `Read 00-context-reconciliation first. Review tests before implementation,
then inspect the model, data/storage and migration code, codecs, ViewModel,
Compose UI, updater, Android boundaries, Gradle/release scripts, and semantic
release configuration. Check stated behavior against actual behavior; null,
empty, malformed, boundary, error, migration, cancellation, version, artifact,
and offline cases; state transitions; and regression-test quality. Cite exact
file/line evidence, distinguish present controls from findings, and propose
concrete structural remedies. Do not edit source.`,
    dependsOn: ["00-context-reconciliation"],
  },
  {
    id: "02-performance",
    label: "Review performance and hot paths",
    focus: `Read all prior result plans and verify their claims in current files.
Review database queries and indexing, import/export, codec work, ViewModel flows,
Compose recomposition and list rendering, updater downloads/hash verification,
Gradle tasks, release scripts, and test execution. Look for N+1 work, repeated
queries, unbounded collections or reads, unnecessary allocations, blocking work
on sensitive dispatchers, duplicate prefetch/debounce work, retry loops, and
unnecessary builds. Quantify risks where possible and separate existing cost from
regressions. Do not edit source.`,
    dependsOn: ["01-correctness"],
  },
  {
    id: "03-scalability",
    label: "Review scalability under growth and concurrency",
    focus: `Review current behavior as entry/account counts, backup sizes,
simultaneous operations, repeated searches, update artifacts, and test/build
workloads grow. Inspect pagination/page bounds, indexes, memory retention,
flow backpressure, cancellation, concurrent repository access, database locks,
large-file handling, and operational limits. Use the account-list performance
memory as a constraint, but validate it against current code. Report concrete
failure/degradation thresholds or reasoned limits, exact evidence, and remedies.
Do not edit source.`,
    dependsOn: ["02-performance"],
  },
  {
    id: "04-infrastructure",
    label: "Review infrastructure and operational wiring",
    focus: `Audit module boundaries and application composition, Android manifest
and backup rules, Storage Access Framework and file-provider wiring, Gradle
plugins/tasks/properties, version catalog, .replit workflows, .bin toolchain,
Node semantic-release files, release scripts, and documentation commands.
Check that existing project wiring, run targets, environment assumptions, and
release boundaries agree. Identify hidden working-directory, branch, filesystem,
toolchain, packaging, or deployment assumptions. Propose structural remedies,
not generic infrastructure advice. Do not edit source.`,
    dependsOn: ["03-scalability"],
  },
  {
    id: "05-library-hygiene",
    label: "Review dependency and supported API hygiene",
    focus: `Review gradle/libs.versions.toml, Gradle dependency declarations,
plugin usage, Kotlin/AndroidX/Compose/SQLCipher/serialization APIs, test
dependencies, package-lock.json/package.json, semantic-release plugins, and
deprecated or unsupported platform APIs. Check version alignment, direct versus
transitive ownership, lockfile honesty, duplicate utilities, unnecessary
dependencies, licensing or provenance signals available locally, and whether
tests cover dependency-sensitive behavior. Do not install or upgrade anything
and do not edit files. Make only evidence-backed findings and state limits where
online changelog or vulnerability data is unavailable.`,
    dependsOn: ["04-infrastructure"],
  },
  {
    id: "06-security",
    label: "Review security and trust boundaries",
    focus: `Review input and output boundaries in storage, migration, YAML/CSV
codecs, SAF URIs, clipboard, Compose rendering, updater manifest/APK/signature
handling, redirects, shell scripts, Gradle properties, release workflow,
dependencies, logs, backup rules, and error messages. Apply the addyosmani
security checks and the update-release-origin memory. Check validation,
encoding, authentication/authorization assumptions, secrets, injection,
path traversal, SSRF, malicious files, artifact substitution, permissions,
downgrade/replay, and abuse/resource exhaustion. Prioritize Critical and
Required findings, cite exact evidence, and explicitly list controls present.
Do not edit or access secret values.`,
    dependsOn: ["05-library-hygiene"],
  },
  {
    id: "07-data-integrity-concurrency",
    label: "Review data integrity and concurrency",
    focus: `Trace write/read/migration/import/export/update flows end to end.
Review transaction boundaries, atomic replacement, rollback/recovery, duplicate
handling, ordering, stable IDs, partial failures, idempotency, retries,
cancellation, dispatcher ownership, database locking, concurrent ViewModel
events, and stale state. Inspect tests for race and recovery coverage. Use
exact evidence and propose remedies that make invariants explicit rather than
adding silent fallbacks. Do not edit source.`,
    dependsOn: ["06-security"],
  },
  {
    id: "08-observability",
    label: "Review observability and failure visibility",
    focus: `Review debug events, logs, error types/messages, user-visible
failure states, updater status, storage/migration diagnostics, release workflow
output, Gradle verification output, and available tests. Check whether failures
are distinguishable, actionable, privacy-safe, correlated across boundaries,
and observable without leaking secrets or entry contents. Identify missing
metrics/traces/alerts only where the product's local-first/offline constraints
make them appropriate; do not demand a server observability stack that violates
the architecture. Cite evidence and give minimal remedies. Do not edit source.`,
    dependsOn: ["07-data-integrity-concurrency"],
  },
  {
    id: "09-maintainability",
    label: "Review maintainability and architecture quality",
    focus: `Review module cohesion, coupling, dependency direction, abstraction
boundaries, file sizes, duplication, type boundaries, feature logic in shared
modules, pass-through wrappers, conditional dispatch, test seams, and
documentation/code drift. Apply the addyosmani structural-remedy guidance:
prefer deleting or collapsing moving pieces over relocating complexity. Check
model -> data -> ViewModel -> Compose direction and the small-interface
architecture in replit.md. Report required versus optional findings with exact
locations. Do not edit source.`,
    dependsOn: ["08-observability"],
  },
  {
    id: "10-readability",
    label: "Review readability and local comprehension",
    focus: `Review names, control flow, comments, error wording, state names,
configuration keys, scripts, documentation commands, test names, and local
comprehension across all layers. Look for deep nesting, clever or misleading
logic, stale comments, no-op/dead artifacts, duplicated conditionals, unclear
type casts or silent fallbacks, and inconsistent terminology. Avoid subjective
style preferences unless they conflict with project conventions or increase
change risk. Report actionable items with Nit/Optional/FYI labels where
appropriate and exact evidence. Do not edit source.`,
    dependsOn: ["09-maintainability"],
  },
  {
    id: "11-compile-diff-commit-gate",
    label: "Run the compile, diff, and commit-readiness gate",
    focus: `Read every prior result plan and independently verify the current
tree. Source .bin/env.sh. Run non-mutating checks appropriate to this project:
git diff --check, shell syntax checks, JSON/config parsing, Gradle formatting
or compile/test gates, and relevant Node configuration checks. If Gradle loses
its daemon without a task failure, inspect the tail and retry with the bounded
worker/heap guidance from memory. Do not publish, mutate release metadata, or
create a commit. Record exact commands, results, limitations, and the
semantic-release-style commit gate the main agent must use for any later fixes:
focused change, verification, diff review, conventional commit, and no
unrelated files. This task is verification only.`,
    dependsOn: ["10-readability"],
  },
  {
    id: "12-remediation-plan",
    label: "Produce the ordered remediation plan",
    focus: `Read all ten axis results plus the verification result and current
files. Produce an implementation-ready remediation plan, not a new review.
Deduplicate findings, preserve exact evidence links, rank Critical/Required
before Optional/Nit/FYI, group related fixes by smallest safe commit, identify
which findings are already controlled or not reproducible, and state explicit
acceptance tests. Start with the easiest safe fix as requested, but keep
correctness/security/data-integrity blockers ahead of cosmetic work. For every
proposed change include compile/diff/commit gates and a conventional-commit
message shape. Do not implement or edit application files.`,
    dependsOn: ["11-compile-diff-commit-gate"],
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
  if (content.split(/\r?\n/).length < 8) {
    return { ok: false, reason: `${taskId} output is too short` };
  }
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
      fail(`task ID must look like 00-descriptive-name: ${task.id}`);
    }
    if (ids.has(task.id)) fail(`duplicate task ID: ${task.id}`);
    ids.add(task.id);
    task.output = `${PLAN_DIR}/${DATE}-${SLUG}-${task.id}.md`;
    if (!task.output.startsWith(`${PLAN_ROOT}/`)) {
      fail(`${task.id} output must remain inside ${PLAN_ROOT}`);
    }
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
  for (const doneId of DONE_IDS) {
    if (!ids.has(doneId)) fail(`DONE_IDS contains unknown task: ${doneId}`);
  }
}

async function validateDoneIds() {
  for (const task of TASKS.filter((candidate) => DONE_IDS.includes(candidate.id))) {
    const result = await validResultFile(task.output, task.id);
    if (!result.ok) fail(`DONE_IDS includes ${task.id}, but its result is invalid: ${result.reason}`);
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
Confirmed dependencies: ${task.dependsOn.join(", ") || "none"}

Read complete relevant files and do not rely on chat context. Write the complete
result to this exact path:
${task.output}

Use valid Markdown plan frontmatter:
---
id: ${DATE}-${SLUG}-${task.id}
name: ${SLUG} — ${task.label}
kind: plan
status: done
---

Record scope, evidence, conclusions, verification, and remaining risks. Mark
status: done only after the assigned analysis or plan artifact is complete and
verified. This status closes the artifact task only; it does not close any
implementation work proposed by the artifact. If safe completion is blocked,
use status: blocked, explain the blocker, omit the completion marker, and do
not claim completion.

Include this exact completion line as the final non-empty line in the file:
FILE_WRITTEN: ${task.output}

After actually writing and validating a completed file, end your response with
exactly:
FILE_WRITTEN: ${task.output}
Do not include that marker unless the file exists and is complete.`;
}

async function report(task, result) {
  const text = result?.text ?? "";
  console.log(text || `(no response from ${task.id})`);
  const artifact = await validResultFile(task.output, task.id);
  const marker = `FILE_WRITTEN: ${task.output}`;
  if (artifact.ok) {
    if (!text.trimEnd().endsWith(marker)) {
      console.log(`WARNING ${task.id}: durable file valid but response marker missing`);
    }
    console.log(`CONFIRMED ${task.id}: ${task.output}`);
    return { id: task.id, ok: true };
  }
  console.log(`UNRESOLVED ${task.id}: ${artifact.reason}`);
  return { id: task.id, ok: false, reason: artifact.reason };
}

validateConfiguration();
await shellExec({ command: `mkdir -p ${PLAN_DIR}` });
await validateDoneIds();

const doneSet = new Set(DONE_IDS);
const unresolved = [];
const attempted = new Set();
let pending = TASKS.filter((task) => !doneSet.has(task.id));

console.log(`Plan: ${DATE}-${SLUG}`);
console.log(`Mode: ${MODE}`);
console.log(`Already confirmed: ${doneSet.size}/${TASKS.length}`);

while (pending.length) {
  const task = pending.find(
    (candidate) =>
      !attempted.has(candidate.id) && dependenciesConfirmed(candidate, doneSet),
  );
  if (!task) {
    for (const blocked of pending) {
      const missingDependencies = blocked.dependsOn.filter((id) => !doneSet.has(id));
      unresolved.push({
        id: blocked.id,
        reason: missingDependencies.length
          ? `dependencies unresolved: ${missingDependencies.join(", ")}`
          : `no runnable task remains; already attempted: ${[...attempted].join(", ") || "none"}`,
      });
    }
    break;
  }

  console.log(`Dispatching ${task.id} sequentially...`);
  attempted.add(task.id);
  try {
    const outcome = await report(task, await subagent({
      name: `${SLUG}-${task.id}`,
      task: workerPrompt(task),
      config: { $kind: "general" },
    }));
    if (outcome.ok) doneSet.add(task.id);
    else unresolved.push(outcome);
  } catch (error) {
    unresolved.push({ id: task.id, reason: String(error?.message ?? error) });
  }
  pending = TASKS.filter((candidate) => !doneSet.has(candidate.id));
}

if (unresolved.length) {
  console.log("Unresolved tasks:");
  unresolved.forEach(({ id, reason }) => console.log(`- ${id}: ${reason}`));
} else if (doneSet.size === TASKS.length && !FINAL_DONE) {
  const summary = await subagent({
    name: `${SLUG}-summary`,
    task: `Read every confirmed result:
${TASKS.map((task) => `- ${task.output}`).join("\n")}

Write a deduplicated final plan to ${finalOutput}. Include the ten-axis verdict,
the context reconciliation, highest-priority findings, controls already present,
ordered remediation batches starting with the easiest safe change, exact evidence
paths/lines, acceptance tests, compile/diff/commit gates, semantic-release-style
commit boundaries, explicit blockers, and limitations. Do not modify application
source or release metadata. Use valid plan frontmatter with status: done and
state explicitly that this closes the plan artifact, not the remediation
implementation. Any later implementation must be reconciled from git history
and the current source tree.

The final non-empty line in the file must be:
FILE_WRITTEN: ${finalOutput}

After writing and validating the file, end your response with exactly:
FILE_WRITTEN: ${finalOutput}`,
    config: { $kind: "general" },
  });
  const finalResult = await validResultFile(finalOutput, "FINAL");
  if (finalResult.ok) {
    console.log(`CONFIRMED FINAL: ${finalOutput}`);
    console.log("Set FINAL_DONE = true only after independently reviewing this file.");
  } else {
    console.log(`UNRESOLVED FINAL: ${finalResult.reason}`);
    console.log(summary?.text ?? "");
  }
} else if (FINAL_DONE) {
  console.log("All tasks and the final plan are confirmed.");
}