# AGENTS.md — working rules for AI agents in this repo

You are building **Jeeves**, a merged Android super-app (agent + notes + alarms).
These rules exist because agent-written code here has repeatedly been *plausible but
never run* — two of five recent releases shipped user-visible breakage a single manual
test would have caught. Follow the loop below and that stops.

## The self-learning loop (mandatory, every session)

**1. BEFORE writing code — load the ledger.**
Read, in order:
- `docs/agents/LESSONS.md` — every defect class this repo has already paid for.
- `PROGRESS.md` (top entries) — current state; it is the source of truth, not your
  memory of the codebase.
- `docs/REBUILD_PLAN.md` — the product shape (four tabs, one task list, reviews) and the
  phase order; don't build ahead of it without being asked. Older plans and audits are
  history in `docs/archive/`.
In your first output, name the lesson IDs that apply to the task (e.g. "touching
restore → L-005, L-006").

**2. WHILE coding — obey the standing rules** (bottom of this file).

**3. BEFORE committing — the preflight, no exceptions.**
- Run `bash tools/preflight.sh` (compiles all modules, runs the 252-test suite, greps
  for known anti-patterns from the ledger). It must exit 0.
- Self-review your full diff against LESSONS.md. For each lesson whose **Check** your
  diff triggers, state in the commit message how you satisfied it.
- Honesty markers: any feature you did not actually execute gets `UNVERIFIED:` in the
  commit message AND a `- [ ]` line in `PROGRESS.md`. Claiming untested behavior as
  working is the single worst failure mode in this repo's history (L-001).

**4. AFTER pushing — CI must go green. This is the definition of "done".**
A push is not the finish line; a green CI run is. You are not done, and you do not
report the task as complete, until CI passes on your commit.
- Immediately after `git push`, watch the run:
  ```bash
  gh run watch "$(gh run list --branch master --limit 1 --json databaseId --jq '.[0].databaseId')" \
    --exit-status -R l3ad3r1/Jeeves
  ```
  (If `gh` isn't available/authed, open the Actions tab and wait for the check on your
  commit. Never assume — confirm.)
- **Green:** report done, quoting the run conclusion.
- **Red:** you own it. Stop all new work. Read the failure
  (`gh run view <id> --log-failed -R l3ad3r1/Jeeves`), fix the cause, push the fix,
  and watch again. Repeat until green. A red CI you walked away from is an
  unfinished task, full stop.
- Never disable, skip, `continue-on-failure`, or weaken a check to get green
  — that defeats the gate's entire purpose.
- `tools/preflight.sh` is the local mirror of CI: if it passed, CI usually will too,
  but CI is the authority. If they ever disagree, CI wins and you investigate why the
  local run missed it (often an env/mode difference — e.g. the executable bit on
  `gradlew`, which the very first CI run caught).

**5. AFTER a review finds a defect in your work — close the loop.**
Append a new `L-NNN` entry to `docs/agents/LESSONS.md` in the given format:
what shipped, why it was wrong, the generalized rule, and a mechanical check. This is
not punishment — it is how the next session gets smarter. A defect that recurs after
its lesson exists is a process failure; a defect with no lesson written is a wasted
tuition payment.

**6. NEVER — hard limits.**
- Never touch `hermes-release.jks`, `hermes.local.properties`, or signing config
  values.
- Never delete user data paths or migrations without an explicit instruction.
- Never mark a roadmap milestone or audit finding "done" — only the review pass does.
- **Code loading:** dex/native code is loaded ONLY via Tinker patches that pass Tinker's
  own checks, `data/hotfix/PatchGate` (every entry signed by the installed app's
  certificate, TINKER_ID equal to the installed base, SHA-256 from the release's
  `jeeves-patch.json`) and `tinker/HermesPatchListener`. Never load code produced on the
  device, by a model or by a bot; never add another `DexClassLoader`/`System.load` path.
  Patches are built only by `tools/tinker` on the PC from merged code
  (docs/TINKER-HOTFIX.md).

## Build & verify commands

```bash
# Env (Windows dev box): JAVA_HOME = Android Studio JBR 21, ANDROID_HOME = user SDK
./gradlew :app:compileDebugKotlin :feature:jotter:compileDebugKotlin :feature:butler:compileDebugKotlin
./gradlew :app:testDebugUnitTest      # 252 tests, must stay 0 failures
bash tools/preflight.sh               # all of the above + ledger greps
```

CI (`.github/workflows/ci.yml`) runs compile + tests on every push to master.
It runs automatically — you cannot avoid triggering it — but you MUST watch it to
green (step 4). "I pushed" is not "it works"; "CI is green on my commit" is.
A red CI on your commit means you stop feature work and fix it first.

## Standing rules (the short list)

- **3-step tool wiring** (L-014): `ToolsModule` + `AgentToolAccess` + system prompts.
- **Persist+schedule together** for alarms/crons/work (L-005).
- **Idempotent restores; replace-don't-append for recurring writers** (L-006).
- **No silent failure on user actions**; errors name the fix; flags reset in
  `finally` (L-007).
- **Human-input awaits: timeout + headless default** (L-008).
- **Privacy flags (`locked`/`encrypted`) filter every flow toward prompts/network**
  (L-009).
- **No personal literals in product code** (L-004); heuristics may order, never hide.
- **No side-effectful Kotlin default args** (L-013).
- **fg/bg visual pairs re-verified together** (L-011).
- **Releases require explicit user direction and a reviewed, green commit.**
- **Version bump ships with the release change-set** and the signer is verified before
  publishing (L-012).
- Update `PROGRESS.md` per completed task, newest-first, with what was VERIFIED vs
  UNVERIFIED. Keep entries factual; the file has been stale before and it cost days.
- Commit style: imperative subject, body explains WHY, one logical change per commit.

## Architecture anchors (read before touching these areas)

- Agent core: `app/src/main/kotlin/com/hermes/agent/` (namespace stays `com.hermes.agent`;
  applicationId is `com.jeeves.app` — do not "fix" this).
- Cross-module access goes through Hilt (`di/FeatureBridge.kt` pattern), feature
  modules keep their original packages (`com.l3ad3r1.octojotter`, `com.sassybutler.alarm`).
- Jotter's DB and Hermes's DB are deliberately separate; the agent reaches notes via
  `NoteRepository`/RAG index, never raw SQL.
- TTS: `TtsEngine` is NOT a Hilt binding (92 MB synchronous load) — always go through
  `ButlerSpeech`.
- Hot-fix (docs/TINKER-HOTFIX.md): the manifest Application is the Java loader shell
  `tinker/loader/HermesTinkerApplication` (unpatchable; may reference only loader classes).
  Start-up lives in `HermesAppStartup`, run from `tinker/HermesApplicationLike`; `HermesApp`
  is only the `@HiltAndroidApp` codegen root (never instantiated) — never cast the
  Application to it, and do not make anything a `Configuration.Provider`: WorkManager is
  initialized explicitly in `HermesAppStartup.start`. Do NOT use the Tinker Gradle plugin
  (needs removed AGP APIs). Every release must be archived with
  `tools/tinker/jeeves-tinker.ps1 archive-base`; patch builds use
  `-Pjeeves.tinker.base=<archive>`.
- Feature evolution (docs/FEATURE-EVOLUTION.md): the engine is agent-core `:core:plugin`
  `data.plugin.evolution`; the app keeps only glue (`data/evolution/*`, Room v24
  `MIGRATION_23_24`, `di/EvolutionModule`, `ui/evolution/EvolutionScreen`). Builder/reviewer
  bots are desktop-gateway profiles. Approved modules install via
  `ScriptPluginRepository.installLocal` (SHA-256 pinned) and hot-reload; `overrides` may
  shadow only `ToolOverridePolicy`-allowed built-ins (plus `JeevesOverrideGuard`) and
  auto-revert after 3 failures. App changes go through `RepairReporter` → draft PR → human
  merge → PC-built Tinker patch.
- The voice is KittenTTS 2 Pico (`feature/butler/src/main/assets/tts/kitten/`, ~10 MB, tracked,
  Apache-2.0), fed by `PhonemeEncoder` + `lexicon_us.tsv` + `cmu_us.tsv`. Kokoro was replaced on
  2026-11-24. Compare voices on a device with the adb-only benchmark in `TtsBenchReceiver`.
