const PLAN_ROOT = ".agents/plans";
const DATE = "2026-08-16";
const SLUG = "setup-script-relocation-review";
const MODE = "sequential";
const DONE_IDS = [
  "01-reference-inventory",
  "02-correctness",
  "03-readability",
  "04-architecture",
  "05-security",
  "06-performance",
  "07-implementation-plan",
];
const FINAL_DONE = true;

const PROJECT_CONTEXT = `
## Project context
Repository: CopyNote Android application.
Stack: Kotlin, Gradle Kotlin DSL, Jetpack Compose, JVM unit tests, Node semantic-release tooling.
Branch: dev.
Current commit: 93c195e.
Toolchain: source .bin/env.sh before Java/Android/Gradle verification.
Canonical context: replit.md, README.md, docs/releasing.md, and .replit.
Requested change: move the repository bootstrap script from init.sh to scripts/setup.sh,
update every repository reference, preserve the init workflow behavior, and verify safely.
Review standard: addyosmani/code-review-and-quality five axes:
correctness, readability, architecture, security, and performance.
Review results must be durable Markdown plans in .agents/plans.
Do not publish releases, access secrets, or alter generated release metadata.
`;

const TASKS = [
  {
    id: "01-reference-inventory",
    label: "Audit the setup-script reference surface",
    focus: `Start with the easy part. Read the current setup script, .replit workflow,
replit.md, docs/releasing.md, .gitignore, CONTRIBUTING.md, README.md, and any plan or
memory references found by search. Identify every exact reference that must change,
the behavior that must remain unchanged, and any reference that is intentionally
historical. Do not edit files. Record exact paths and line evidence.`,
    dependsOn: [],
  },
  {
    id: "02-correctness",
    label: "Review relocation correctness",
    focus: `Using the reference inventory, review whether moving init.sh to
scripts/setup.sh can preserve behavior. Check Bash path resolution, WORKSPACE,
relative writes, sourced environment output, workflow invocation, idempotency,
error handling, and documentation commands. Do not edit files. Report required
findings and concrete remedies with exact evidence.`,
    dependsOn: ["01-reference-inventory"],
  },
  {
    id: "03-readability",
    label: "Review relocation readability and simplicity",
    focus: `Review the setup script and changed references for names, comments,
discoverability, duplicated instructions, stale wording, and unnecessary
indirection. Compare scripts/generate-keystore.sh conventions. Do not edit files.
Report only actionable findings, with Nit/Optional/FYI labels where appropriate.`,
    dependsOn: ["02-correctness"],
  },
  {
    id: "04-architecture",
    label: "Review relocation architecture",
    focus: `Review whether scripts/setup.sh is the right ownership boundary and whether
.replit workflow configuration, repository documentation, generated toolchain files,
and ignored state remain cleanly separated. Check for hidden assumptions about the
repository root and whether this change introduces a second bootstrap path. Do not
edit files. Propose structural remedies rather than generic concerns.`,
    dependsOn: ["03-readability"],
  },
  {
    id: "05-security",
    label: "Review relocation security",
    focus: `Review the setup script and references for unsafe path handling, shell
injection, untrusted downloads, credential exposure, unsafe permissions, symlink or
working-directory assumptions, and accidental secret logging. Treat downloaded
tooling and skill installation as untrusted boundaries. Do not edit files. Prioritize
Critical and Required findings and explicitly record controls already present.`,
    dependsOn: ["04-architecture"],
  },
  {
    id: "06-performance",
    label: "Review relocation performance",
    focus: `Review setup behavior for repeated downloads, unbounded work, cache reuse,
large filesystem scans, unnecessary skill synchronization, and workflow startup
cost. Do not edit files. Distinguish existing costs from regressions caused by the
relocation and cite exact evidence.`,
    dependsOn: ["05-security"],
  },
  {
    id: "07-implementation-plan",
    label: "Specify the smallest safe implementation and verification",
    focus: `Read all prior result plans and the current files. Produce an implementation
plan for the main agent: exact move, exact reference updates, required shell/path
checks, compile and diff gates, and a conventional commit description. Do not edit
application or documentation files in this task. The plan must state whether any
finding blocks the relocation.`,
    dependsOn: ["06-performance"],
  },
];

const finalOutput = `${PLAN_ROOT}/${DATE}-${SLUG}-FINAL.md`;

function fail(message) {
  throw new Error(`Invalid delegation plan: ${message}`);
}

