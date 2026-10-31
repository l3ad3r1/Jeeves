# Plan: eval-driven evolution (step 2)

Status: phase 1 code complete (2026-10-25), not yet on a device; phases 2–5 not started.
Written 2026-10-25.

Phase 2 as built (2026-10-29): `jeeves-evolution-lab/` (Python, DSPy + GEPA, Claude CLI as agent/writer,
Gemini via the relay as the final judge). The agent runs with stand-in tools (`lab/tool_world.py`); every
holdout case is scored twice and a win must beat the measured noise. Runs end `INCOMPLETE` (no decision)
if any model call fails, and a rewrite containing the lab's own protocol text is refused. Two real runs,
`check-weather-via-search` and `grocery-planner`: both rejected, the current skills already score 0.88/0.89.
Not yet seen on a device: an accepted improvement landing as a restorable revision.

Phase 1 as built: `EvalCaseBuilder` (agent-core `:core:plugin`), `EvalCaseExporter` +
`EvalCaseExportWorker` (Jeeves, opt-in switch on the Feature evolution screen), and
`GET/POST /v1/eval-cases` on the compute relay, which appends to
`hermes/jeeves-evolution-lab/data/eval-cases/golden.jsonl`.

## Why change course

Jeeves' self-evolution today ([FEATURE-EVOLUTION.md](../FEATURE-EVOLUTION.md)) checks that a change
is *safe* (vetting, smoke tests, a reviewer bot, rollback) but never that it is *better*. A
rewrite that passes the checks is accepted even if Jeeves gets worse at the task. That is how a
weekly skill pass halved a skill, and it is why autonomous mode cannot be trusted with more
than read-only modules.

Nous Research's own approach,
[`NousResearch/hermes-agent-self-evolution`](https://github.com/NousResearch/hermes-agent-self-evolution)
(MIT), works the other way round. It builds an **evaluation set** from real sessions, generates
many candidates (DSPy + GEPA), **scores** each against the current version on held-out cases, and
keeps only a measured winner. Every winner must also pass the test suite, size limits and a
semantic-preservation check. Skill evolution works there today; tool descriptions, prompts, code
and the continuous loop are still planned.

The plan: keep the phone as the place where evidence is collected and changes are delivered,
and move the deciding to the PC, where the scoring belongs.

## Target shape

```
phone (Jeeves)                         PC (evolution lab)
──────────────                         ──────────────────
usage + traces ─► eval cases ──push──► dataset (train / val / holdout, JSONL)
  (sanitized)                                 │
                                              ▼
                                    candidates (GEPA / Claude) ──► score vs baseline
                                              │                      on holdout
                                    gates: tests, size, semantics, no regressions
                                              │
                         ◄──── winner + score report ────┘
skill revision / module / PR
  └─ autopilot ships only measured wins; every change restorable
```

## Components

### 1. Eval cases from the phone
- New `EvalCaseExporter` in the app glue, built on what already exists: `UsageSignalMiner`
  signals, `SkillTraceCollector`, `PromptTraceCollector`, and the activity ledger.
- One case per useful moment: a tool failure, a capability gap ("I can't …"), a user correction,
  or a turn that used a skill. Shape matches upstream `EvalExample` (task input, expected-behaviour
  rubric, context, tags, source) so the upstream loaders read it unchanged.
- Everything passes `AppEvidenceSanitizer` first: credential-shaped text dropped, personal data
  redacted. Cases leave the phone only for the user's own PC.
- Transport: a WorkManager job (charging + Wi-Fi) posts batches over Tailscale to the lab's
  authenticated endpoint. Not the gateway (see 5).

### 2. The evolution lab (PC)
- New folder `hermes/jeeves-evolution-lab` (Python), depending on `hermes-agent-self-evolution`
  for the dataset, GEPA loop, fitness and constraint code rather than copying it.
- Mutation/reflection model: Claude through the official `claude` CLI on the subscription (the
  same route as the `evobuilder` profile). Judge: a **different** model family (Gemini through
  the relay), so a model never grades its own work.
- Runs nightly while the PC is idle, with a weekly budget (runs and tokens) so it cannot eat the
  subscription.

### 3. What it evolves, in order of risk
| Tier | Target | How it is scored | How it ships |
|---|---|---|---|
| 1 | Skills (Room skills, exported) | upstream `evolve_skill` on Jeeves cases | skill revision on the phone (restorable from History) |
| 2 | Operating notes / tool descriptions | same loop, ≤500-char limit | supplemental notes only; guard-rail prompts never touched |
| 3 | Script modules (`MODULE_FIX`/`MODULE_FEATURE`) | candidates run against the cases in a JVM harness built from agent-core `:core:plugin` (`ModuleSmokeTestRunner`, the same Rhino sandbox and vetter the phone uses) | existing proposal → READY → install path |
| 4 | Kotlin app code | Claude Code headless in a git worktree; gate = full Jeeves unit suite + replay of the relevant cases | pull request; ships via the existing Tinker/OTA path after merge |

### 4. Acceptance rule (what "better" means)
A candidate wins only if, on the **holdout** split it never trained on:
- its composite score beats the current version by a set margin (start at +5%), and
- no case the current version passes now fails (a regression suite that only grows), and
- it passes the tier's gates (tests, size, semantic preservation).

The score report (baseline, candidate, per-case diffs) travels with the change and is shown on the
Feature evolution screen.

### 5. What changes on the phone
- `AutopilotPolicy` additionally requires a lab score report showing a win; "passed the checks"
  alone no longer auto-installs.
- The blind weekly `SkillImprovementWorker` is switched off once tier 1 runs in the lab; the
  trace-grounded `ReflectiveSkillRefiner` stays as the on-demand path.
- The builder/reviewer gateway loop is retired for modules. Long gateway runs are what tripped
  the gateway's watchdog on 2026-10-25; the lab calls the `claude` CLI directly instead.

## Phases (each ends in a check)

1. **Eval export.** Exporter, sanitizer tests, push job, lab endpoint that stores JSONL.
   *Check:* a dataset built from a week of real S24U use, N cases, a sanitizer test suite
   proving no credentials or contact data survive.
2. **Skills in the lab.** Lab skeleton on the upstream package; evolve one real Jeeves skill.
   *Check:* baseline vs evolved holdout scores recorded; the winner lands on the phone as a
   revision and restores cleanly.
3. **Module harness.** JVM CLI from agent-core that runs a module against cases; feature-evolution
   proposals built by the lab; autopilot gated on the score.
   *Check:* the open `web_fetch` 403 proposal built, scored and installed by autonomous mode, with
   its report on screen.
4. **App-code PRs.** Claude Code in a worktree → PR carrying test results and case replays.
   *Check:* one real `APP_CHANGE` proposal produces a PR that passes CI.
5. **Continuous loop.** Nightly schedule, budget caps, a weekly summary on the phone.
   *Check:* a week of unattended runs within budget, every shipped change carrying a winning report.

## Open questions for the user
- May tier-4 PRs ever merge themselves (for example after CI plus a winning report), or does a
  person always merge app code?
- Weekly budget for lab runs on the Claude subscription.
- Margin for "better" (+5% to start), and how many cases a target needs before it may be evolved.