async function validResultFile(output, taskId) {
  const result = await readFile({ path: output, maxBytes: 1000000 });
  if (!result.ok) return { ok: false, reason: `${taskId} output is missing` };
  const content = result.content;
  if (content.split(/\r?\n/).length < 6) return { ok: false, reason: `${taskId} output is too short` };
  if (!/^---\s*[\s\S]*^kind:\s*plan\s*$[\s\S]*^status:\s*done\s*$/m.test(content)) {
    return { ok: false, reason: `${taskId} output lacks valid plan frontmatter` };
  }
  if (!content.trimEnd().endsWith(`FILE_WRITTEN: ${output}`)) {
    return { ok: false, reason: `${taskId} output lacks its final FILE_WRITTEN marker` };
  }
  return { ok: true };
}

function validateConfiguration() {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(DATE)) fail(`invalid date: ${DATE}`);
  if (!/^[a-z0-9]+(?:-[a-z0-9]+)*$/.test(SLUG)) fail(`invalid slug: ${SLUG}`);
  if (MODE !== "sequential") fail("this review must remain sequential");
  const ids = new Set();
  const outputs = new Set();
  for (const task of TASKS) {
    if (!/^\d{2}-[a-z0-9]+(?:-[a-z0-9]+)*$/.test(task.id)) fail(`invalid task ID: ${task.id}`);
    if (ids.has(task.id)) fail(`duplicate task ID: ${task.id}`);
    ids.add(task.id);
    task.output = `${PLAN_ROOT}/${DATE}-${SLUG}-${task.id}.md`;
    if (outputs.has(task.output)) fail(`duplicate output: ${task.output}`);
    outputs.add(task.output);
    for (const dependency of task.dependsOn) {
      if (!ids.has(dependency) && !TASKS.some((candidate) => candidate.id === dependency)) {
        fail(`${task.id} depends on unknown task: ${dependency}`);
      }
    }
  }
  for (const doneId of DONE_IDS) if (!ids.has(doneId)) fail(`unknown DONE_IDS entry: ${doneId}`);
}

async function validateDoneIds() {
  for (const task of TASKS.filter((candidate) => DONE_IDS.includes(candidate.id))) {
    const result = await validResultFile(task.output, task.id);
    if (!result.ok) fail(`DONE_IDS includes ${task.id}, but ${result.reason}`);
  }
  if (FINAL_DONE) {
    const result = await validResultFile(finalOutput, "FINAL");
    if (!result.ok) fail(`FINAL_DONE is true, but ${result.reason}`);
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

Read complete relevant files and do not rely on chat context.
Write your complete result to this exact path:
${task.output}

Use this frontmatter:
---
id: ${DATE}-${SLUG}-${task.id}
name: ${SLUG} — ${task.label}
kind: plan
status: done
---

Record scope, evidence, conclusions, verification, and remaining risks.
Do not claim done if the assigned analysis is incomplete.
The final non-empty line in the file must be:
FILE_WRITTEN: ${task.output}

After actually writing and validating the file, end your response with exactly:
FILE_WRITTEN: ${task.output}`;
}

async function report(task, result) {
  const text = result?.text ?? "";
  console.log(text || `(no response from ${task.id})`);
  const artifact = await validResultFile(task.output, task.id);
  if (!artifact.ok) {
    console.log(`UNRESOLVED ${task.id}: ${artifact.reason}`);
    return { id: task.id, ok: false, reason: artifact.reason };
  }
  const marker = `FILE_WRITTEN: ${task.output}`;
  if (!text.trimEnd().endsWith(marker)) {
    console.log(`WARNING ${task.id}: durable file valid but response marker missing`);
  }
  console.log(`CONFIRMED ${task.id}: ${task.output}`);
  return { id: task.id, ok: true };
}

validateConfiguration();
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
    const result = await report(task, await subagent({
      name: `${SLUG}-${task.id}`,
      task: workerPrompt(task),
      config: { $kind: "general" },
    }));
    if (result.ok) doneSet.add(task.id);
    else unresolved.push(result);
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

Write a deduplicated final plan to ${finalOutput} covering the five-axis verdict,
the exact safe relocation, compile/diff/commit gates, required documentation updates,
and remaining risks. Use valid plan frontmatter with status: done and make the final
non-empty line exactly:
FILE_WRITTEN: ${finalOutput}

After writing the file, end your response with exactly:
FILE_WRITTEN: ${finalOutput}`,
    config: { $kind: "general" },
  });
  const finalResult = await validResultFile(finalOutput, "FINAL");
  if (finalResult.ok) console.log(`CONFIRMED FINAL: ${finalOutput}`);
  else console.log(`UNRESOLVED FINAL: ${finalResult.reason}\n${summary?.text ?? ""}`);
} else if (FINAL_DONE) {
  console.log("All tasks and the final plan are confirmed.");
}