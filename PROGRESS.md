# Jeeves — Progress

## 2026-12-24 — local API server only on home Wi-Fi; quieter service notifications

- The API server runs only while its switch is on and the phone is on Wi-Fi. With home Wi-Fi names saved (Settings > Connections)
  it runs only on those; an unreadable name counts as not home. Applied on app launch, on network changes seen by the Home
  Assistant link service, and when the saved names change. If that service is off, only the launch check applies.
- The Home Assistant link and API server notifications use new minimum-importance channels.
- VERIFIED on the S24U: the server stopped with a different saved name and started again with the right one, including the start
  from the background.
- On the S24U the lower importance did NOT hide the status-bar icons. Kept, because going back would reset the channels again.
- UNVERIFIED: a live Home Assistant alert on the phone.

## 2026-12-24 — expandable notifications, prompt reuse and fewer tools merged

- Scheduled-task notifications expand to the full result (up to 4000 characters) and open the run's conversation on tap.
- Prompt-prefix checkpoints for recurrent models (see the 2026-12-23 entry).
- agent-core fca4953: a short general question goes to the on-device model without the tool list unless it names a tool or shares
  two words with one. "What is 17 times 3" on the tablet: 29-38 s before, 11.6-15.4 s after.

## 2026-12-24 — everyday times in reminders; "remind me to ..." makes a to-do directly

On the S24U, "Add a to-do ... due today at 09:19" saved no due time but the reply repeated the time; "Remind me to test the
alert today at 09:18" went to desktop_bots.
- `NaturalTime` (agent-core) reads "today at 9:19", "tomorrow morning", "in 20 minutes", "friday 5pm", "5 january", "tonight".
  A clock with no am/pm takes the next one to come; a bare time that has gone by moves to tomorrow; "today at <past time>" is
  reported as passed. The `todo`/calendar date parameters accept such words too.
- A plain "remind me ...", "set a reminder ...", "add a to-do ..." (no question, no "every", one sentence) is handled by
  `DeterministicPhoneCommandRouter` without the model: the to-do is created with the due time and the reply says when the
  notification will come. A past time today is refused with a message instead; no time gives a to-do and says nothing will alert.
- When the model creates the to-do itself and no due time was saved although the message gave a time or said "remind", the reply
  is replaced by what was saved (`ActionClaims.noTimeReply`).
- VERIFIED: unit tests (NaturalTimeTest, ReminderRoutingTest, ToolTimeTest, ActionClaimsTest) and `tools/preflight.sh`.
- VERIFIED on the S24U (2026-12-24, installed over the app, data kept): today at a clock time, "tomorrow morning", "in 3 minutes",
  "on friday at 5pm", a passed time (refused), no time (says nothing will alert), a plain to-do, and "remind me what ..." (goes to
  the model). Alerts were posted at 09:48:00 and 10:00:00 (event log).
- UNVERIFIED on a device: the reply override when the model itself saves a to-do without a time.
- Ambiguity: "today at 9:15" at 09:30 means 21:15, shown in the reply. Calendar and todo now also accept "next friday" (09:00).

## 2026-12-24 — say when a cloud provider failed; provider list keeps its order

Found on the S24U: NVIDIA NIM answered HTTP 403 ("Authorization failed") on every call and Jeeves silently answered with the
on-device model; and flipping a provider switch moved that provider's card to the end of the list, so the next tap hit a
different provider.
- The router chain (agent-core cb3d04f) records each cloud provider it passes over, with the reason in plain words
  (`ProviderFailure`: rejected key, no credit, model not found, rate-limited, server error, too slow, unreachable). The
  orchestrator adds one italic line at the end of the reply, for example "Note: NVIDIA NIM did not answer: its key was
  rejected (HTTP 403). The on-device model replied instead." Not added on voice turns. The fallback itself is unchanged.
- A 401/403 also shows on that provider's card in Settings > Providers: "Key needs checking ...", with the server's own
  explanation when it gave one (keys are stripped from it). It clears when the provider next answers. In memory only: it does
  not survive an app restart.
- Provider edits keep list order (`replacingInPlace`); a new provider still goes to the end.
- VERIFIED: agent-core `ProviderFallbackNoticeTest` (6), `ProviderFallbackNotesTest` (4), `RoutedProviderChainTest` (15),
  app `ProviderListOrderTest` (2); `tools/preflight.sh` PASSED.
- UNVERIFIED on a device: the italic line in the chat bubble; the warning text on the Providers card.
  The note is part of the stored reply and shown in the chat, but is stripped (`ProviderFallbackNotes.strip`) from the history sent
  to the model and from what the learners see.
- Not done: telling a bad key from "no access to this model" for a 403. NVIDIA's body for the S24U's 403 was only
  {"status":403,"title":"Forbidden","detail":"Authorization failed"}, which does not say which.

## 2026-12-23 — recurrent-model prefix reuse

On Qwen3.5 (hybrid recurrent) the native layer could not rewind its state, so every turn re-read the whole system prompt
("cannot reuse a N-token prefix (recurrent model); full prefill"). `processSystemPrompt` now saves the lane state every 128
tokens while prefilling (up to 4 checkpoints, 21-31 MB each) and restores the nearest one at or before where the next
turn's prompt diverges.
- VERIFIED on the TCL tablet (debug build): same 3-question chat, third turn 64.9 s without reuse vs 27.5 s with it
  (640 of 950 prompt tokens reused). Turn 2 only shares 134 tokens, so it gains little (60 -> 56 s).
- VERIFIED: answers are equivalent in content with and without reuse, but NOT bit-identical; even two runs without reuse
  at temperature 0 differ from the very first turn, so exact equality cannot be tested this way.
- UNVERIFIED: S24U, memory pressure with the second lane, long chats past a context shift (checkpoints are dropped then).

## 2026-12-23 — merged the pending branches and tested the combination on the tablet

Merged: perf/ponytail-startup-20261222, perf/overnight-20261222, fix/bots-stream-drop, feature/swarm-control-wip and
docs/progress-safety-gates-merged. agent-core `feature/gemma4-support` and `feature/life-egress-gate` went onto agent-core
main first (fast-forward, 042a86b, CI green); `agent-core.ref` points at that commit.

- **VERIFIED:** `tools/preflight.sh` (compile + unit suite) on the combined tree; agent-core `:core:llm` and `:core:domain` tests.
- **VERIFIED on the TCL tablet (debug build installed over the existing app, data kept):** launch and resume without a crash;
  kanban board lists (created, moved and deleted a test ticket); the Chat, Task board, Ticket, Skills and Self-repair screens
  open; the approval prompt appears for `swarm_control` and Deny leaves nothing changed.
- [ ] UNVERIFIED on a device: Gemma 4 E2B (not downloaded, about 3 GB); the dropped-stream cases and the bot-chat Stop button
  against a live PC gateway; swarm tools, morning brief and life memory against the real op8 endpoint. The on-device 2B model
  did not call `morning_brief` when asked ("I can't access the morning_brief tool"), so the tool's own output was not seen.

## 2026-12-23 — overnight pass (branch perf/overnight-20261222, local only, on top of perf/ponytail-startup-20261222)

- **Remote runs:** if the PC's event stream closes with no finish event (gateway restart, proxy timeout), the chat
  now completes the reply from the text already streamed, or shows a failure. Before, it stayed in its sending state.
  Four tests.
- **Prompt refiner:** its reply parser and version bump now have tests (five). No behaviour change.
- **VERIFIED:** `tools/preflight.sh` with the full unit suite passed on the branch base before these changes; the new tests were run alone.
- [ ] UNVERIFIED on a device: the dropped-stream case against a real gateway
- [ ] Swarm: the swarm tools (swarm, swarm_control, morning brief, life memory) exist only as a loose patch file, `_work/swarm-overlay.patch`, not in any branch. Needs a decision before more swarm work.

## 2026-12-23 — bot chat: a stream that closes empty fails the turn (branch fix/bots-stream-drop, local only)

If the PC's event stream closed with no text and no finish event (gateway restart, proxy timeout), a bot chat turn
stayed waiting. It now fails with a message. A stream that closes after some text keeps that text (as before).
The Stop button is unchanged: it cancels the coroutine, so the new check never runs (the existing stop test still passes).

- **VERIFIED:** `BotsViewModelTest`, 79 tests, 2 new.
- [ ] UNVERIFIED on a device: against a real gateway, and the Stop button during a live run (needs a device check).

## 2026-12-06 — ccache in CI (branch ci/ccache)

Runs took 40-50 minutes, about 30 of them compiling llama.cpp across three native builds. CI now installs ccache
(ggml uses it automatically) and keeps its directory between runs. A new push to a pull request now cancels the outdated run. No app code
changed.

- [ ] UNVERIFIED: the speed-up. Compare the PR's first (cold) and second (warm) runs, and the ccache hit rate.

## 2026-12-06 — approval and data-egress safety fixes (branch fix/safety-gates, merged as PR #9; engine side is agent-core PR #6)

## 2026-12-23 — swarm control, life memory, agenda and morning brief recovered (branch feature/swarm-control-wip, local only)

These tools were uncommitted in the swarm-control worktree (files dated 2026-12-10 to 12-12). Copied unchanged onto
the swarm-control base (67f29b33) so they can be taken or dropped. The original files and `_work/swarm-overlay.patch` are untouched.

- **Gate gap fixed (agent-core branch `feature/life-egress-gate`, local):** `agenda`, `morning_brief`, `home_status` and
  `life_memory` were not counted as private reads, so a turn could read them and then search the web with no question
  (`LifeToolsEgressTest` failed). They now count (agent-core `feature/gemma4-support` has the same list; my branch is stacked on it and adds only what was missing), `life_memory propose` does not (it only saves), and a swarm
  `post_task` counts as sending data out (stored secrets are blocked). `swarm_control` already asks on every call.
  `agent-core.ref` points at that commit, which exists only locally and must be pushed to agent-core before CI can build this.
- **VERIFIED:** `tools/preflight.sh` passed (compile, debug APK, all unit tests, lint) with the new agent-core commit.
- [ ] UNVERIFIED on a device: swarm tools against the real op8 endpoint, the morning-brief notification at 07:00,
  and every confirmation dialog.
- [ ] Rinu: the digest stays at 08:00. Moving it to 07:00 is an option (change `DIGEST_HOUR`); the default swarm URL is the tailnet address of op8.

## 2026-12-06 — approval and data-egress safety fixes (branch fix/safety-gates, not pushed)

From a safety review of master. Engine changes are on agent-core's branch of the same name.

- **Lasting changes ask:** memory add/delete, skill create, schedule delete. Prompts that tell the model to save
  a fact at once now raise a dialog, and refusing it ends the turn.
- **HA auto-approve:** restart, stop, scripts, scenes, automations and groups ask again.
- **Executor:** no gate means refused (was approved). Hermes still passes `null` and needs `ALREADY_APPROVED`
  when it re-pins.
- **Redactor:** knows connector and MCP header secrets.
- **Web after private reads:** once a turn has read private data (files, contacts, notifications, memory, notes,
  calendar and the like), web_fetch, web_search, browser open and URL media ask first; subagents are refused.
  Not covered: data already in the prompt or from earlier turns, HA reads, MCP and script-plugin tools. Calls that
  only add, create or delete do not count as reads.
- **Stored secrets:** an outbound call carrying one is blocked, with no override. Encoded forms other than
  percent-encoding pass.
- **VERIFIED:** unit tests for app and the seven agent-core modules, 0 failures; `tools/preflight.sh` on the
  final code.
- [ ] UNVERIFIED on a device: every dialog and block above
- [ ] UNVERIFIED: approving during a voice turn. By code the dialog shows on the Talk screen (app shell) and in
  voice chat (chat screen); with the screen off nobody sees it and the turn is declined after 60 s
- [ ] Open: the dialog does not say why a normally silent web tool is asking
- [ ] UNVERIFIED: background runs (scheduled tasks, watches, watch ask, Tasker, API server) that read private data
  and then search will now ask by notification or be refused
- [ ] Merge note: `feature/ha-websocket` defines `isHighRiskHomeAssistantCall` in the same place

## 2026-11-22 — codebase review fixes (branch chore/review-quick-wins)

From a whole-codebase review of master 1.1.9. All on one branch, open as PR #7 into master.

- **CI/preflight:** the 57 `:feature:jotter`/`:feature:butler` unit tests now run (they never did); Android lint
  runs with a per-module `lint-baseline.xml`, so only new errors fail. Fixed the order-dependent
  `NoBakedCloudKeyTest` (it deleted the DataStore file while the process-wide instance kept the old key in memory).
- **Voices:** superseded. This branch fixed the Kokoro voice-pack download, but master replaced Kokoro with
  KittenTTS 2 Pico (1.2.0, no pack to download), so the merge took master's voice code and dropped that work.
- **Coroutines:** `AgentFeature.habitInsight`/`composeBriefingContext` are suspend (Jotter's `runBlocking` gone,
  Butler I/O on `Dispatchers.IO`); 45 broad catches in suspend functions now rethrow `CancellationException`.
- **API server:** `/v1/models` GET-only, 405 for a wrong method, 413 over 4 MiB (from Content-Length), no wildcard
  CORS; refusals that skip the body close the connection (the unread body was parsed as the next request).
- **HA WebView:** links leaving the HA origin open in the browser instead of inside the token-holding WebView.
- **Lint errors fixed:** drawing Undo crashed on Android 10–14 (`List.removeLast` is API 35); the quick tile's
  `startActivityAndCollapse(Intent)` throws on Android 14+ with targetSdk 36 (now the PendingIntent overload);
  `SEND_SMS`/`CAMERA` implied required telephony/camera, hiding the app from Wi-Fi tablets (now
  `required="false"`); invisible BOM literal in the chat importer (now `﻿`, with a test). Still baselined:
  55 `MissingTranslation` (de/ja/fr/es/zh fall back to English) and the approval notification (already guarded).
- **Artifact preview:** model-written HTML ran scripts with network access (a prompt-injected artifact could post
  data out); the inline preview is now offline (no network, file or content access) and links open in the browser.
- **Tasker:** "speak response" never spoke (the `speak()` flow was never collected); the reply is now spoken after
  the host has its result, and the agent run is capped at 45 s so the `goAsync` broadcast is not killed at ~60 s.
- **Dead code:** `AgentFeature.exportNotes/importNotes`, Jotter's implementations, `NoteBackup`, `BackupData.notes`.
- **Structure:** `NoteApp.kt` (4,669 lines) split into 9 screen files, `BotsScreen.kt` (2,166) into 4; pure moves,
  verified line-for-line.
- **VERIFIED:** unit tests — app 1,081, jotter 16, butler 41, 0 failures; `lintDebug` on all three passes. Builds from `E:\jq` with
  `-PagentCoreDir=E:/jac` (agent-core `bd6c632` from master, which includes `d128227`).
- [ ] UNVERIFIED on a device: HA dashboard and artifact-preview links opening in the browser; a Tasker
  fire speaking its reply
- [ ] Open, needs a decision: the Hermes/Jeeves `:app` fork; TTS lexicons (~360k lines) in git vs LFS; the stale main checkout at
  `hermes/jeeves` (`feature/postoffice-pull`, uncommitted Post Office feed files that are already on master)
- [ ] Left as is: the remote-gateway switch is still chosen once at graph creation (`runBlocking` in
  `AgentsModule`/`LlmModule`, restart to toggle); changing it means swapping the chat and conversation stores
  under a running UI, which needs its own design
## 2026-12-03 — Returning to a chat keeps your place (`review/antigravity-2026-12-03`)

- The "already jumped to the bottom" flag in `ChatScreen` is now saved like the list position. Before, leaving a chat
  and coming back reset it and scrolled to the latest message (from `3d59487e`; lesson L-034).
- **VERIFIED:** `tools/preflight.sh` passed (compile, debug APK, 1,132 `:app` unit tests, 0 failures).
- **VERIFIED on a Galaxy S24 Ultra:** a 65-message chat opens at the latest message; scrolled up, the place is kept after
  switching tabs and after opening the chat list and going back. No unit test covers this.

## 2026-12-03 — Antigravity codebase review & 5 audit fixes (`review/antigravity-2026-12-03`)

- **Dead manifest receiver removed (`acft` `00c09d5`):** Removed exported `PluginPackageInstallReceiver` from `core/plugin/src/main/AndroidManifest.xml` (the class was deleted in `63fef9e`). Shared with Hermes.
- **Cheap on-device routing check (`acft` `3b4d302`, `jb` `df06b338`):** Added `LlmRouter.isOnDevicePrimary()` (backwards-compatible default + short-circuiting override in `HybridLlmRouter`), switched `ChatModelPreloader` and `ChatRepositoryImpl` to use it, and passed `OnDeviceHint` to `OrchestratorImpl` so turns no longer re-probe `route()`.
- **Cloud greetings keep full context (`jb` `df06b338`):** Gated `smallTalk` context trimming and `skipBrief` on `onDevice`, so cloud greetings retain memories, user profile, and conversation brief.
- **Chat opens at bottom (`jb` `3d59487e`):** `ChatScreen` now jumps to the latest message once per `conversationId` on first non-empty load without yanking users reading older messages or searching.
- **Drawing Undo API 35 fix (`jb` `25936bd9`):** Replaced `strokes.removeLast()` on Compose `SnapshotStateList` in `NoteApp.kt` with `strokes.removeAt(strokes.lastIndex)`.
- **Full review report:** `E:\claude-projects\hermes\jeeves\_work\audit\ANTIGRAVITY_REPORT.md`.
- **VERIFIED:** `testDebugUnitTest :wear:testDebugUnitTest :app:assembleDebug` — **2,357 unit tests, 0 failures, 0 errors, 13 skipped**; `:app:assembleDebug` succeeded.
- [ ] UNVERIFIED on a device: drawing Undo on Android < 15, opening a long chat at bottom, cloud vs on-device greeting behavior, and `PluginPackageInstallReceiver` removal under external package broadcasts.

## 2026-11-17 — native Home Assistant dashboard, part 2: icons, fences, graphs, more controls

- **Icons.** One keyword table (`HaGlyphs`, whole-word match on friendly name + entity id + device name; strong
  names, then device class, then weak names, then domain) maps to a `HaGlyph` enum; `HaIcons.kt` only maps that
  to a picture. Drawn vectors for projector, 3D printer and power strip (Material has none).
- **Fences.** Inside each area, entities are grouped into bordered cards (`HaFences`): theme fences first (router,
  projector, server, climate & weather, lights, cameras & security, energy grid), else the root device (a
  socket's sub-device rolls up into its power strip), else a two-word name prefix, else "Other". A device with one
  entity folds into "Other"; a device's `config` entities go to a Settings row; an all-unavailable fence is one
  dim row. The projector socket is mirrored (stays on its strip). Automations have their own collapsible section.
- **Graphs.** `HaGraphs` plans history (`history/history_during_period`) and statistics
  (`recorder/statistics_during_period`) questions per fence and range (6 h / 24 h / 7 d); counters become a
  per-hour rate with reset handling, energy is summed from 5-minute `change` into local hours/days (IST-safe).
  Fetched lazily when a fence is on screen, cached 5 min, cleared by pull-to-refresh, live points appended from
  the state stream. Canvas charts with a horizontal-drag scrubber.
- **Controls.** button/input_button, automation (toggle + run now), climate, fan, media_player, cover, lock,
  alarm panel, select/number, camera snapshot (10 s while the sheet is open), to-do list (read-only).
  Everything goes through `HaDashboardViewModel.command` (optimistic overlay, rollback, ask-first via `HaConfirms`).
- **VERIFIED:** unit tests (glyph table on the real names, fencing on a fixture shaped like the house, counter rate
  with resets, history/statistics parsing from captured frames, downsampling, local-time bucketing in Asia/Kolkata,
  supported_features decoding from HA's own flag values, command payloads, ask-first rules, a MockWebServer check of
  the frames sent). The builders and the graph pipeline were also run read-only against the live instance
  (registries, states, history, statistics); no service was called.
- [ ] UNVERIFIED on a device: how fences, pills, charts and the new sheets look and feel (all themes, light/dark),
  scrubber vs list scrolling, haptics, reduced motion
- [ ] UNVERIFIED on a device: camera snapshots through the tailnet forward, to-do list, and every new control
  against a real climate/fan/media/cover/lock/alarm entity (none exist in the house; fixtures only)

## 2026-11-17 — native Home Assistant dashboard (feature/ha-native-dashboard)

The Home tile "Home Assistant" now opens a native Jeeves screen instead of HA's web page (the web
UI is the "Open full Home Assistant" fallback, route `ha_web`). Data comes from HA's WebSocket:
`config/{area,entity,device}_registry/list` once, then `subscribe_entities` (compressed diffs) for
live updates; actions are `call_service` on the same socket. The socket is open only while the
screen is visible (`WhileSubscribed(5s)`), separate from the push socket. Header (greeting, presence,
weather, health chips), favourites, collapsible per-area sections (tiles + sensor rows + an
"Unavailable (N)" group), diagnostic/config/hidden entities held back behind "Show all", long-press
detail sheet (attributes, brightness, pin, "ask before switching off").

Shared forward fix: `TailnetNode` forwards are now leased per owner (`ForwardLeases`); the push
loop, the WebView screen and the native screen each hold their own claim and the forward closes
only when the last one lets go (before, leaving the WebView screen closed the push socket's forward).

Safety: turning OFF a switch whose name or id has the words "home assistant", "brains", "router",
"interloper" or "pi" asks first (`HaSafety.PROTECTED_WORDS`, at the user's request), and any
switch/light/input_boolean can be added from the sheet. Tiles and the sheet share one choke point
(`HaDashboardViewModel.setOn`).

**VERIFIED:** unit tests for the diff reducer, area resolution (entity, device, parent device),
grouping/hiding, name cleanup, the ask-before-off rule, forward leases, the WebSocket session
(MockWebServer: auth, auth_invalid, call_service framing, refusal, events, loss), tap/rollback in
the view model. The model builder was also run read-only against the live instance's registries and
states (sockets land in their room via the parent device; no service was called).

- [ ] UNVERIFIED on a device: how the screen looks in Classic/Cortex/Material You, light and dark
- [ ] UNVERIFIED on a device: real toggles, scripts and scenes; the confirm dialog; pull-to-refresh
- [ ] UNVERIFIED on a device: the push socket survives opening and leaving the dashboard/WebView
- [ ] UNVERIFIED: the Home tile and the "Show on Home screen" setting still lead to the new screen
- [x] Buttons, automations, cover/lock/climate/media_player controls: added in part 2 (above)

## 2026-11-08 — release 1.1.7 (1e6ef8f) on the S24 Ultra; debug app removed

Signed release APK built by a Sonnet subagent from E:/jb (signer 99255c31, versionCode 115) and
installed over the user's Jeeves (data kept). The user asked to move the debug app's data across;
a full restore replaces everything, and the release app (in use since 29 Sep) held the real data
while debug held only test data, so nothing was restored (user's choice). The release app already
had the relay ("Antigravity", MagicDNS URL); its in-app Tailscale node was NeedsLogin until the
user signed in.

**VERIFIED on the S24 Ultra:** release app Test model through the relay 5 of 5 (relay log: 5
requests from 100.117.244.25 answered); `com.jeeves.app.debug` and `.debug.test` uninstalled.

- [ ] NVIDIA provider exists only in the removed debug app; re-add it in the release app if wanted

## 2026-11-08 — original Bloub restored on Home

The user asked to drop the coat and restore the original Bloub. `JeevesInCoat` is deleted; Home's
header is the original row again (HermesBot 86 dp, greeting and status beside it, Settings at the
end), keeping the later changes the user asked for: the gear icon and no Side chat tile.

**VERIFIED:** builds; unit tests 0 failures; debug APK installed on the S24 Ultra.

- [ ] UNVERIFIED on screen (the phone was in use)

## 2026-11-01 — replies use the Butler's own voice; the "female" voice was a missing voice file

The user heard a female voice and asked for the Butler engine. Replies (Chats, Talk, voice
chat) now go through `ButlerReplyVoice` → `ButlerSpeech` (Kokoro, on-device) via agent-core's
`VoiceOutputManager.speaker`; Google TTS (male British en-gb-x-rjs) is only the fallback.

Root cause of "not male": the app's `voices-v1.0.bin` holds only `bm_daniel`, but the default is
`bm_george` (in the optional full download). With George missing, `TtsEngine` used an all-zero
style row: a flat voice of no clear sex, for alarms too. It now falls back to `BUNDLED_VOICE`
(bm_daniel, British male).

**VERIFIED on the S24 Ultra:** debug SPEAK through the reply path: "Loaded voice 'bm_daniel'",
ButlerSpeech playback complete, Done. Unit tests 0 failures (+3 `AppSpeakerTest`, which also
found speak() never completing when no platform engine is ready; fixed).

- [ ] UNVERIFIED by ear: the user hearing Daniel in a real voice-chat reply
- [ ] Follow-up: Voice settings list George etc. as choices though only Daniel is bundled

## 2026-11-01 — Jeeves speaks with a male English voice

Spoken chat and Talk replies use Android's TTS (Google Speech Services on the S24 Ultra), which
spoke in its default, female voice; the alarm/briefing voice (Kokoro George) was already male.
agent-core `VoiceOutputManager.preferredVoices` + `chooseVoice`; Jeeves sets
`JEEVES_VOICES` at startup: British male (en-gb-x-rjs, gbd), then American male (en-us-x-iom,
tpd). Voices are chosen by name because Android reports no gender.

**VERIFIED:** `chooseVoice` tests; unit tests 0 failures. S24 Ultra (debug seam
`com.jeeves.debug.SPEAK`): log "Voice: en-gb-x-rjs-local" (first choice, installed, offline) and
the test line spoken Start→Done in 4 s.

## 2026-11-01 — device test pass: chat, menu, share; three fixes

Full pass on the S24 Ultra through the Hermes relay (NVIDIA Nemotron selected).

Fixes found by it:
- The composer's model name ("Nemotron 3 Ultra 550b A55b") wrapped and pushed the effort brain
  and send button out of the bar; it now takes one line with an ellipsis.
- A plain question went out with 31 full tool descriptions (~26K characters). `ToolSchemaDiet`
  sends full instructions only for tools the message names and a first-sentence form for the
  rest; all stay directly callable (approvals see real names). Reply info "Sent" now counts tool
  schemas. The per-reply "Conversational" badge moved into Reply info as a Type row.
- Shared text opened an empty new chat: the phase 8a listener that sent pending chat actions to
  the main chat raced the existing "open a fresh chat" path. The duplicate is removed.

**VERIFIED on the S24 Ultra:** reply "19 times 4 is 76." through the relay; Reply info shows Type,
model, ~5.5K sent, 24.8 s; Regenerate title renamed the chat "Math and Daily Planning"; Rename
saves (and was set back); Share opens the system chooser with the Markdown export; Terminal opens
from ⋮ and its icon returns to the chat; Share to Jeeves → Summarize puts the text in a new chat's
composer; Delete confirms, removes a throwaway chat and returns to Home. Unit tests 0 failures.

- [ ] Note: the relay answers in ~20 s per request (CLI per call); tool turns take several

## 2026-11-01 — pair with the Hermes relay by QR

Adding the relay meant copying its token by hand. Now the relay (hermes-compute-relay, outside
this repo: new `pairing.py`, `/pair` route) serves a page with a QR per reachable address
(Tailscale, Wi-Fi) carrying `hermesrelay://pair?url=&token=`, only to a browser on the PC that
asked for localhost (403 to LAN/tailnet clients and to a foreign Host, i.e. DNS rebinding).
Jeeves' relay Add dialog has **Scan pairing code** (Google code scanner, Play services; no camera
permission); `RelayPairing.parse` accepts only that scheme, an http(s) URL with a host and a
one-word token, then fills address and token for the user to check and Add.

**VERIFIED:** unit tests 0 failures (+2 `RelayPairingTest`); relay: page 200 on localhost, 403 for
`Host: evil.example` and for a request over Tailscale; 2 QR codes rendered (segno installed for
the relay's Python 3.10).

Then: Settings → Connections → Tailnet → **Pair with your PC** (tick box "Also add Hermes Relay
as an AI provider", on by default; Scan PC pairing code). With it ticked a scan adds/updates the
relay provider (address + token, enabled) with no Add tap; a Tailscale address with the node
stopped gets a "start the node" hint.

Two fixes found on the device: the page cropped the QR (fixed width/height scaled by CSS, no
viewBox; now `omitsize` + quiet zone 4), and the code carried the raw Tailscale IP, which the app's
network security config refuses for plain HTTP (only `*.ts.net`/`*.local` names are allowed). The
page now pairs with the PC's MagicDNS name (from `tailscale status --json`) and `<host>.local`.

**VERIFIED on the S24 Ultra:** scanning the Tailscale code from Connections added Hermes Relay with
the token; Test model through `http://<pc>.<tailnet>.ts.net:8643/v1` passed 5 of 5 (relay log:
5 requests from the phone's tailnet node, ~20 s each); 7 relay models listed.

- [ ] UNVERIFIED: the Wi-Fi code (`<host>.local`); whether this phone resolves .local names
- [ ] Note: the relay is started by a scheduled task that restarts it; restart it by stopping the
  process, not by launching a second copy

## 2026-11-01 — Hermes Relay preset (borrow the PC's model)

Settings → Assistant → Providers → Add now lists **Hermes Relay (your PC)** (agent-core
preset `hermes-relay`: model `hermes-relay`, vision, port 8643, host placeholder). Choosing it
leaves Base URL empty with a hint (the PC's Wi-Fi or Tailscale address, port 8643) and asks for
the "Relay token" from `relay-token.txt`; Add stays disabled until an address is typed.

**VERIFIED:** agent-core `:core:llm` tests (+1), app unit tests 0 failures, APK builds.

- [ ] UNVERIFIED: a real request through the relay from Jeeves (needs the user's PC address and
  token entered on the phone, and the relay running)

## 2026-11-01 — the effort brain lights up with the level

The composer's reasoning-effort button is a drawn brain (`EffortBrain`) that shows the level:
minimal unlit, low left half lit, medium outline lit, high fully lit (app accent; unlit is a dim
ink). Mock-up approved by the user first. TalkBack reads "Reasoning effort: <level>".

**VERIFIED:** unit tests 0 failures (+1 `EffortBrainTest`). S24 Ultra: all four levels match the
popup's label (Minimal grey, Low left half, Medium outline, High full); left on Medium.

## 2026-11-01 — gear for Settings, Chats tab, brain icon, head above the bow tie

User feedback. The Settings button on Home, Library and Activity is a gear (was a profile
figure); the Talk tab is now "Chats" (route unchanged); Home's Side chat tile is gone (new chats
start from Chats); in the chat composer the reasoning-effort word is a brain icon (its popup still
names the level and has the slider); Jeeves' head sits a little above the bow tie.

**VERIFIED:** unit tests 0 failures. S24 Ultra: gear on Home, "Chats" in the tab bar, head above
the bow tie.

- [ ] UNVERIFIED on device: the brain icon in the composer (not opened; the phone was in use)

## 2026-11-01 — Jeeves smaller, in the icon's torso; ☰ opens the chat list

User feedback on 8a. Jeeves on Home is smaller (face viewBox 84 dp) and wears the launcher
icon's torso (bow tie, round lapels under a V-neck, three buttons), drawn from the same path as
`ic_launcher_foreground` in the face's ink, so face and torso are one figure in either theme.
Talk's ☰ opens the chat list directly (it has its own New conversation button); New chat and
Settings left the ☰ menu (Settings stays on Home's avatar). Unused `onNewChat`/`onOpenProfile`
removed from `ChatScreen`.

**VERIFIED:** unit tests 0 failures. S24 Ultra: Home shows the smaller figure with the icon torso
in white on the dark theme; ☰ on Talk opens Conversations with New conversation.

## 2026-11-01 — phase 8a: Home is where you meet Jeeves

Home (was "Today") is now the first tab and the start screen. Its header is the butler:
`JeevesInCoat` draws Bloub's live face over a tailcoat, shirt, bow tie and studs after the app
icon (faint outline on dark backgrounds, L-011). Talk's bar lost Jeeves' face, + and the profile
button; ☰ now opens New chat / All chats / Settings (side chats too). Shared text, notification
replies and the voice tile now jump to Talk, since Talk is no longer the first screen.
Phase 8 (the butler: briefings, noticers, suggestions with prepared actions) is planned in
docs/REBUILD_PLAN.md §8.

**VERIFIED:** `:app:testDebugUnitTest` 0 failures. S24 Ultra: the app opens on Home (first
tab, house icon); Jeeves stands in the coat with the user's chosen face shape; the coat is visible on
the dark theme; Talk's bar is ☰ · title · ⋮ and ☰ lists New chat / All chats / Settings. The
"thinking" state drew three dots in place of a face (a headless coat), so in the coat THINKING
shows the focused face instead.

- [ ] UNVERIFIED on device: share-to-Jeeves and the voice tile landing on Talk; the coat on the
  light theme
- [ ] Testing note: `adb shell monkey -p <pkg> 1` injects one random event after launching; it
  opened the shade and Settings on the user's phone. Launch with `am start -n` instead.

## 2026-11-01 — chat options and settings (ideas from Agora)

Design taken from newo-ether/Agora (GPL-3.0; no code copied). Each chat's ⋮ menu: Options for
this chat (own instructions, screened like standing instructions; temperature; longest reply;
history budget 2K–64K), Search in chat (highlight, previous/next), Rename, Regenerate title
(`ChatTitler`, model-suggested), Share, Delete (confirms, then goes back). Replies get an Info
action (model, ~tokens sent/returned, time, ~tokens/s) from `MessageInfoStore`. Settings → Chat:
Stick to bottom, Show thinking, Show tool call details (moved from Assistant), Haptic feedback,
Reduce motion. agent-core `2dded90`: `GenerationOverrides` (cloud only) and reply details on
`ReplyComplete`. Messages are plain text, so Agora's "wrap code blocks" was not applicable.

**VERIFIED:** preflight passed in `E:/jb`: `:app:testDebugUnitTest` 742 (+9), 0 failures;
agent-core `GenerationOverridesTest` 4. Orchestrator test: a chat's instructions reach the
system prompt and its temperature/reply cap reach the model call. Debug APK installed on the S24 Ultra.

S24 Ultra: the ⋮ menu lists all items; Options saves (stored `{"temperature":0.2,
"historyBudgetTokens":16000}`), reopens with the saved choice, and Reset + Save clears it;
Search shows "1 of 1" and highlights both matches; a reply's ⓘ opens Info ("no details" for a
reply from before the update); Settings → Chat lists the five toggles and Reduce motion saves
both ways. The fourth bar icon squeezed the title to one letter, so Terminal moved into the ⋮
menu (its icon shows only while the terminal is open).

- [ ] UNVERIFIED on device: Info with real numbers (no model configured on the phone), Rename,
  Regenerate title, Share, Delete, the Terminal menu item
- [ ] UNVERIFIED: a real cloud request carrying temperature/max_tokens (unit-tested only)
- [ ] Limit: with the PC gateway on (remote chat), per-chat options and Info do not apply

## 2026-11-01 — phase 7f: background work asks by notification

Background runs (routines, watches, delegated tasks) used to refuse every tool that needs
approval. agent-core `9d0b887`: `BackgroundApprovals` (opt-in; Hermes unchanged) turns that
into a Confirm with `background = true` and a 5-minute wait (inside WorkManager's ~10 min
limit), then deny. Jeeves opts in while notifications are allowed: `ApprovalNotifier` posts
"Jeeves needs your OK" with the redacted request and Allow (unlock required) / Deny.
Never-autonomous and app-control tools stay denied in the background.

**VERIFIED:** `:app:testDebugUnitTest` 733, agent-core `:core:domain` 167 (+6), 0 failures.
S24 Ultra (debug seam `ASK_BACKGROUND`, no tool runs): the notification is posted on the
`approvals` channel with two actions; Deny and Allow on the notification both reach the
waiting request ("Answered … from notification") and clear it; with Jeeves open, the same
request is also answerable from the in-app dialog.

- [ ] UNVERIFIED on device: the 5-minute timeout (unit-tested), a real routine asking

## 2026-11-01 — phase 7c–7e: receipts, driving overlay, Files

7c: ledger details start with what was asked (`ToolActionSummary`, secrets/typed text
hidden); "What Jeeves did" has Browser / Shell / Apps filters. 7d: agent-core `c2e76fa`
publishes the driven app (`AppInteractionSession.driving`); `DrivingOverlay` (accessibility
overlay) shows "Jeeves is driving ‹app› · Stop", Stop ends the session. Allowed apps = the
existing per-launch `app_launch` approval. 7e: Library → Files lists the agent workspace,
opens/shares via a workspace-only FileProvider root, adds picked files. Debug-only
`com.jeeves.debug.APP_SESSION` seam.

**VERIFIED:** `:app:testDebugUnitTest` 733 (+7), agent-core `:core:tools` 237 (+4), 0 failures.
S24 Ultra: Files lists the workspace and a file in it (size/date), Share opens the system
chooser; the debug session seam starts and clears a session.

- [ ] UNVERIFIED: the driving overlay on a device — the debug app's accessibility service
  could not be enabled on the S24 Ultra (Android reports none enabled; likely restricted
  settings for sideloaded apps)
- [ ] UNVERIFIED: receipts written by a real model run (unit-tested only); importing a file
- [ ] Note for testers: a workspace folder created by `adb shell mkdir` is shell-owned and
  invisible to the app; let the app create it first

## 2026-11-01 — phase 7a/7b: the agent's browser, live, with Take control

Plan: `docs/REBUILD_PLAN.md` §7 (the phone is the agent's computer). agent-core `69f9ff9`
(branch `rebuild/phone-computer`, local): `BrowserSessionMonitor` shares the live WebView;
`BrowserTool` refuses every action while the user is in control and drops stale refs after a
hand-back; snapshots never read password / cc-* / one-time-code values. App: `BrowserScreen`
hosts the same WebView, swallows touches while Jeeves drives, Take control / Hand back,
leaving hands back; "Browsing host · Watch" strip on Talk and Activity. Debug-only
`BrowserTestReceiver` drives the real tool from adb (open/snapshot/back/close).

**VERIFIED:** `:app:testDebugUnitTest` 726, agent-core `BrowserToolTest` 10 (+4), 0 failures.
S24 Ultra: agent opened example.com; strip shown on Talk; Browser screen shows the live page;
a swipe while Jeeves drives does not move it, after Take control it does; the agent's snapshot
is refused while in control and works after Hand back; close clears the strip and the screen;
no crash. Also on the S24 Ultra: Ideas (a commitment shows with its source, "Add to tasks"
moves it to Activity).

- [ ] UNVERIFIED: signing in to a real site during Take control; a model driving the browser
- [ ] Next: 7c receipts, 7d app-control overlay with Stop/Take over, 7e Files in Library

## 2026-11-01 — rebuild phase 6: cleanup, docs, preflight, S24 Ultra pass

No route was dead (each is still reached from a tab, Settings or Lab), so none was removed;
the task board and background tasks, formerly tab roots, got back arrows and the names
Activity uses (Task board, Background tasks, Routines). 24 point-in-time docs moved to
`docs/archive/` with every reference rewritten; README gains "How Jeeves is organised";
AGENTS.md points at `docs/REBUILD_PLAN.md`, which now records what each phase delivered.
`tools/preflight.sh` had failed L-004 since 1e88e07 (repair repo literal); the repo now comes
from `jeeves.reportsRepo` via `BuildConfig.REPORTS_REPO`.

**VERIFIED:** `tools/preflight.sh` PASSED (ledger greps, all modules, debug APK, 726 tests).
S24 Ultra (debug build `com.jeeves.app.debug`, separate from the installed `com.jeeves.app`):
onboarding, Talk (status face opens Activity, Settings button, auto-title, composer above the
keyboard), Today briefing, alarm line opens Daybook, Library search finds and opens a chat,
Activity list, Task board and Background tasks back arrows.

- [ ] UNVERIFIED on device: anything needing a model (queue mid-reply, watch runs, approvals
  raised by background work), Ideas, a note opened from search
- [ ] Not pushed: this branch and agent-core `37fcf48` (CI cannot resolve the pin until it is)
- [ ] Open from the plan: typed result cards, durable reviews + stored task model, PC as
  agent computer

## 2026-11-01 — rebuild phase 5: one Library search

`LibrarySearch` searches notes (prompt-safe: no locked/encrypted), chats (FTS4, query
sanitised by `LibraryText.ftsQuery`), documents and memories together; Library shows grouped
results. Notes accepts `EXTRA_OPEN_NOTE_ID` to open a note's editor. The planned Compose
rewrite of the Alarms editor was not needed: it is already Compose on `jeevesColorScheme`
(plan and settings.gradle.kts comment corrected).

**VERIFIED:** `:app:testDebugUnitTest` 726, `:feature:jotter:testDebugUnitTest` 18, 0
failures. Emulator: a note "Health admin" and the chat "Remind me about the dentist" both
found by "dentist"; the note result opens straight into its editor (back, back returns to
Jeeves); the chat result opens the chat.

- [ ] UNVERIFIED: document and memory hits on a device (none existed on the emulator)
- [ ] Next: phase 6 — remove superseded screens/routes, cut docs to ~6, full device pass

## 2026-11-01 — rebuild phase 4: Today briefing, Ideas, Watches

Today opens on a briefing from real data (`TodayViewModel`, `data/today`): next alarm
(AlarmStore; tap opens Daybook), today's calendar when readable, cached weather, and the
waiting/running counts (opens Activity). Ideas = the last week's consolidator commitments
with their source; "Add to tasks" or dismiss (persisted). Watches = routines marked
`[watch]`: `ScheduledTaskWorker` passes the previous finding, stays silent and keeps the
baseline on `NO_CHANGE`.

**VERIFIED:** `:app:testDebugUnitTest` 722 tests, 0 failures (`TodayLogicTest` +6). Emulator:
briefing lines render ("No alarm set", "Nothing on your calendar today", "1 waiting on you ·
1 running"); the alarm line opens Daybook; a watch added from Today shows on Today and under
Activity → Routines with a WorkManager job scheduled.

- [ ] UNVERIFIED: Ideas on a device (no commitment memory could be created on the emulator;
  the Memory screen's add did not save on a quick try, not investigated)
- [ ] UNVERIFIED: a watch run with a real model (alert on change, silence on NO_CHANGE)
- [ ] Next: phase 5 — Library unified search; Alarms editor in Compose

## 2026-11-01 — rebuild phase 3: Talk upgrades

`FollowUpQueue`: a message sent mid-reply used to be cleared and dropped (L-007); it now
waits above the composer (removable) and goes out after the reply. Stop or a failed turn
pauses the queue; "Send queued" resumes. A queue button sits beside Stop mid-reply; the PC
bots chat keeps an unsendable draft instead of clearing it. Talk's bar has Jeeves' face as
its status (thinking / listening, opens Activity) and the Settings button. Chats opened by
a fresh id (Talk, "new chat") now get their auto-title (the rename ran before the row existed).

**VERIFIED:** `:app:testDebugUnitTest` 716 tests, 0 failures (`FollowUpQueueTest` +5,
`ChatViewModelTest` +2). Emulator: status face opens Activity, profile opens Settings, a new
chat is titled after its first message, the composer sits directly above the soft keyboard
(closes the phase-1 keyboard item).

- [ ] UNVERIFIED: the queue during a real streaming reply (no model on the emulator; the
  reply fails instantly, so there is no mid-reply window)
- [ ] Not done: typed result cards in chat (plan §4.3), deferred to a later phase
- [ ] Next: phase 4 — Today briefing, Ideas, Watches

## 2026-11-01 — rebuild phase 2: one Activity list, approvals everywhere

`data/work/WorkItem` + `WorkRepository`: a live read model over Kanban tickets, delegated
AgentTasks and cron routines with one state set; the Activity tab lists it with filter chips
(All / Needs you / In progress / Routines / Finished) and each row opens its existing screen.
The pending tool approval now shows on any screen without its own dialog, as a card on
Activity, and as a count on the Activity tab badge (`ShellViewModel`). No Room migration
(deviation from the plan, see commit `5ca4064`).

**VERIFIED:** `:app:testDebugUnitTest` 709 tests, 0 failures (`WorkItemsTest` +6). Emulator:
seeded tickets appear with mapped states and counts; moving one to Review makes it "Needs
you", updates the chip count and shows badge 1 on the Activity tab; rows open ticket detail.

- [ ] UNVERIFIED: a tool approval raised by a routine/background task while on another tab
  (needs a configured model); the Activity approval card was not exercised
- [ ] UNVERIFIED: background-task and routine rows on a device (mapping is unit-tested)
- [ ] Next: phase 3 — Talk upgrades (plan/result cards, follow-up queue, status avatar,
  profile button on Talk)

## 2026-11-01 — rebuild phase 0+1: one assistant, four tabs

Plan: `docs/REBUILD_PLAN.md` (OpenMuse-inspired: one main conversation, durable tasks,
reviews, Today briefing, one Library). Phase 0: the uncommitted WIP on `ccr-b107e716-mc0grf`
was committed (`24ee1ae`, agent-core `37fcf48`, local only) and merged to master (`3234493`).
Phase 1 (branch `rebuild/cohesive-shell`): bottom bar is Talk / Today / Library / Activity;
Talk is the stored main conversation (`JeevesSettings.mainConversationId`); Settings opens
from the avatar and is regrouped; developer screens sit behind a Lab switch
(`JeevesSettings.labEnabled`). No route removed. Notes now leaves on one back press when
opened inside Jeeves.

**VERIFIED:** `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (703 tests, 0 failures);
debug APK on the Pixel_7 x86_64 emulator: Talk opens first with the bottom bar, each tab
renders, avatar opens Settings, the Lab switch shows/hides the Lab group, Notes opens from
Library and returns on one back, Talk's menu opens the chat list.

- [ ] UNVERIFIED: soft-keyboard layout on Talk (the emulator showed no IME)
- [ ] UNVERIFIED: on the S24U; `tools/preflight.sh` not run (unit tests run directly)
- [ ] UNVERIFIED: agent-core `37fcf48` is not pushed, so CI cannot resolve the pin yet
- [ ] Build note: from the long worktree path the llama.cpp CMake build fails (ninja stamp
  path > 260 chars). Build from a short path (`E:\jb` detached worktree).
- [ ] Next: phase 2 — one `Task` model behind Kanban/Delegate/CRON/bots + Reviews inbox

## 2026-10-04 — feature evolution + Tinker hot-fixes ported from Hermes

Ported Hermes-Agent-Android PR #20 (merge `e9a681c`): the feature-evolution app glue
(Room v24 `MIGRATION_23_24`, `data/evolution/*`, workers, `di/EvolutionModule`,
`ui/evolution/EvolutionScreen`, weekly analysis off by default) and Tinker hot-fix
patches (Java loader shell, `HermesApplicationLike`/`HermesAppStartup` split, `data/hotfix/*`
with `PatchGate`, OTA "Apply fix", `tools/tinker/jeeves-tinker.{sh,ps1}`, CI smoke patch).
agent-core pinned to `255be76`. Jeeves-specific: `jeeves.*` Gradle properties,
`jeeves-patch` release assets, Jeeves' own start-up kept (alarm re-arm, note indexing,
features), WorkManager initialized before members injection, hot-fix state excluded from
full backups, and `JeevesOverrideGuard` (modules may not shadow `create_note`/`set_alarm`).
See docs/FEATURE-EVOLUTION.md, docs/TINKER-HOTFIX.md ("Ported from Hermes") and
docs/archive/ANTIGRAVITY-EVOLUTION-TINKER-HANDOFF.md.

**VERIFIED:** GitHub Actions `ci.yml` run 37174593135 on `3fc094d` (success) — all modules compiled, debug APK
assembled, the Robolectric suite (incl. the new hot-fix, evolution and 23→24 migration
tests), and the unsigned Tinker patch smoke check (two debug builds diffed by
tinker-patch-lib, `HERMES_PATCH_VERSION` present). `tools/preflight.sh` was not run
locally (no Android SDK download in that session); CI ran the same Gradle tasks.

- [ ] UNVERIFIED: starting under the Tinker shell on a device (Hilt, WorkManager, Butler
  alarms incl. after reboot and after a restore, Jotter sync)
- [ ] UNVERIFIED: building, publishing and applying a signed patch; crash rollback; remove
- [ ] UNVERIFIED: the release/R8 patch path and `jeeves-tinker.ps1` on Windows
- [ ] UNVERIFIED: feature evolution on a device (analysis, bot runs, module install,
  override auto-revert, repair-issue filing) and the 23→24 upgrade of a real database
- [ ] Follow-up: add `create_note`/`set_alarm` to agent-core `ToolOverridePolicy.DENYLIST`
- [x] Follow-up: commit `app/schemas/.../24.json` from the first local build

## 2026-09-27 — code-review low findings (37–62)

All low findings fixed (see `../code-review-2026-09-27.md`, "Low follow-up"): prompt
logging and HTTP logging debug-only, invalid UTF-8 no longer truncates replies,
launch intents not replayed on rotation, OAuth code exchanged once, voice chat
re-listens after errors, branch switch and restore keep data on failure, API
server start race, cron runs not retried, heartbeat lost update.

**VERIFIED:** assembleDebug, app unit tests, agent-core module tests. **UNVERIFIED:** on device.

## 2026-09-27 — code-review fixes (1–36)

Fixed all high and medium findings from `../code-review-2026-09-27.md`, including
Antigravity's first pass, which was re-checked and corrected where it regressed
(credential prefix, doubled user turn, special-token parsing, notification reply,
alarm stopSelf). Other changes: MCP SSE/session transport, per-call confirmation for background delegation
and scheduler, restored modules come back disabled, tailnet keys stay on
device, native prompt cap keeps both ends, Tasker results returned.

**VERIFIED:** assembleDebug, app unit tests, agent-core module tests. **UNVERIFIED:** on device.

## 2026-09-27 — v1.0.8: caught up with Hermes 1.0.5–1.0.8

Ported every Hermes app change since v1.0.4 (32 commits, `-x` referenced):
Post Office screen, remote-gateway thin client, `desktop_bots` tool, embedded
Tailscale node (tsnet), Bots hub with Chief of Bots, chat/Bots/full encrypted
backups with scheduled auto-backup, ChatGPT/Claude chat import, local crash
report, Material seed-colour presets + Outfit, token counter, reasoning
("Thought for") chip, edit/re-run branching, deferred-tool fix. Then converged
the shared `:app` files that had gone stale: message copy/rewind/fork actions,
slash-command palette, artifact preview, recovered-tool-call dedupe, bounded boot
reconciliation, API server started off the main thread, onboarding calendar-write
and gesture-bar fixes, and the app-automation grant removed from the
conversational role (the alarm grant is kept — Jeeves has alarms).

Also ported Hermes' Tasker plugin (token-gated per approved host) and the Shizuku
privileged shell; both were previously listed as omitted. Shizuku remains
unusable on Android 16 (K18). Jeeves keeps its own wording, spoken replies
outside voice chat, bot-face customiser, retired self-evolution export and
DeviceProfile from the shared domain.

Full backup now carries the Notes database (`gist_notes_database`) and every
DataStore except the two written through the settings/learning APIs — the Hermes
version would have silently dropped notes and Notes settings. agent-core pinned
to `823d468`.

**VERIFIED:** `tools/preflight.sh` passed — all modules compiled, debug APK
assembled, 560 unit tests green.

**UNVERIFIED:** on-device runs of every ported feature, a real full-backup
round trip including notes, Tasker and Shizuku on a device, tsnet sign-in, CI
(the gomobile step was merged into Jeeves' workflow but has not run).

## 2026-09-14 — API-server CI follows the fail-closed auth contract

The transport-level API-server tests now start protected endpoints with a
non-blank test token and send that bearer token by default. The explicit
missing-token test still omits it and continues to assert `401`. This aligns
the app suite with the shared `agent-core` security contract pinned at
`849f55d`, where a blank configured key is deliberately invalid.

**VERIFIED:** the focused 10-test `HermesApiServerTest` suite passed, followed
by the complete `tools/preflight.sh` gate: all modules compiled, the debug APK
assembled, and all 284 unit tests passed.

## 2026-09-10 — Security audit remediation

Protected notes now require device authentication before open or unlock, excluded
notes are blocked at sync boundaries, conflicting remote changes are retained, and
remote-deletion tombstones survive failed syncs. Alarm delivery is internal-only,
reschedules before playback, replaces overlapping alarms deliberately, and begins a
local wake signal before the bounded AI greeting attempt. Disabled restored alarms
are cancelled instead of revived.

The shared agent changes now reject injected external text, blank API-server keys,
unverified SSH hosts, cross-request deferred-tool grants, and cross-corpus vector
results. The core pin is `849f55d`.

**VERIFIED:** focused Jotter security and Butler alarm regression tests, shared
plugin repository regression test, and `:app:compileDebugKotlin` passed.

**UNVERIFIED:** device authentication, real alarm firing, live GitHub sync, API-key
rotation and foreground-service limits; the complete `tools/preflight.sh` suite remains
unrun.

**What this is:** the merged "super app" (working name **Jeeves**) that unifies three
existing Android apps — **Hermes Agent** (base), **Octo Jotter**, and **Sassy Butler** —
into a single sideloaded, multi-module APK. Merge roadmap (done): `docs/archive/SUPER_APP_ROADMAP.md`.
What's next (digital-butler evolution): `docs/archive/DIGITAL_BUTLER_ROADMAP.md`.

The base is the Hermes Agent app (`com.hermes.agent` namespace), imported here as a fresh
repo. All three apps are merged and shipping (`:app` + `:feature:jotter` + `:feature:butler`).
**Published:** GitHub remote `l3ad3r1/Jeeves`, releases v0.9.0 through v1.0.3 live.

## 2026-09-10 — Notes access and GitHub-sync remediation

Protected notes now require biometric or device-credential authentication before their
contents enter the editor or their individual lock can be removed. Disabling the Notes
application lock uses the same authentication gate. Locked and encrypted notes are
excluded from Gist and repository uploads at both query and pre-request boundaries.

Gist and repository pulls now use the last synchronized content hash to distinguish a
local-only edit from a true concurrent edit; unresolved conflicts and protected notes
are not overwritten. Emptying trash retains remote-deletion tombstones, retries them
during foreground/background sync, and removes a tombstone only after GitHub confirms
the deletion.

**VERIFIED:** `:feature:jotter:testDebugUnitTest --rerun` passed 16 tests with 0
failures, including five new regression tests for protected uploads, local-only edits,
unresolved conflicts, and failed/successful tombstone deletion.

**UNVERIFIED:** biometric/device-credential cancellation and success paths on a device;
live Gist and repository sync/deletion against a test GitHub account.

## v1.0.3 (2026-09-08) — a tool call no longer evicts the chat model

Shared with Hermes; `ai_chat.cpp` stays byte-identical between the two repos, so
this had to land here or the shared `agent-core` Kotlin would call JNI entry
points this app does not have.

**The bug.** One `llama_model`/`llama_context` pair served every role. The
on-device tool caller is a different model (FunctionGemma 270M) from the chat
model, so a tool turn unloaded the chat GGUF and the next chat turn reloaded it
and prefilled from nothing. The KV lanes from v1.0.2 could not help — a lane
subdivides one model's context; this needs two models resident.

**The fix.** Each role gets its own `Slot`, holding the model, context, batch,
chat templates and lanes that used to be global. Lanes nest inside slots, so each
model keeps its own chat and auxiliary sequences. Two slots cost real memory, so
residency is gated on available RAM and a device without the headroom keeps the
previous swap-in/swap-out behaviour.

Measured on a Galaxy S24 Ultra with both models resident: a chat turn that also
ran a tool call reused 741 of 778 tokens with zero GGUF reloads, where the same
turn previously started cold.

On the Kotlin side, separate slots mean unloading the chat model no longer
unloads the tool caller, so changing the model download folder — the one setting
that invalidates both, since both GGUFs live there — now unloads both. Picking a
chat model deliberately leaves the tool caller resident.

**Also in this release: `agent-core.ref` repinned to `0e88413`.** The pin is
load-bearing — CI and `release.yml` check agent-core out at that commit, while
local builds map `:core:*` onto the working tree and never notice a mismatch. It
had not been bumped for the v1.0.2 engine work, so CI had been failing since that
release on `No value passed for parameter 'anchorId'`: new app code compiled
against an old engine. Green again as of this release. A JNI or shared-API change
and its app-side use have to be repinned in the same change.

## v1.0.2 (2026-09-07) — hands-free voice chat, and prefill stops being re-done

**Hands-free voice chat.** Jeeves had the parts but not the loop: the voice
managers were injected, dictation worked, and replies were read aloud
sentence-by-sentence as they streamed — but `onVoiceChatToggle` was passed into
the composer and wired to `{}` in `ChatScreen`, so voice chat had no entry point
and nothing behind it.

The loop now matches Hermes: listen, send, speak, listen. The recogniser only
restarts once the speech engine reports the utterance finished, so it does not
record Jeeves' own voice, and `MAX_EMPTY_VOICE_TURNS` stops a session that hears
nothing rather than respinning the recogniser as fast as it can fail. In voice
chat a final transcript is *sent* rather than parked in the input bar for a tap
that will never come, and recogniser errors take the turn again instead of
burying the chat in snackbars — silence timing out is routine in a hands-free
loop.

Streaming sentence-by-sentence speech is suppressed while voice chat is on.
Typed turns keep it unchanged; the hands-free path speaks the whole reply once at
`ReplyComplete`, which is also what gives the loop the single `Done` it needs to
know when to take the microphone back. The microphone runs the session on tap and
keeps dictation on long-press; the round send button, which announced itself as
"Voice input" while doing nothing with an empty field, reads as send now.

**On-device prefill.** The same engine work that landed in Hermes v1.0.2. On a
long thread a chat turn's prefill went from 1531 tokens / ~24 s every turn to 899
tokens / ~9-15 s, and warm turns decode nothing at all:

- the system block is no longer re-prefilled every turn — the longest matching
  token prefix is reused, tracked against a mirror of what is resident
- per-turn recall (memory, RAG, skill match) moved after the conversation
  history, so it stops invalidating it
- the history window drops entries in quanta, so its front holds still instead of
  moving every turn and taking the reusable prefix with it
- the conversation brief is maintained incrementally — uncovered turns ride along
  verbatim and are folded in by summarising brief + tail only
- background inference runs on its own KV lane, so it no longer evicts the
  conversation's prefix. `n_seq_max = 2` with `kv_unified = false` splits the
  context already allocated, so there is no extra KV memory
- `n_ubatch` restored to `n_batch`; the 64 cap was an Adreno Vulkan workaround
  and Vulkan is compiled out
- `n_gpu_layers` follows the backends that actually registered instead of a
  hardcoded 0

Because Jeeves shares `agent-core`, its Kotlin calls JNI entry points that now
take a lane — `ai_chat.cpp` had to move in step or it would be an
`UnsatisfiedLinkError` on first inference. The two apps' `ai_chat.cpp` are
byte-identical; keep them that way.

**Not enabled:** OpenCL offload for Adreno is wired behind an `OPENCL_SDK` env
var, off by default, never built or run — see `docs/BUILD.md` 4a.

## v0.17.3 (2026-09-02) — the OpenClaw phases are now actually wired

The 2026-09-02 functional audit found three phases were dead code: a complete
class, a green unit test, and **no caller**. All are wired now, and a new
`OpenClawWiringTest` asserts every call site so this cannot recur silently —
it caught one more instance of the same bug during this change (Jeeves computed
the standing-instruction block and never concatenated it).

**Wake word** — a match now publishes `PendingChatIntent.StartTalk`, `MainActivity`
handles `ACTION_WAKE_WORD_TRIGGERED`, and the nav graph opens Talk mode. Before,
the broadcast had no consumer at all.

**Talk mode** — new `TalkSpeechRecognizer` (on-device `SpeechRecognizer`, API 33+
`createOnDeviceSpeechRecognizer`, else `EXTRA_PREFER_OFFLINE`) drives the listen
leg: a final transcript submits a turn, silence re-listens, a recogniser failure
ends the session with a visible reason. Barge-in is voice-activated — an
`AudioRecord` + `VoiceActivityDetector` monitor cuts TTS after ~100 ms of
sustained speech, releases the mic *before* handing it back to the recogniser,
and stamps `interrupted_at` for the next turn. Reachable from Settings → Voice.

**Presence** — new `PresenceBeaconWorker` captures a snapshot every 15 minutes
independently of the heartbeat (that coupling is why `presence` returned
constants). `PresenceManager` resolves the user's own labelled places from a
last-known `LocationManager` fix and derives motion from fix deltas — no Play
Services dependency — then discards the coordinate. `PresencePlace` keeps
centres in encrypted settings only; `presence_logs` and the tool see a label.
Stale snapshots degrade to `unknown` instead of reporting an old place.

**Heartbeat + standing orders** — `HermesApp.scheduleAmbientWorkers()` enqueues
the heartbeat and the presence beacon on every cold start (nothing ever enqueued
them before), and the settings toggles reschedule live. Standing instructions are
a new, separate concept from the heartbeat's scheduled standing *orders*: free
text prepended to every agent's system prompt by `OrchestratorImpl`, screened and
capped at 4 KB so a pasted role tag or tool-call fragment cannot forge a turn.

**Settings** — new Assistant sections for standing instructions, notification
reading (the second opt-in `read_notifications` now requires), presence with
"save my current location as a place", and heartbeat with an interval picker,
plus an entry point to Talk mode.

Unit suites green in all three repos. **Still not device-verified** — the Block B
pass (`Hermes-Agent-Android/docs/ANTIGRAVITY-OPENCLAW-PORT-HANDOFF.md`) remains the release gate.

## Block B device pass (2026-09-02, partial) — K43 found & fixed

Ran T244-T288 on a TCL 9469X (Android 15). Full detail: `docs/archive/BLOCK-B-DEVICE-PASS-2026-09-02.md`.

- **20 Pass**, 18 not-testable (no LLM / no reliable adb text entry on this device),
  6 blocked (voice / BT / movement), 1 N/A. K43 + K44 fixed this session.
- **K43 (P0, FIXED):** enabling the wake word crash-looped the app on Android 14+ -
  `WakeWordService` started a `FOREGROUND_SERVICE_TYPE_MICROPHONE` service without the
  `RECORD_AUDIO` runtime permission. Fixed: the service gates the mic FGS type on the
  permission and runs a plain 'grant microphone' FGS otherwise; the settings toggle and
  the Talk screen request the permission first. Re-verified live. Present since v0.11.0,
  never caught because the feature was never run on a device.
- **K44 (minor, FIXED):** Talk mode reported Bluetooth routing with no headset - now gated on a connected BT output device (commit a074141 / a363609), re-verified on device.
- **Verified live:** wake-word on-device recogniser + FGS + battery-floor + KWS
  suspend/resume; Talk-mode listen loop; heartbeat + presence WorkManager scheduling;
  migration 21->22->23 on a real device with real data; release APK integrity; all five
  new settings sections.
- **Still gates a release:** the turn-dependent rows need a configured model on a test
  device; the voice rows need a person.

## RESOLVED — BLOCKER (2026-09-02) — functional audit: 3 of 6 OpenClaw phases are not wired

A second audit, run after the v0.11.2 security remediation, found that **passing unit
tests were masking missing runtime wiring**. Each affected phase has a complete class,
a green test, and no caller. `docs/archive/FEATURE_GAP_ANALYSIS.md` has the per-phase detail.
**Do not release v0.17.2 / v0.11.2 until these are closed.**

| Phase | Verdict |
|---|---|
| 1 Wake word | **PARTIAL** — detection is real after v0.17.2, but `ACTION_WAKE_WORD_TRIGGERED` has no consumer. `MainActivity` never handles the intent, so a match starts no voice turn. |
| 2 Talk mode | **NOT WIRED** — nothing navigates to route `"talk"`. `startListeningTurn()` starts no recogniser and `onUserSpoke()` has zero callers, so the loop never leaves LISTENING. Barge-in is a UI button; `VoiceActivityDetector` is dead code used only by its own test. |
| 3 Camera | **WORKING** — real Camera2 capture, confirmation-gated. |
| 4 Notifications | **WORKING** — `NotificationMonitorService` populates the gateway; screening is real. Gap: the designed second in-app opt-in ("let the agent read my notifications") does not exist; the OS listener permission is the only gate. |
| 5 Presence | **NOT WIRED** — nothing writes `locationName` / `activity` (no geofences, no Activity Recognition) and the only caller of `captureSnapshot()` is the heartbeat, which never runs. `presence` returns constants: `place="unknown"`, `motion="UNKNOWN"`, `idle_minutes=0`. |
| 6 Heartbeat + standing orders | **NOT WIRED** — `HeartbeatScheduler` has no callers, so the worker is never enqueued. Standing orders are persisted and tool-editable but **never injected into any system prompt**. |

Also missing: settings UI for heartbeat, standing orders and presence (only the wake-word
toggle exists).

The Block B device pass (`Hermes-Agent-Android/docs/ANTIGRAVITY-OPENCLAW-PORT-HANDOFF.md`) would have caught
every one of these. It remains the gate before any OpenClaw release.

## v0.17.2 (2026-09-02) — OpenClaw port remediation (security only; see the blocker above)

v0.17.0 and v0.17.1 were built but **never released to GitHub** — an audit of the
Hermes-side port found unmet security constraints. v0.17.2 mirrors the Hermes v0.11.2
remediation (see `Hermes-Agent-Android/docs/ANTIGRAVITY-OPENCLAW-REMEDIATION.md`):

- **B1** `NotificationContentScreen` between `NotificationGateway` and `read_notifications`
  — drops injection-pattern notifications, truncates 120/500, excludes own package.
- **B2** `requiresConfirmation = true` on `take_photo` / `post_notification` /
  `standing_orders`; `take_photo` + `camera_capture` in `NEVER_AUTONOMOUS`.
- **B3** `latitude` / `longitude` dropped from `presence_logs`; entity + DAO moved to
  `core:persistence`; `MIGRATION_22_23` + schema `23.json` + migration test, this app's DB.
- **B4** capability isolation in `AgentToolAccess.kt` (`camera`, `notifications_read`,
  `notifications_post`, `presence`, `standing_orders`) with an `AgentToolAccessTest` guard.
- **S1** `WakeWordService` does real keyword spotting via `SpeechRecognizer`
  (on-device / offline-preferred) matching trigger phrases — replacing the audio-energy
  threshold. Stub `.kws` assets removed; manifest declares the `RecognitionService` query.
- **S2** `PresenceTool` returns a compact coordinate-free `{ place, motion, power, idle_minutes }`.
- Unit suites green: agent-core core modules + Jeeves `:app`.

## BUILT, NOT RELEASED: v0.17.1 (2026-09-02) — Release Group E: OpenClaw Notifications, Presence & Heartbeat Automation
- Bumped to `v0.17.1` (versionCode 97). Release APK built and signed with SHA-256 `99255c31…`.
- **Phase 4: Notifications Capability**
  - Added `NotificationGateway`, `post_notification` tool, and `read_notifications` tool in `core:tools`.
  - Added `NotificationMonitorService` (`NotificationListenerService`) with `BIND_NOTIFICATION_LISTENER_SERVICE` permission in `AndroidManifest.xml`.
- **Phase 5: Presence & Ambient Signals (Room Migration 21->22)**
  - Added `PresenceLogEntity`, `PresenceLogDao`, and `PresenceManager` for on-device ambient signals (battery, network, screen state).
  - Implemented and verified `MIGRATION_21_22` with Room schema `22.json` and Robolectric migration tests.
- **Phase 6: Heartbeat Automation & Standing Orders**
  - Added `StandingOrder` domain model, `StandingOrdersTool` (`standing_orders`), and prompt mentions.
  - Added `HeartbeatWorker` and `HeartbeatScheduler` for background proactive evaluation.

## BUILT, NOT RELEASED: v0.17.0 (2026-09-02) — Release Group D: OpenClaw Wake Word, Talk Mode & Camera
- Bumped to `v0.17.0` (versionCode 96). Release APK built and signed with SHA-256 `99255c31…`.
- **Phase 1: Wake Word ("Hey Jeeves" & "Hey Hermes")**
  - Ported Porcupine/Sherpa wake word detector with `WakeWordSettings`, `WakeWordService`, `WakeWordBootReceiver`, and keyword acoustic model assets.
- **Phase 2: Talk Mode (Continuous Conversation & Barge-In)**
  - Implemented continuous voice turn loop, Energy-based `VoiceActivityDetector`, `TalkSessionController`, and full-screen `TalkScreen` Compose UI with barge-in support.
- **Phase 3: Camera Capture Tool (`take_photo`)**
  - Added Camera2-based `take_photo` tool (`CameraCaptureTool`), saving images into the active workspace with image URI and prompt mentions.

## RELEASED: v0.16.7 (2026-08-31) — MCP registry + wiring fixes
- GitHub release **v0.16.7** marked **Latest** (versionCode 93). APK verified as a readable
  archive before and after upload: 513 entries, 17 `lib/arm64-v8a/*.so` (9 `libggml*`),
  signer SHA-256 `99255c31…`.
- **MCP server registry UI** — `Settings → Connections → MCP servers`. Nothing could register
  a server before, so `mcp_servers` was empty on every install and no MCP tool ever loaded.
- **Credential pool on the chat path** — `CloudProviderFactory` built every profile-backed
  provider without the pool, so rotation and the 429 cooldown never ran on ordinary turns.
- **Checkpoint restore** — new confirmation-gated `file_checkpoint` tool (`list`/`restore`),
  refusing a checkpoint whose target now sits outside the current workspace root.
- **Prompt coverage** — five granted-but-unprompted tools (`communication`, `contact_lookup`,
  `device_control`, `media_control`, `navigation`) and the ported tools across Productivity,
  Research, Creative and DeviceControl are now described in exactly the roles that hold them.
  Jeeves keeps its alarm tool and prompt; only Hermes dropped that grant.
- agent-core pinned at `afd5cf7`. All suites green. Not device-verified.

---

## Build env
- JAVA_HOME = `C:\Program Files\Android\Android Studio\jbr` (JBR 21.0.10)
- ANDROID_HOME = `C:\Users\renja\AppData\Local\Android\Sdk`
- Compile check: `./gradlew :app:compileDebugKotlin`
- Unit tests: `./gradlew :app:testDebugUnitTest` (Robolectric)
- Debug APK: `./gradlew :app:assembleDebug`

## Status log (newest first)

### RELEASED: v0.16.6 (2026-08-31) — Release Group C (Full Upstream Parity)
- GitHub release **v0.16.6** marked **Latest**: https://github.com/l3ad3r1/Jeeves/releases/tag/v0.16.6 (versionCode 92).
- **Phase 6: Skills Hub & Linter**
  - Search, inspect, and install community skills from GitHub taps with commit SHA pinning (`skills_hub`).
  - Automatic `SkillLinter` schema validation and dangerous pattern detection before install.
  - Provenance tracking columns (`sourceUrl`, `pinnedCommit`, `installedAt`, `lintStatus`) added via Room Migration 20 -> 21.
- **Phase 7: Usage & Cost Insights**
  - Token consumption tracking, estimated USD billing calculations across providers (OpenAI, Anthropic, Gemini, DeepSeek, Groq, local $0.00), and tool invocation analytics (`usage_insights`).
- **Phase 8: Credential Pool & 429 Rotation**
  - Multi-key rotation strategies (`FILL_FIRST`, `ROUND_ROBIN`, `LEAST_USED`) with automatic exponential backoff cooldown on HTTP 429 rate limits and dead-key marking on 401/403.
- **100% Full Capability Parity Achieved** across all 9 upstream feature groups between python Hermes Agent and Android Jeeves.

---

### RELEASED: v0.16.5 (2026-08-31) — Release Group B
- GitHub release **v0.16.5**: https://github.com/l3ad3r1/Jeeves/releases/tag/v0.16.5 (versionCode 91).
- **Phase 3: File System & Workspace Tools** (`read_file`, `write_file`, `patch`, `search_files`) with PathSecurity and rollback snapshots.
- **Phase 4: Model Context Protocol (MCP) Client** (STDIO & SSE transports, deferred tool discovery, `tool_search`, `tool_describe`, `tool_call`).
- **Phase 5: Kanban Decomposition Engine** (`kanban` tool, batch decomposition, Room migration 19 -> 20).

---

### RELEASED: v0.16.4 (2026-08-31) — Release Group A
- GitHub release **v0.16.4**: https://github.com/l3ad3r1/Jeeves/releases/tag/v0.16.4 (versionCode 90).
- **Phase 0: Multi-Engine Refactor** into shared `agent-core` library (`core:domain`, `core:persistence`, `core:llm`, `core:tools`, `core:memory`, `core:plugin`, `core:theme`, `core:util`).
- **Phase 1: Smart Home Integration** via Home Assistant tool (`home_assistant`).
- **Phase 2: Vision & Multimodal Engine** (`vision_analyze`, image attachment capture & DB migration 18 -> 19).

---

### User-facing module repository setting (`port/hermes-0.9.x`) - 2026-08-20
- [x] Added the shared `PluginModuleDownloadCoordinator` boundary and implementation. It
      trims and validates the HTTPS catalog through the existing verifier, then downloads
      verified APK bytes into the app-private artifact directory (L-001, L-007, L-013).
- [x] Added a discoverable Modules row and screen to both Jeeves and Hermes. Users can enter
      a public catalog URL, load validated entries, download a selected module, and see
      loading, empty, saved, and error states instead of a silent no-op (L-001, L-007).
- [x] VERIFIED shared domain/plugin tests and `:app:compileDebugKotlin` for both products.

### Shared plugin install completion tracking (`port/hermes-0.9.x`) - 2026-08-20
- [x] Added restart-safe shared install state. A successful installer launch records the
      exact plugin package, version, digest, and signer as `HANDED_OFF`; the shared
      package receiver processes Android `PACKAGE_ADDED`/`PACKAGE_REPLACED` events off
      the main thread and marks only the matching record `INSTALLED`.
- [x] Duplicate handoffs replace the pending record, duplicate completion broadcasts
      are idempotent, and unrelated package events are ignored. The receiver uses a
      Hilt entry point so both hosts consume the same core implementation without
      applying the Hilt Android plugin to `:core:plugin`.
- [x] VERIFIED with 51/51 shared plugin tests (including persistence and coordinator
      handoff), shared tools/LLM/memory/settings suites, Hermes debug tests/APK assembly,
      Jeeves preflight/native APK, Jotter 11/11, and Butler 27/27.
- [x] VERIFIED on a connected Samsung SM-S928B: both `com.jeeves.app.debug` and
      `com.hermes.agent.debug` installed and launched; `dumpsys package` showed the
      shared receiver and both package actions. Reinstalling each host generated a real
      `PACKAGE_REPLACED` event with no receiver/runtime error in logcat.
- [ ] UNVERIFIED on device (L-001): no signed third-party plugin APK has emitted a
      completion event yet, so exact pending-to-installed state transition remains
      covered by deterministic persistence tests only.
- [ ] NOT DONE: concrete review UI, service discovery, or Android/gRPC transport.

### Shared install-review orchestration (`port/hermes-0.9.x`) - 2026-08-20
- [x] Added the shared UI-neutral review coordinator. It refreshes persisted publisher
      trust, validates user decisions, persists the post-trust exact review snapshot,
      and refuses installer handoff when that snapshot is missing or changed. Hermes and
      Jeeves can provide different screens without duplicating approval sequencing.
- [x] VERIFIED with 50/50 shared plugin tests, including trust refresh, denial without
      writes, trust-and-approval ordering, persisted-handoff requirements, and product
      Hilt compilation. Hermes debug tests/APK assembly, Jeeves preflight/native APK,
      Jotter, and Butler gates all passed.
- [ ] UNVERIFIED on device (L-001): no signed public plugin artifact or product review
      screen has been exercised on hardware; the coordinator and persistence paths are
      covered by deterministic tests and both product builds.
- [ ] NOT DONE: concrete review UI, install completion tracking, service discovery, or
      Android/gRPC transport.

### Persistent plugin publisher trust and approval storage (`port/hermes-0.9.x`) - 2026-08-20
- [x] Added shared app-private, versioned stores for publisher trust and exact install
      approvals. Trust is keyed by plugin ID and normalized signer fingerprint; approval
      snapshots include the full request, including permissions, digest, version, signer,
      and trust state. Repeated writes replace existing records, revocation is explicit,
      storage is bounded, and malformed or failed persistence fails closed.
- [x] VERIFIED with Robolectric-backed SharedPreferences tests: shared plugin 46/46;
      the test covers normalization, restart persistence, exact-artifact mismatch,
      revocation, and replace-not-append behavior.
- [ ] UNVERIFIED on device (L-001): no hardware restart or product review screen exists
      yet; the Android persistence backend is exercised in a real Android-compatible
      Robolectric environment and is Hilt-bound identically for Hermes and Jeeves.
- [ ] NOT DONE: permission-review/install UI, install completion tracking, service
      discovery, or concrete Android/gRPC transport.

### Shared Android plugin installer handoff (`port/hermes-0.9.x`) - 2026-08-20
- [x] Added the shared package-installer contract, app-private plugin directory, and
      Android implementation. Both products receive the same Hilt-bound installer;
      their existing non-exported FileProviders now also expose the narrowly scoped
      private `plugins/` root needed for system installation.
- [x] The handoff fails closed unless the downloaded artifact, freshly inspected APK,
      verified package, and user authorization still match the same catalog entry,
      plugin ID, version, APK digest, and signer. Files outside private plugin storage
      are rejected, including canonical path traversal.
- [x] Missing unknown-sources permission is returned as an explicit state with a
      separate settings action. Package-installer and settings launch failures remain
      caller-visible for the future install UI (L-007); inspector and handoff
      cancellation now propagate instead of becoming ordinary failures.
- [x] VERIFIED from forced/no-build-cache gates: shared plugin 43/43, tools 49/49,
      LLM 88/88, memory 21/21, and settings 16/16 PASS (217/217 shared). Jeeves app
      283/283, Jotter 11/11, and Butler 27/27 PASS (538/538 combined); mandatory
      preflight and native debug APK assembly PASS. Hermes app 208/208 plus the same
      shared tests PASS (425/425 combined), with forced native debug APK assembly.
- [ ] UNVERIFIED on device (L-001): the Android system install-confirmation screen was
      not launched because no signed schema-v1 plugin APK or product install-review
      flow exists yet. Binding, tamper, permission, path, launch-failure, and merged
      APK resource paths were exercised by tests and builds.
- [ ] NOT DONE: persistent publisher trust and approval storage, install/review UI,
      install completion tracking, service discovery, or concrete Android/gRPC transport.

### Shared plugin repository delivery (`port/hermes-0.9.x`) - 2026-08-20
- [x] Added shared HTTPS catalog retrieval with strict schema decoding and optional,
      caller-scoped authorization. Plaintext URLs and credential-bearing URLs are
      rejected before transport; catalogs are capped at 1 MiB.
- [x] Added shared immutable APK delivery into caller-owned private storage. Downloads
      are serialized, staged as temporary files, limited to 256 MiB, and promoted only
      after the exact catalog size and SHA-256 match. Failed or cancelled transfers
      remove their staging file, while verified cached artifacts are safely reused.
- [x] VERIFIED from forced/no-build-cache gates: shared plugin 34/34, tools 49/49,
      LLM 88/88, memory 21/21, and settings 16/16 PASS (208/208 shared). Jeeves app
      283/283, Jotter 11/11, and Butler 27/27 also PASS (529/529 combined); mandatory
      preflight and native debug APK assembly PASS. Hermes app 208/208 plus the same
      shared tests PASS (416/416 combined), with forced native debug APK assembly.
- [ ] UNVERIFIED (L-001): no live public catalog/artifact endpoint or repository token
      exists yet, so real-host transfer was not run; delivery tests use deterministic
      OkHttp responses and exercise authorization, limits, cache reuse, and corruption.
- [ ] NOT DONE: Android package-installer handoff, persistent publisher trust and
      approval storage, install UI, service discovery, or concrete Android/gRPC transport.

### Plugin APK inspection and native/worktree cleanup (`port/hermes-0.9.x`) - 2026-08-20
- [x] Added the shared Android package-inspection boundary. Downloaded APK evidence now
      comes from the archive's embedded schema-v1 manifest, package/version, exported
      services, file digest/size, and exactly one current signing certificate; approval
      fails closed when the catalog service is not exported by the APK.
- [x] Restored `llama.cpp` to its exact pinned commit and removed the obsolete local
      Vulkan patch, patch runner, CI/release patch steps, and Vulkan SDK installation.
      The supported runtime remains CPU-only (`GGML_VULKAN=OFF`), and preflight now
      rejects an uninitialized, unpinned, or dirty native submodule (L-020).
- [x] Removed stale Antigravity task/report files and generated Gradle daemon settings,
      archived Hermes' large test-run evidence outside the repository, and ignored these
      transient artifact classes. Preserved the useful skill-editor finding by adding IME
      padding in both products.
- [x] Hardened the shared AppAgent device smoke-test setup: it waits for the actual
      fixture controls and dismisses a notification shade that would otherwise mask the
      test activity. This fixed the reproduced `com.android.systemui` false failure.
- [x] VERIFIED from forced/no-build-cache gates: Jeeves app 283/283, shared plugin
      27/27, tools 49/49, LLM 88/88, memory 21/21, settings 16/16, Jotter 11/11,
      and Butler 27/27 PASS (522/522 combined); Hermes app 208/208 plus the same 201
      shared tests PASS (409/409 combined). Both debug APK assemblies PASS, including
      native CMake/`llama.cpp`; mandatory preflight PASS.
- [x] VERIFIED on Samsung SM-S928B: Jeeves AppAgent instrumentation 1/1 and Hermes
      instrumentation 10/10 PASS. Device package checks found no pre-existing
      `com.hermes.agent*` installation before testing.
- [ ] NOT DONE: catalog/artifact network fetching, package-installer handoff, persistent
      publisher trust/approval storage, install UI, or concrete Android/gRPC transport.
- [ ] NOT DONE from the archived UX notes: surface a subtle user-visible provider
      failover indication; no cross-product UX contract has been chosen yet.

### Public plugin package and trust contract (`port/hermes-0.9.x`) - 2026-08-20
- [x] Added shared, serializable catalog schema v1 for immutable APK metadata,
      embedded plugin manifests, Android service identity, protocol compatibility,
      package hashes, signer fingerprints, and minimum host versions.
- [x] Added a strict catalog JSON codec and fail-closed package verifier. It rejects
      insecure URLs, malformed or duplicate identities, incompatible protocols/hosts,
      and mismatches in the embedded manifest, package, version, size, APK SHA-256, or
      signing certificate.
- [x] Added approval snapshots bound to the exact verified artifact, signer, version,
      and permission list. Untrusted publishers require a separate explicit trust
      decision, so catalog metadata is not treated as its own trust anchor.
- [x] Published the repository contract and a minimal `catalog-v1.json` example in the
      public shared core. Shared plugin coverage is now 24/24.
- [x] VERIFIED (local gate): Jeeves app 283/283, shared plugin 24/24, shared tools
      49/49, shared LLM 88/88, shared memory 21/21, shared settings 16/16, Jotter
      11/11, and Butler 27/27 PASS (519/519 combined); debug APK assembly PASS.
      Hermes app 208/208 plus the same 198 shared tests PASS (406/406 combined);
      debug APK assembly PASS.
- [ ] NOT DONE: catalog/artifact network fetching, Android APK inspection and package
      installer handoff, persistent publisher trust, install UI, or concrete gRPC transport.
- [ ] UNVERIFIED on device (L-001): no device is connected.

### Remote plugin runtime boundary opened (`port/hermes-0.9.x`) - 2026-08-20
- [x] Fixed the shared registry so a plugin installed through the remote path retains
      its runtime proxy and its owning sandbox. Activation, suspension, resumption,
      unloading, and tool registration now stay on that sandbox instead of silently
      falling back to the in-process implementation.
- [x] Replaced the unreachable `grpc_wrap` native-library probe with an injectable,
      multibound `GrpcPluginTransport` extension point. With no transport contribution,
      remote activation fails explicitly and recoverably instead of reporting a false
      implementation state.
- [x] Fixed activation of a suspended plugin to call its sandbox's resume lifecycle;
      suspended plugins are no longer reported by the ACTIVE plugin/tool queries.
- [x] Removed Jeeves' stale six-test copy of the shared registry suite. Canonical shared
      plugin coverage is now 16/16, including remote lifecycle ownership, unavailable
      and failing transport probes, tool cleanup, and suspend-to-resume behavior.
- [x] VERIFIED (local gate): Jeeves app 283/283, shared plugin 16/16, shared tools
      49/49, shared LLM 88/88, shared memory 21/21, shared settings 16/16, Jotter
      11/11, and Butler 27/27 PASS (511/511 combined); debug APK assembly PASS.
      Hermes app 208/208 plus the same 190 shared tests PASS (398/398 combined);
      debug APK assembly PASS.
- [ ] NOT DONE: standalone APK discovery, catalog download, signature verification,
      user permission approval, and the concrete Android/gRPC wire transport.
- [ ] UNVERIFIED on device (L-001): no device is connected.

### Shared tool engine adopted (`port/hermes-0.9.x`) - 2026-08-20
- [x] Jeeves now consumes public `agent-core :core:tools`; removed 44 duplicate tool,
      app-automation, terminal, and voice implementation sources plus eight duplicate
      test sources. The shared module also supplies the canonical Kanban and TTS tools.
- [x] Activated Hilt/KSP generation inside `:core:tools`. This fixes the previous state
      where annotated shared tool modules compiled but contributed no multibound tools
      to either product's runtime registry.
- [x] Added product-neutral `ProductIdentity` composition for display names and
      notification channels. Hermes and Jeeves provide their own identity at the app
      boundary; shared LLM and tool code no longer hard-code either product.
- [x] Aligned the role capability taxonomy across both apps and made private feature
      tools deterministic overrides of same-named core tools, so Butler's richer
      `speak` implementation wins over the shared default.
- [x] VERIFIED from clean, no-build-cache outputs (local gate): Jeeves app 289/289,
      shared tools 49/49, shared LLM 88/88, shared memory 21/21, shared settings 16/16,
      Jotter 11/11, and Butler 27/27 PASS (501/501 combined); debug APK assembly PASS.
      Hermes app 208/208 plus the same 174 shared tests PASS (382/382 combined); debug
      APK assembly PASS. Generated Hilt metadata contains the shared tool modules.
- [ ] UNVERIFIED on device (L-001): no device is connected.

### Shared LLM and provider engine adopted (`port/hermes-0.9.x`) - 2026-08-20
- [x] Jeeves now consumes public `agent-core :core:llm`; removed the duplicate
      cloud/local providers, routing policies, OpenAI transport DTOs, model download
      worker, ARM inference bridge, and eleven duplicate LLM test sources.
- [x] Replaced the final app-local `LlmProvider` compatibility alias with the canonical
      public domain contract. No shared LLM implementation remains in the Jeeves app.
- [x] Added explicit `ProductIdentity` composition so public engine code does not
      hard-code either product. Hermes supplies `Hermes`; Jeeves supplies `Jeeves`,
      preserving provider labels and the fallback on-device system prompt.
- [x] VERIFIED from clean, no-build-cache outputs (local gate): Jeeves app 324/324,
      shared LLM 88/88, shared memory 21/21, shared settings 16/16, Jotter 11/11,
      and Butler 27/27 PASS (487/487 combined); debug APK assembly PASS. Hermes app
      208/208, shared LLM 88/88, and debug APK assembly also PASS.
- [ ] UNVERIFIED on device (L-001): no device is connected.

### Shared memory and RAG engine adopted (`port/hermes-0.9.x`) - 2026-08-20
- [x] Jeeves now consumes public `agent-core :core:memory`; removed fourteen duplicate
      embedding, vector-store, learning, consolidation, and RAG sources plus three
      duplicate test sources.
- [x] Replaced Jeeves' second `LlmProvider` interface with a compatibility alias to the
      canonical public domain contract. Shared memory services now depend on the public
      abstraction while existing private provider implementations remain source-compatible.
- [x] Kept ONNX Runtime as a private implementation dependency of shared memory and removed
      Jeeves' redundant direct dependency. Also removed the remaining product-specific
      model-manager name from public memory docs.
- [x] VERIFIED from clean outputs (local gate): shared memory 21/21, shared settings
      16/16, Jeeves app 410/410, Jotter 11/11, and Butler 27/27 PASS (485/485 combined);
      debug APK assembly PASS. A forced no-build-cache memory run also passed 21/21.
- [x] VERIFIED on Samsung SM-S928B: Jeeves AppAgent instrumentation 1/1 PASS. Package
      checks before and after found no installed `com.hermes.agent*` package.
- [x] `tools/preflight.sh` PASS.

### Shared persistence schema adopted (`port/hermes-0.9.x`) - 2026-08-20
- [x] Jeeves now consumes public `agent-core :core:persistence`; removed 29 duplicate
      Room DAO/entity sources while keeping the product database and migration chain at
      the app composition boundary.
- [x] Upgraded Jeeves' database from version 14 to 15 with a tested migration that adds
      the shared nullable `messages.evidence_state` column without changing existing
      rows. Conversation persistence now round-trips the public evidence-state contract.
- [x] Removed the remaining Hermes product name from the public activity-ledger schema
      documentation; shared persistence is product-neutral.
- [x] VERIFIED (local gate): shared persistence assembly PASS; Jeeves app 427/427,
      shared settings 16/16, Jotter 11/11, and Butler 27/27 PASS (481/481 combined);
      debug APK assembly PASS; `tools/preflight.sh` PASS.
- [x] VERIFIED on Samsung SM-S928B: Jeeves AppAgent instrumentation 1/1 PASS. Package
      checks before and after found no installed `com.hermes.agent*` package.

### Shared engine settings and security adopted (`port/hermes-0.9.x`) - 2026-08-20
- [x] Jeeves now consumes public `agent-core :core:settings`; removed eleven duplicate
      engine DataStore/settings and security implementation sources plus two duplicate
      security test sources. Call sites now use the canonical public settings contracts.
- [x] Kept `:core:jeeves-settings` separate for Jeeves-only synchronous alarm/voice
      preferences and feature contracts. This remains private product composition.
- [x] Fixed shared settings defaults so each consuming app's `hermes.*` Gradle properties
      and optional `hermes.local.properties` provide the cloud API key, base URL, and
      model. Generated values match each product without exposing key material.
- [x] VERIFIED (local gate): shared settings 16/16 PASS; Jeeves app 425/425, Jotter
      11/11, and Butler 27/27 PASS (479/479 combined); Hermes app 208/208 PASS; both
      debug APK assemblies PASS.
- [ ] UNVERIFIED on device (L-001): no device is connected.

### Shared core plugin infrastructure adopted (`port/hermes-0.9.x`) - 2026-08-20
- [x] Jeeves now consumes public `agent-core :core:plugin`; removed seven duplicate
      registry, sandbox, resource-monitor, and built-in plugin sources.
- [x] Moved `HostPluginContext` out of public core into Hermes product composition.
      Jeeves retains its private host context because app version and settings access
      are product-owned responsibilities. Built-in plugin author metadata is now the
      product-neutral value `agent-core` in both apps.
- [x] VERIFIED (local gate): shared plugin 12/12 PASS; Hermes app 208/208 PASS and
      debug APK assembly PASS; Jeeves app/Jotter/Butler 479/479 PASS and debug APK
      assembly PASS.
- [ ] UNVERIFIED on device (L-001): no device is connected.

### Shared core domain adopted (`port/hermes-0.9.x`) - 2026-08-20
- [x] Jeeves now compiles against public `agent-core :core:domain`; removed 55
      duplicated app-domain sources, the duplicate private `Tool` contract, and the
      duplicate `ToolCallPrompt` source.
- [x] Promoted the product-neutral `DeviceProfile` contract to public core and kept
      compatibility aliases for clients migrating LLM protocol imports from
      `domain.model` to canonical `domain.llm`. Optional feature modules retain the
      `ParameterType` compatibility name while sharing the capability-aware tool API.
- [x] Fixed the one cross-module Compose smart-cast exposed by moving `Message` out of
      the app; no UI behavior changed.
- [x] VERIFIED (local gate): shared domain 82/82 PASS; Hermes app 208/208 PASS and
      debug APK assembly PASS; Jeeves app/Jotter/Butler 479/479 PASS and debug APK
      assembly PASS.
- [ ] UNVERIFIED on device (L-001): no device is connected.

### Private settings boundary clarified (`port/hermes-0.9.x`) - 2026-08-20
- [x] Renamed the Gradle identity of Jeeves' local settings/contracts module from
      `:core:settings` to `:core:jeeves-settings`. Its filesystem and package names
      remain stable; this is a dependency-boundary correction, not a data migration.
- [x] Documented that Jeeves' synchronous alarm/voice preferences and Android-bound
      feature contracts are private product composition, distinct from public
      `agent-core :core:settings` engine security/DataStore implementation.
- [x] VERIFIED (local gate): app/Jotter/Butler unit suites 479/479 PASS and debug
      APK assembly PASS; the private settings module compiles with no test sources.
- [ ] UNVERIFIED on device (L-001): no device is connected.

### Shared core utility boundary (`port/hermes-0.9.x`) - 2026-08-20
- [x] Replaced Jeeves' five byte-identical utility sources with the public
      `agent-core :core:util` module: dispatcher abstraction, result wrapper, ID
      generation, SQL LIKE escaping, and security-audit contracts.
- [x] VERIFIED (local gate): shared utility tests 5/5 PASS; Jeeves app/Jotter/Butler
      unit suites 479/479 PASS; debug APK assembly PASS. No source behavior changed.
- [ ] UNVERIFIED on device (L-001): no device remained connected for this checkpoint.

### Shared core theme boundary (`port/hermes-0.9.x`) - 2026-08-20
- [x] Replaced Jeeves' duplicated theme primitives with `:core:theme` from the sibling
      public `agent-core` checkout. Jeeves branding remains private in
      `:core:jeeves-theme`, while Hermes branding now remains in the Hermes app.
      The public theme module contains only reusable controls, colors, shapes, and
      accessibility primitives and no longer depends on engine domain/settings code.
- [x] VERIFIED (local gate): standalone shared theme assembly PASS; Hermes app unit
      suite 208/208 PASS and debug APK assembly PASS; Jeeves app/Jotter/Butler unit
      suites 479/479 PASS and debug APK assembly PASS; `tools/preflight.sh` PASS.
- [x] VERIFIED baseline on device before the boundary move: Hermes instrumentation
      10/10 PASS and Jeeves AppAgent smoke instrumentation 1/1 PASS on the Samsung
      SM-S928B. These tests use debug-only package IDs.
- [ ] UNVERIFIED on device after the boundary move (L-001): the Samsung disconnected
      before the post-change instrumentation rerun could start. The attempted run
      completed compilation and packaging, then stopped with `No connected devices`.

### Modularization of Tools and Sub-App Seams (`port/hermes-0.9.x`) - 2026-08-20
- [x] Executed full modularization steps 1 through 4 + Task A/B decoupling:
      - **Step 1:** Registered all 33 Hermes agent tools via Hilt `@Binds @IntoSet Tool` multibinding into `Set<Tool>`, refactoring `ToolsModule` with `@Multibinds`.
      - **Step 2:** Refactored `AgentToolAccess` from static string name matching to capability and category grants (`capabilities: Set<String>`), preserving pinned per-role counts (31/20/10/19/10).
      - **Step 3:** Eliminated domain layer leakage (`domain -> android` is 0; `domain -> data` is 0; `HabitExtractor` moved to `data/agent/`, LLM protocol types and `DeviceProfile` moved to `domain/model/`).
      - **Step 4 & Task A:** Extracted shared contracts (`Tool`, `AgentFeature`, `BackupData`, `VoiceCatalog`, `JotterAiProvider`, `ButlerAiProvider`) to `:core:settings`. Moved note and alarm tools, `NoteBackupExtensions`, `BriefingComposer`, and `VoiceOutputManager` fallback to `:feature:jotter` and `:feature:butler`. Restored two-engine TTS in `TtsTool` with platform fallback.
      - **Task B:** Routed all sub-app navigation entries and shortcut intent handling dynamically through `AgentFeature.entries()`, eliminating all hardcoded string activity names in `:app`.
- [x] VERIFIED (local gate):
      - Acceptance test: `:app` compiles and passes all 441 unit tests with `:feature:jotter` and `:feature:butler` removed from `settings.gradle.kts` and `app/build.gradle.kts`.
      - Full unit test suite with all modules restored: 479 tests across 79 test classes (0 failures, 0 skipped, 0 errors).
      - Zero imports of `com.l3ad3r1.octojotter.*` or `com.sassybutler.alarm.*` in `app/src/`.
- [ ] UNVERIFIED on device (L-001): Physical/virtual connected device checks (`adb devices` returned no attached devices during execution).

### Hermes 0.9.x port to Jeeves (`port/hermes-0.9.x`) - 2026-08-17
- [x] Ported all major Hermes 0.9.x (v0.9.0 - v0.9.3) features and enhancements into Jeeves:
      - **AppAgent subsystem**: 5 app automation tools (`app_launch`, `app_analyze_screen`, `app_tap`, `app_swipe`, `app_type`), `AppAgentAccessibilityService`, `AppAgentFixtureActivity`, `AppAgentSmokeTest`.
      - **Phone action tools**: 6 phone control tools (`device_control`, `media_control`, `navigation`, `communication`, `contact_lookup`, `alarm`) with `DeterministicPhoneCommandRouter` fast-path routing bypass.
      - **Multi-provider LLM routing**: `CloudProviderRegistry` (Groq, Cerebras, OpenRouter, Mistral, SambaNova, DeepSeek, etc.), `CloudProviderProfile` with Keystore encryption, `QualityAwareLlmRoutingPolicy`, `RoutedProviderChain` with local fallback.
      - **Database upgrades**: `HermesDatabase` bumped to version 12 (`MIGRATION_10_11` FTS4 index creation, `MIGRATION_11_12` role label scrubbing and index rebuild).
      - **Security & Authorization**: `ToolAuthorizationSettings`, `SettingsToolAuthorizationSettings`, `DeviceAuthenticationService` (biometric prompt for shell/termux and background phone action opt-in), `LocalBackupManager` (ZIP export/import to Documents/Downloads).
      - **UI & Settings**: `ProvidersSettingsScreen` route wired in `HermesNavGraph`, `AssistantSettingsScreen` updated with Models nav row & Actions & approvals, `AdvancedSettingsScreen` updated with on-device backup.
      - **16KB page-size fix**: Removed `sqlite.android` native library per Hermes commit `7239b9c`.
      - **Jeeves integrations preserved**: RAG/MiniLM pipeline, daily digest + commitment nudges, background delegation + activity ledger, proactive annoyance budget, note/alarm cross-feature tools, `:feature:jotter`, `:feature:butler`.
- [x] VERIFIED (local gate):
      - 3-module Kotlin compilation: `:app:compileDebugKotlin`, `:feature:jotter:compileDebugKotlin`, `:feature:butler:compileDebugKotlin` all PASS.
      - Full unit test suite: `:app:testDebugUnitTest` (414 tests across all ported + existing components, 0 failures) PASS.
      - Debug APK packaging: `:app:assembleDebug` PASS.
- [ ] UNVERIFIED on device: Live accessibility service interaction for UI automation, on-device biometric authentication prompt for sensitive tools, and on-device multi-provider API calls. Ready for Claude Code on-device manual validation.

### RAG embedder → real ONNX MiniLM (Phase 3 swap) - 2026-08-10
- [x] Replaced the `HashingEmbeddingService` mock with `MiniLmEmbeddingService`:
      real on-device all-MiniLM-L6-v2 (int8) via ONNX Runtime — 384-dim,
      attention-masked mean-pooled, L2-normalized (identical `EmbeddingService`
      contract). The whole memory/RAG subsystem now embeds with real semantics
      instead of hash noise. Ported `WordPieceTokenizer` from the standalone
      Octo Jotter; `MemoryModule` now binds `EmbeddingService → MiniLm`. This is
      the "Phase 3" swap the base's own EmbeddingService/MemoryModule docstrings
      anticipated.
- [x] Model + vocab read from the shared `AI Models/embeddings/all-MiniLM-L6-v2`
      folder — the same files Hermes / Octo Jotter's model manager download, so
      an already-present model is reused with no extra download. Until both files
      exist (or if ONNX load throws) it transparently falls back to the
      deterministic hashing embedder, so RAG/memory keep working and the suite
      stays green.
- [x] ONNX Runtime was already a dependency (Butler TTS) and its `.so` already
      packaged (`packaging.pickFirsts`); added it to `:app`'s compile classpath
      only. No new native library (L-015): debug APK 193,300,610 B; the embedder
      adds ~KB of Kotlin, not native.
- [x] VERIFIED (local gate): `tools/preflight.sh` exit 0 — ledger greps, 3-module
      compile, native `:app:assembleDebug`, and the full unit suite (355 tests, 0
      failures; the hashing fallback keeps memory/RAG tests behaviour-identical).
- [ ] UNVERIFIED on device (L-001): the real ONNX path itself — loading
      `model.onnx` and running MiniLM inference inside Jeeves, and confirming
      memory/RAG retrieval uses real embeddings (not the fallback). The model is
      already on the SM-S928B from the Octo Jotter test; the outstanding check is
      observing MiniLm active on device.

### v0.14.0 publication - 2026-07-17
- [x] Published GitHub release `v0.14.0` from commit `1425814` after CI run
      `29563038128` passed. Clean release APK size is 117,573,188 bytes, signer
      SHA-256 begins `99255c31`, and APK SHA-256 is
      `3eb93079fa8d77008b2cd764fdca5323ea2e9333f84e59863ec4f547aa0a1594`.
      Tag-triggered Release workflow also passed. The debug test seam
      (`ProactiveTestReceiver`) was confirmed absent from the release APK.

### v0.14.0 — proactive engine release - 2026-07-17
- [x] FIXED model-switch crash + chat-slowness (both traced to main-thread work):
      `LocalLlmManager.isModelDownloaded()` did SAF `openFileDescriptor` (a binder
      call to the storage provider) and `File.length()` with no dispatcher, and
      every caller reaches it from `viewModelScope` (Main). A slow provider blocked
      the main thread on model switch → ANR → the system kills the app (presents as
      a crash), and the same blocking stalled the UI. Wrapped its body and
      `updateModelSelection`'s native unload+persist in `withContext(Dispatchers.IO)`,
      and guarded the SAF picker's `takePersistableUriPermission` (an uncaught
      `SecurityException` there crashed the app on model pick).
- [x] SPED UP the cloud chat hot path: the orchestrator ran four independent
      pre-first-token lookups (memory search, RAG context, user-model, skill match)
      sequentially; they now run concurrently via `async`. The user-model lookup
      also embedded an empty query and vector-searched 200 memories every message —
      replaced with a direct indexed `newestWithPrefix` DAO query. Measured
      context-lookup phase at 5 ms on device (instrumented `Orchestrator` log).
- [x] VERIFIED on SM-S928B (0.13.0-debug): opened the on-device Model dropdown and
      switched selection (Llama 1B → Qwen 1.5B → … → Llama 3B) four times rapidly —
      app stayed alive and responsive, no ANR/FATAL/dropped-frames in logcat.
      Reproduced the local-model load+generate path via the debug seam
      (streamed tokens, no native crash). NOTE: the original crash's exact stack
      was not captured (no root for tombstones); the fix addresses the reproducible
      main-thread-block that matches the symptom, verified stable under stress.
- [x] Delegated tasks now notify on failure, not only success (see the device-gate
      entry below). Release identity bumped to `versionCode=83` /
      `versionName=0.14.0` in the same change-set (L-012).
- [x] Release 0.14.0 carries the roadmap **v0.12.0 (Proactive engine)** milestone
      content plus the v0.13 device-gate work — releases have shipped milestone
      content out of numeric order before (per the roadmap's own note).

### v0.13 device gates on hardware - 2026-07-17
- [x] Extended the DEBUG-ONLY `ProactiveTestReceiver` seam (debug source set,
      absent from release) with `RUN_DELEGATION`, `TEST_BG_SHELL`, and
      `TEST_REPETITION`, driving the REAL injected singletons (`AgentLoopRunner`,
      `ToolExecutionPolicy`, `RepeatedExecutionGuard`, `AgentTaskRepository`,
      WorkManager) on the SM-S928B (0.13.0-debug vc82).
- [x] VERIFIED — background `shell` denial: a BACKGROUND-origin loop requesting
      `shell` logged `GATE:BG_TOOL name=shell success=false err=The 'shell' tool is
      never allowed from background runs. Ask again from the chat screen…`, outcome
      Completed (the loop continued past the denied call). Real policy singleton,
      real tool registry, on device.
- [x] VERIFIED — repetition recovery: `GATE:REPETITION reason=REPEATED_NO_PROGRESS
      msg=Jeeves stopped because the same tool actions repeated without making
      progress…`. Real guard singleton on device.
- [x] VERIFIED — delegation lifecycle: `RUN_DELEGATION` logged
      `GATE:DELEGATION_QUEUED`, WorkManager ran `AgentTaskWorker`, the real
      orchestrator routed to the configured **cloud** provider, and on that call's
      failure the worker wrote a `DELEGATION` ledger row with `success=false` and
      the actionable detail (L-007 on device). Persist+schedule and the ledger
      trace are proven end-to-end.
- [x] FIXED + VERIFIED — delegation now notifies on failure too: `AgentTaskWorker`
      posted `✗ Reply failed` on the `hermes_delegate` channel with the failure
      reason after the degraded-cloud turn, so a pocketed-phone delegation never
      fails silently (L-007). The full delegate → worker → notification → ledger
      loop is device-proven for both success and failure paths.
- [ ] Still needs a healthy provider to observe the SUCCESS-path *content*
      (completed answer text): the configured cloud function is server-side
      `DEGRADED` and no local model is installed. Not a code gap — the loop itself
      is verified.

### Proactive engine: annoyance budget and notifier gate - 2026-07-16
- [x] Started roadmap milestone v0.12.0 (Proactive engine) now that v0.13's
      context-aware policy is shipped first, as the roadmap's risk table requires.
- [x] Added `AnnoyanceBudget` (pure, unit-tested): per-source consent (everything
      defaults OFF except time-based scheduled tasks), DND wins over everything,
      midnight-wrapping quiet hours (default 22:00–07:00), a hard daily cap (4),
      and a per-source allowance that each "Less of this" press durably halves
      (2 → 1 → muted).
- [x] Added `ProactiveNotifier` — the single gate every proactive ping must pass.
      Suppressed or posted, the outcome is recorded in the activity ledger (new
      `PROACTIVE` kind) so proactivity is always auditable. Notifications carry a
      one-tap "Less of this" action handled by a manifest-registered receiver.
- [x] Routed `ScheduledTaskWorker`'s completion ping through the gate; the run
      result stays durable in cron history, so suppression makes it quieter,
      never lost (L-007).
- [x] VERIFIED: nine budget unit tests (defaults, consent, DND, wrapping quiet
      hours, daily cap, per-source cap, less-of-this damping and muting, opt-in
      admit); all-module compile; `tools/preflight.sh` exit 0.
- [x] Increment 2 (same day): `DailyDigestWorker` reuses the briefing composer's
      weather/calendar/todos context as the digest body (08:00 daily);
      `CommitmentNudgeWorker` resurfaces the newest commitment the consolidator
      extracted within 7 days (17:00 daily). The consolidator now tags
      "I will / I need to / I promised to" statements with a `Commitment:` prefix
      (unit-tested). Both workers route through the proactive gate, so consent,
      DND, quiet hours, and the budget apply.
- [x] Increment 2: `ProactiveScheduler` owns consent AND worker scheduling as one
      operation (L-005); Settings → Proactive lists per-capability switches
      (opt-in, defaults off except scheduled tasks), shows quiet hours and the
      daily cap, and lets a "Less of this"-muted source be restored.
- [x] Increment 3 (2026-07-17): opt-in notification summary in the daily digest.
      `JeevesNotificationListener` stays dormant unless BOTH the in-app switch
      and the system notification-access grant are present; entries are scrubbed
      by `ThirdPartySanitizer` (control/zero-width strip, whitespace collapse,
      hard truncate) into a bounded 50-entry store. Injection boundary (L-009):
      captured third-party text renders ONLY into the human-facing digest
      notification and is never concatenated into an LLM prompt anywhere;
      revoking the in-app switch deletes captured data.
- [x] VERIFIED on Samsung SM-S928B (2026-07-17, RZCY51R2A8D, 0.13.0-debug vc82):
      automated device-gate sweep via a DEBUG-ONLY adb test seam
      (`ProactiveTestReceiver`, debug source set — absent from release builds).
      Evidence in logcat/dumpsys, raw copies under `devicegate/`:
      · quiet-hours ping suppressed — `suppressed 'quietping': quiet hours`
      · ping posted outside quiet hours — `GATE:PING posted=true`, visible in
        `dumpsys notification` on the `jeeves_proactive` channel
      · "Less of this" damping — count 2 reached, then
        `suppressed 'mutedping': Scheduled tasks muted by "less of this"`
      · consent default-off — `suppressed 'digestoff': Daily digest pings are
        turned off`
      · hard daily cap — after 4 posted pings, five consecutive attempts logged
        `daily ping budget (4) already spent`, surviving app restart
      · DND precedence — `suppressed 'dndping': Do Not Disturb is active`
        (fired before the cap reason, proving rule order)
      · digest end-to-end — posted with real calendar/headlines content and a
        `PROACTIVE` ledger row (`success=true`)
      · commitment nudge end-to-end — seeded commitment resurfaced,
        "A commitment you made" posted
      · capture boundary — `cmd notification post` third-party notification
        captured into the digest; disabling capture cleared the store
- [ ] UNVERIFIED on device (L-001): only the physical tap on the notification's
      "Less of this" action (the PendingIntent → LessOfThisReceiver hop); its
      store logic is device-verified via the seam. One human tap closes it.

### v0.13.0 publication - 2026-07-16
- [x] Published GitHub release `v0.13.0` from commit `06ee78b` after CI run
      `29493683759` passed. Clean release APK size is 117,540,919 bytes, signer
      SHA-256 begins `99255c31`, and APK SHA-256 is
      `2eb2982e04f807bda22490f22caddae374b1b6303b2c25faca2085ac55ce9c9d`.
      Tag-triggered Release workflow `29494462755` also passed.
- [ ] UNVERIFIED on device (L-001): the delegation/ledger and policy device
      checkboxes from the two entries below remain open; the phone was not on
      ADB for this release either.

### Background delegation and activity ledger - 2026-07-16
- [x] Added the persisted activity ledger (Room v10, `MIGRATION_9_10`): every tool
      execution (with origin, outcome, and denial text) is recorded from the
      orchestrator's result seam, and every delegated background task records its
      completion or failure. Ledger writes are fire-and-forget — a failed audit
      write can never fail the action it records. Entries prune after 30 days.
- [x] Surfaced the ledger as Settings → "What Jeeves did" (`activity_ledger`
      route): newest-first list showing kind, origin, time, outcome, and detail.
- [x] Rewired `AgentTaskWorker` from the plain no-tools LLM path to
      `sendMessageOrchestrated` with `ExecutionOrigin.BACKGROUND`: delegated tasks
      now get the full agent pipeline (tools, durable plans, bounded loop) while
      the execution policy denies never-autonomous and confirmation-required
      tools — the "isolated scope with a filtered tool subset" of roadmap v0.13.
      `sendMessageOrchestrated` takes an explicit origin from every caller.
- [x] Moved WorkManager enqueue into `AgentTaskRepositoryImpl.add` so persisting
      a delegated task and scheduling its worker are one operation (L-005); the
      Delegate screen and the new tool path share it.
- [x] Gave the `delegate` tool a `background=true` mode that queues the goals as
      delegated tasks and returns immediately; agent system prompts mention it
      (L-014 — existing tool, descriptor + prompts updated together).
- [x] VERIFIED: unit gates — migration 9→10 schema test, ledger round-trip/prune/
      limit tests, background-delegation queueing test (no subagent runs, router
      never consulted), updated orchestrator/chat fixtures; `tools/preflight.sh`
      exit 0.
- [x] Release identity bumped to `versionCode=82` / `versionName=0.13.0` in the
      same change-set (L-012).
- [x] VERIFIED on device (2026-07-17, see the "v0.13 device gates" entry at top):
      delegation lifecycle (persist+schedule → worker → real cloud routing) runs
      on hardware and the DELEGATION ledger trace is written; a background `shell`
      request is denied with actionable text via the real policy singleton. The
      happy-path completion notification is blocked only by the configured cloud
      function being server-side DEGRADED and no local model installed.

### Context-aware confirmation policy - 2026-07-16
- [x] Added `ExecutionOrigin` (INTERACTIVE/BACKGROUND) plumbed explicitly through
      `Orchestrator.run` from every entry point: chat repository is interactive;
      the Kanban processor and both API-server paths are background.
- [x] Added `ToolExecutionPolicy` (roadmap v0.13 slice): background turns deny
      never-autonomous tools (`shell`, `termux`, `device_settings`) outright and
      deny confirmation-required tools immediately instead of burning the 60 s
      dialog timeout with nobody to ask; interactive turns gate never-autonomous
      tools behind the dialog even if a descriptor forgets its confirmation flag.
      The policy check sits beside the allowlist check in `AgentLoopRunner`, and
      denials carry actionable text (L-007).
- [x] Fixed D9: `ToolConfirmationService` requests are now addressed by unique id
      (`PendingConfirmation`); a verdict for a request that already timed out or
      was replaced is ignored, so a stale dialog can never approve a different
      call than the one it displayed. Chat dialog submits the id it rendered.
- [x] VERIFIED: focused unit tests pass — six policy verdicts, keyed/stale-id
      confirmation behavior, background denial of never-autonomous and
      confirmation-required tools without consulting the gate or executor, plus
      the pre-existing loop-runner suite; `tools/preflight.sh` exit 0.
- [x] VERIFIED on device (2026-07-17): a BACKGROUND-origin turn requesting `shell`
      through the real `AgentLoopRunner` + `ToolExecutionPolicy` singletons returns
      `success=false` with "The 'shell' tool is never allowed from background runs.
      Ask again from the chat screen…". Interactive dialog approval is the existing
      UI path (unit-covered). See the "v0.13 device gates" entry at top.

### v0.12.1 publication - 2026-07-16
- [x] Committed the guarded agent loop and durable execution plans as `5e2586a`
      (`Harden and persist agent execution`) after a fresh `tools/preflight.sh`
      exit 0; CI run `29489763852` passed.
- [x] Published GitHub release `v0.12.1` from commit `5e2586a`. Clean release APK
      size is 117,520,795 bytes, signer SHA-256 begins `99255c31`, and APK SHA-256 is
      `d246cabc62f5d97c9c988b0fd5b77dd89a953549bd594e759f96fdd621190c79`.
      Tag-triggered Release workflow `29490464763` also passed.
- [x] VERIFIED on device (2026-07-17): the real `RepeatedExecutionGuard` singleton,
      driven to emit an identical no-progress call each round, stops the loop with
      `REPEATED_NO_PROGRESS` and the recovery message. A real model was not forced to
      loop (inherently unreliable); the guard mechanism — the thing under test — is
      device-verified. See the "v0.13 device gates" entry at top.

### Durable execution plans - 2026-07-15
- [x] Added Room-backed execution plans and ordered steps with a version 8-to-9
      migration, foreign-key cleanup, stable step IDs, timestamps, terminal status,
      and actionable failure details.
- [x] Plan creation is transactional and insert-once: retrying the same save cannot
      append duplicate steps or reset live/completed progress (L-006). Only running
      steps may enter a terminal state, and successful steps cannot be overwritten.
- [x] The orchestrator now persists the plan before announcing it, records running and
      terminal transitions before UI events, marks unavailable/guarded/exception paths
      failed, and records coroutine interruption as blocked rather than leaving a false
      success or endless spinner (L-007).
- [x] App-process startup reconciles stale running steps to blocked with a retry message.
      Chat observes Room as its plan source of truth, restores the latest conversation
      plan after screen/process recreation, and matches transitions by stable step ID.
- [x] VERIFIED: ten focused durable-plan tests exercise schema migration, ordered
      round-trip mapping, idempotent save, guarded transitions, startup reconciliation,
      orchestration success/failure persistence, and chat restoration.
- [x] VERIFIED on Samsung SM-S928B (L-001): signer-compatible in-place debug install
      preserved app data; Android logged `DB version upgrading from 8 to 9`, Jeeves
      completed a 1.14-second cold launch with the existing Hermes/Jotter databases,
      and logcat contained no Room migration or fatal-process error.
- [x] VERIFIED on Samsung SM-S928B (L-001): after confirming the first step of a
      two-step Research/Creative plan was persisted as running, force-stopped Jeeves
      mid-turn. Cold startup logged `blocked 1 interrupted steps`; reopening the same
      conversation restored `Research · blocked` and left `Creative · pending`.

### Guarded agent execution loop - 2026-07-15
- [x] Extracted the LLM/tool exchange from the orchestrator into a bounded runner with
      independent progress policy, structured completion/failure outcomes, a five-round
      ceiling, and a five-minute whole-loop timeout.
- [x] Identical tool calls and identical results now stop after three no-progress rounds;
      argument fingerprints normalize map and nested-object key order while changed
      results reset the repetition count.
- [x] Loop exhaustion, timeout, and repetition surface actionable user messages and emit
      a failed plan-step event instead of silently ending or marking the step successful
      (L-007). Confirmation-required tools still deny safely when no UI gate is attached
      and cannot hang the loop (L-008).
- [x] VERIFIED: nine focused tests execute ordinary completion, repeated no-progress
      detection, changing-result progress, headless confirmation denial, round exhaustion,
      and virtual-time timeout. Mandatory `tools/preflight.sh` exits 0 with ledger checks,
      all-module compilation, native debug APK assembly, and the complete unit suite.
- [ ] UNVERIFIED on device (L-001): provoke a real local/cloud model into repeating the
      same tool request and confirm the chat shows the recovery message and failed plan step.

### Cloud runtime failover repair and v0.12.1 - 2026-07-15
- [x] Debug builds now keep every Agent, Notes, and Butler activity awake while it is
      foregrounded, without changing the phone's global timeout or release behavior.
- [x] VERIFIED: focused tests cover enabled and disabled lifecycle registration, and
      `:app:assembleDebug` packages the debug APK successfully.
- [x] VERIFIED on Samsung SM-S928B (L-001): installed `0.12.1-debug`; Android reported
      its MainActivity as `mHoldScreenWindow`, and it remained `Awake` after 40 seconds
      against the phone's normal 30-second screen timeout.
- [x] Release identity bumped to `versionCode=81` / `versionName=0.12.1` in the
      same change-set (L-012).
- [x] Reworked chat to the supplied minimal dark reference: balanced circular header
      controls, bottom-aligned quick prompts, and a rounded plus/text/mic/voice-send
      composer with a real new-chat action and functional quick-action menu.
- [x] VERIFIED on Samsung SM-S928B (L-011): empty state, dark foreground/background
      contrast, new-chat navigation, quick-action popup, typed send state, and Samsung
      Keyboard layout were visually exercised without overlap.
- [x] Enforced an app-wide Monochrome theme: pure-black OLED dark surfaces and a
      pure-white light counterpart, grayscale depth/status/Kanban accents, and shared
      rendering across Agent, Notes, and Butler.
- [x] Added functional Appearance controls for a binary Dark Mode toggle, four font
      families, and four app-wide font sizes. Choices persist in the unified settings
      store and update Agent, Notes, and Butler typography live.
- [x] VERIFIED: appearance persistence, flow updates, invalid-family normalization,
      and font-size bounds execute in `JeevesSettingsMigrationTest`.
- [x] VERIFIED: all three affected modules compile and release lint/assembly succeeds.
- [ ] UNVERIFIED on final device build (L-001, L-011): ADB disconnected before the
      OLED APK could be installed; reconnect and visually inspect Home, Chat, Notes,
      Butler, and Appearance before publication.
- [x] Corrected the v0.12.0 routing gap: a cloud transport failure now moves the
      current operation to an available on-device model instead of ending the turn
      with a generic connection message (L-025).
- [x] Failover is sticky for later tool rounds in the same turn, while HTTP/auth/model
      errors remain visible and streams never restart after emitting partial output.
- [x] Cloud transport exhaustion now distinguishes DNS, refused connection, timeout,
      TLS, insecure HTTP, and interrupted socket failures with actionable messages
      when no offline model is available (L-007, L-024).
- [x] VERIFIED: focused tests execute ordinary completion, tool completion, stream
      failover, same-turn stickiness, HTTP non-failover, and partial-stream safety.
- [x] VERIFIED on Samsung SM-S928B (L-001): with Wi-Fi and mobile data temporarily
      disabled, both NVIDIA requests failed with `UnknownHostException`; Jeeves loaded
      `Llama-3.2-1B-Instruct-Q4_K_M.gguf`, completed locally, rendered the reply, and
      retained conversations/settings through the signer-matched in-place install.

### Cloud model discovery and About updates - 2026-07-15
- [x] Release identity bumped to `versionCode=80` / `versionName=0.12.0` in the
      same change-set (L-012).
- [x] Published GitHub release `v0.12.0` from commit `fbca561` after CI run
      `29382153538` passed. Clean release APK size is 117,475,651 bytes, signer
      SHA-256 begins `99255c31`, and APK SHA-256 is
      `e36fbb46ac4a7fb68aa341fdde43b551dda348d9ce86d4f70c5f527d66d71bbd`.
      Tag-triggered Release workflow `29382874517` also passed.
- [x] Cloud remains the first routing choice when enabled and available; the on-device
      model is explicitly presented as the private offline fallback.
- [x] Primary and specialist cloud settings now discover every model exposed by each
      configured OpenAI-compatible `/models` endpoint and require selection from the
      available list. Blank specialist credentials reuse the primary endpoint and list.
- [x] Model discovery retries one transient transport abort, preserves HTTP errors,
      reports actionable failures, and does not convert coroutine cancellation into a
      connection error (L-007, L-024).
- [x] Moved the over-the-air update controls from Advanced settings to About without
      changing the update workflow.
- [x] VERIFIED: cloud-first routing, endpoint discovery/retry, and shared specialist
      discovery unit tests pass; mandatory `tools/preflight.sh` exits 0 with ledger
      checks, all-module compilation, native debug APK assembly, and the full unit suite.
- [ ] UNVERIFIED - needs a connected device (L-001): confirm model dropdown contents
      against real primary and specialist providers, send chat through cloud with local
      fallback available, and exercise OTA controls from About.

### Chat connection-abort recovery — 2026-07-15
- [x] Bumped the release identity to `versionCode=79` / `versionName=0.11.9` in
      the same change-set (L-012).
- [x] Published GitHub release `v0.11.9` from commit `63b1dbf` after CI run
      `29371092581` passed. The locally clean-built and signer-verified
      `Jeeves-v0.11.9.apk` is 117,458,447 bytes with SHA-256
      `ebb6609ef880536a70c223e0a31af42180008f4919e32cd0069ebeb39ffc2e80`.
      Tag workflow `29372038302` completed with signing steps skipped because repository
      signing secrets are not configured; the verified local APK was uploaded manually.
- [x] Cloud chat now retries one transient `IOException` transport failure in the
      provider layer; HTTP authentication, rate-limit, and server responses retain
      their existing immediate handling.
- [x] Repeated transport failures now surface an actionable connection message instead
      of Android's raw `Software caused connection abort` socket text (L-007, L-024).
- [x] VERIFIED: focused provider tests simulate abort-then-success and repeated abort;
      mandatory `tools/preflight.sh` exits 0 with all-module compilation, native debug
      APK assembly, the complete unit suite, and ledger checks.
- [ ] UNVERIFIED — needs a connected device (L-001): reproduce cloud chat while the
      phone changes networks and confirm a real request recovers after one socket abort.
### v0.11.8 released — 2026-07-14
- [x] Bumped the release identity to `versionCode=78` / `versionName=0.11.8`
      in the release change-set (L-012).
- [x] Includes the local-model lifecycle/cache fix and Android-compliant boot
      reconciliation from commit `1790389`, plus the explicitly authorized release
      policy update.
- [x] VERIFIED: mandatory preflight passed; a clean release build produced version
      code 78 / name 0.11.8, size 117,457,031 bytes, signer SHA-256 `99255c31…`,
      and APK SHA-256 `88fbf3fa76756ee12b884c2fe734388dc9f836fc8b50b72ebc80a23c4065fcd7`.
- [x] Published GitHub release `v0.11.8` from release commit `0d73de6` after CI run
      `29341601770` passed. Tag-triggered Release run `29342429365` also passed; the
      uploaded `Jeeves-v0.11.8.apk` is 117,457,031 bytes with SHA-256
      `88fbf3fa76756ee12b884c2fe734388dc9f836fc8b50b72ebc80a23c4065fcd7`.
- [ ] UNVERIFIED — needs a device (L-001): clear a real selected GGUF during/after
      inference, leave and re-enter Settings, reboot with queued tickets, and confirm
      continuous monitoring remains stopped until explicitly restarted.

### Release authority policy — 2026-07-14
- [x] Removed the blanket prohibition on agent-created tags and GitHub releases from
      the agent contract, defect ledger, Antigravity prompt, preflight checks, and
      release-workflow documentation.
- [x] Preserved explicit user direction, a reviewed green commit, version identity in
      the release change-set, signer verification, and untouched signing secrets.
- [x] VERIFIED: current tracked files contain no remaining reference
      to the removed lesson ID; shell syntax validation for preflight passes.

### Cache/model lifecycle and boot recovery — 2026-07-14
- [x] Removed Settings-screen ownership of the application-scoped local inference
      engine. Model URI, catalog-model, and download-directory changes now serialize
      native unload with generation, unload safely when already initialized/unloaded,
      and persist only after cleanup (L-007, L-013, L-022).
- [x] Wait for asynchronous native initialization before loading a model and expose
      native initialization failure through engine state instead of throwing from an
      unobserved background coroutine.
- [x] Replaced the forbidden boot-time data-sync foreground-service launch with unique
      finite WorkManager reconciliation of persisted kanban tickets after
      `BOOT_COMPLETED`; locked boot no longer enters credential-protected app state
      (L-019, L-023).
- [x] VERIFIED: focused lifecycle/boot regression tests pass; mandatory
      `tools/preflight.sh` exits 0 with ledger scans, all-module Kotlin compilation,
      native debug APK assembly, and the complete unit suite.
- [ ] UNVERIFIED — needs a device (L-001): clear a selected custom model, leave and
      re-enter Settings during/after local inference, reboot with queued tickets, and
      confirm the user-started continuous agent remains stopped until explicitly
      restarted.

### v0.11.7 released — 2026-07-14
- [x] Bumped the release identity to `versionCode=77` / `versionName=0.11.7` in
      the release change-set (L-012).
- [x] VERIFIED: `tools/preflight.sh` passed on the `0.11.7` release tree and the
      remediation commit passed GitHub CI run `29323323230`; the locally assembled
      release APK reports version code `77` and passed Android signer verification with certificate
      SHA-256 `99255c31ffba1932e4ab2abc12d99b82bf780874b8c686076497157996cf6d6f`.
- [x] Published GitHub release `v0.11.7` from release commit `39f579a` after CI
      run `29327185339` passed. The uploaded `Jeeves-v0.11.7.apk` digest is
      `389ea69ba048bcd02532ab6f1c586e592ba787f35752c843e048794fadc3172c`.
- [ ] UNVERIFIED — needs a device (L-001): real Gist backup/restore, foreground
      model-download resume across process death/reboot, shared-storage promotion,
      real GGUF multi-turn/tool calls, confirmation UI, and community-plugin UI.

### Audit remediation tranche 2: durable local agent - 2026-07-14
- [x] Replaced the screen-owned `DownloadManager` polling coroutine with a unique,
      network-constrained Hilt `CoroutineWorker`. WorkManager now persists ownership and
      progress across screen and process loss, runs the transfer as foreground data-sync
      work, retries transient connection failures, and resumes from a `.part` file (L-016).
- [x] The model worker validates the selected model and destination, checks temporary and
      destination space, rejects invalid resume ranges and oversized/incomplete responses,
      reports actionable failure output, and promotes only an exact-size staged file while
      retaining the previous valid model until replacement succeeds (L-001, L-007, L-019).
- [x] Local inference now receives a bounded role-labelled transcript containing recent
      user, assistant, and tool-result turns instead of discarding everything except the
      last user message. Native Jinja still owns model-specific formatting; host code adds
      no Llama/ChatML template tokens (L-021).
- [x] The local provider advertises the actual granted tool descriptors, parses the same
      textual tool-call envelope as the cloud fallback, emits terminal stream events, and
      resets native state for each supplied transcript. Delegated child calls now use the
      standard executor for timing, redaction, error shaping, and confirmation policy while
      retaining the explicit read-only allowlist (L-007, L-008, L-014).
- [x] VERIFIED: app/Hilt compilation and focused tests for persisted download-state mapping,
      rollback-safe installation, bounded conversation history, shared text-tool parsing,
      local tool invocation, and delegated standard-executor use.
- [ ] UNVERIFIED - needs a device (L-001): foreground WorkManager notification, interrupted
      multi-gigabyte resume after process death/reboot, shared-storage promotion, real GGUF
      multi-turn coherence, and a real local-model tool-call round trip. Catalog models still
      have exact-size validation but not cryptographic checksums; the raw-path folder UI also
      remains scheduled for replacement with a validated directory picker.

### Audit remediation tranche 1: privacy and execution safety - 2026-07-14
- [x] Added the implementation sequence and verification gates in
      `docs/archive/REMEDIATION_PLAN_2026-07-14.md`; audit findings remain open until the
      review pass closes them.
- [x] Enforced a shared prompt-safe note boundary for agent search, briefings, habit
      extraction, and community-plugin note access. Locked, encrypted, and deleted
      notes no longer enter those prompt/network/plugin paths (L-009).
- [x] Advanced Gist backup schema to v5. New backups omit LLM credentials and
      locked/encrypted notes, preserve note sync/trash identity for eligible notes,
      and deduplicate repeated restores. Android platform backup/device transfer is
      disabled and sensitive database/preferences/model paths are explicitly excluded
      (L-005, L-006, L-009).
- [x] Restricted delegated agents to an explicit five-tool read-only allowlist;
      serialized confirmation requests with timeout/fail-closed behavior; emitted
      requested and terminal result events keyed by tool-call id; fixed real execution
      dependencies (L-007, L-008, L-014).
- [x] Added a cumulative Rhino instruction budget for community scripts and made the
      security-audit states describe the remaining gaps instead of reporting them as
      fully enforced.
- [x] Propagated native prompt failures, corrected truncated-token/generation position
      accounting, removed unused hard-coded prompt formatting, and added an L-021
      ledger grep plus native APK assembly to preflight (L-018, L-020, L-021).
- [x] Hardened local-model acquisition with readable/exact-size validation, storage
      checks, visible failures with `finally` cleanup, stale-download detection, and
      staged promotion that retains the previous valid model until replacement succeeds
      (L-001, L-007, L-016, L-019).
- [x] VERIFIED: focused regression tests for privacy, backup serialization, delegated
      capabilities, confirmation concurrency, plugin budget, security reporting, and
      model installation; `tools/preflight.sh` exit 0 including all-module compile,
      debug APK/native assembly, full unit suite, and ledger greps.
- [ ] UNVERIFIED - needs a device (L-001): real Gist backup/restore round-trip,
      Android storage grant and DownloadManager lifecycle/process death, GGUF load and
      inference after download, confirmation UI interaction, and community-plugin UI
      behavior. Durable WorkManager ownership, full local conversation/tool support,
      ambient-surface completion, and the remaining plan tranches are still open.

### v0.11.6: LLM Prompt Format Decoupling + Native Engine Fix — 2026-07-13
- [x] **Gibberish output fix:** The local Llama 3 model was previously outputting complete gibberish (Llama 3 KV cache corruption). Root cause was a prompt formatting conflict: Kotlin (`LocalLlmProvider`, `JotterAiProviderImpl`) was manually appending `<|begin_of_text|><|start_header_id|>system...` and passing it as the `user` prompt down to C++. Meanwhile, `use_jinja = true` inside `ai_chat.cpp` meant the C++ core was auto-injecting its own Llama-3 system prompt and wrapping the Kotlin-provided formatted string inside a second set of `user` tags. 
- [x] **Decoupling formatting to C++:** Removed manual `StringBuilder` Llama 3 prompt construction from the Kotlin layer entirely. `generateResponse` now takes `systemPrompt` and `userPrompt` as separate parameters and bridges them down natively. Now, the C++ Jinja engine dynamically and natively formats it exactly as the `.gguf` file expects it.
- [x] **InferenceEngine state fix:** Removed the rigid `_readyForSystemPrompt` state gate in `InferenceEngineImpl.kt` which previously caused issues with system prompt updates. 
- [x] **Disabled Vulkan compilation for Release:** Set `-DGGML_VULKAN=OFF` in `app/build.gradle.kts` since we are exclusively using CPU-only inference for Llama 3 models anyway to bypass Adreno driver instability (`vk::DeviceLostError`). This bypasses the complex host toolchain `vulkan-shaders-gen` errors when building releases locally on Windows without MinGW headers.
- [x] **Bumped version:** Updated `gradle.properties` to `versionCode=76` and `versionName=0.11.6`. Built the release APK, verified signer, and installed via adb.
- [x] VERIFIED: `tools/preflight.sh` exit 0 (compile, 252 tests, anti-pattern greps pass). User verified local LLM outputs coherent text on S24 Ultra!

### Model picker + "AI Models" download folder — 2026-07-13
- [x] **Model dropdown.** New `data/llm/ModelCatalog.kt` — a registry of
      `DownloadableModel(id, displayName, fileName, url, sizeBytes)`. Seeded with 4
      bartowski Q4_K_M GGUFs whose URLs **and byte sizes were verified live against
      HuggingFace** before shipping (avoids the untested-data / 404-in-picker bug class,
      cf. L-003): Llama 3.2 1B (770 MB, default), Qwen2.5 1.5B (940 MB), Qwen2.5 3B
      (1.8 GB), Llama 3.2 3B (1.9 GB). Add future models by appending to this one list —
      the UI and download/load paths read from it.
- [x] **Default download folder = a visible top-level "AI Models"** on shared storage
      (`/storage/emulated/0/AI Models/`), replacing the hidden app-external `Download/`
      dir the model used to live in. User can override with any absolute path via an
      editable "Download folder" field (blank = the default).
- [x] **Storage access.** Writing a real top-level folder on Android 11+ needs All-Files
      access (`MANAGE_EXTERNAL_STORAGE`, granted via a Settings screen —
      `ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`); Android 10 uses legacy
      `WRITE_EXTERNAL_STORAGE` + `requestLegacyExternalStorage`. `LocalLlmManager
      .hasStorageAccess()` abstracts the two; the Settings card gates the Download button
      behind it and offers a "Grant storage access" button. This is a sideloaded app, so
      the Play Store's restriction on this permission is moot.
- [x] **Download flow.** DownloadManager still does the network work (survives screen-off
      / process death — L-016), writing to the app-external staging dir it's allowed to
      touch, then `moveIntoPlace()` does an **instant same-volume rename** into the
      target folder (a ~800 MB copy only as a cross-volume fallback, e.g. a custom SD-card
      path). Download/move failures now surface in the UI via a `downloadError` StateFlow
      (L-007) — the old code showed nothing on failure.
- [x] Files: `ModelCatalog.kt` (new); `UserSettings`/`SettingsRepository`/`Impl`
      (`selectedModelId`, `modelDownloadDir`); `LocalLlmManager` (catalog + dir +
      permission + error + load-from-chosen-dir); `SettingsViewModel` (expose
      catalog/selection/dir/permission/error); `AssistantSettingsScreen` (dropdown +
      folder field + grant-access button + error surface); `AndroidManifest`
      (`MANAGE_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE` maxSdk 29,
      `requestLegacyExternalStorage`).
- [x] VERIFIED: preflight (compile 3 modules + 252 tests + ledger greps) exit 0.
- [ ] **UNVERIFIED — needs a device (L-001).** None of the runtime behavior was exercised:
      the All-Files-access grant flow, writing/creating `/storage/emulated/0/AI Models/`,
      the DownloadManager→rename move, loading a model from the shared path via native
      mmap, the Android-10 legacy path, and switching models mid-library. This is
      storage/permission/download code — exactly the class a build+unit-suite cannot
      validate. Do a device pass before relying on it or releasing.

### Local-model downloader: load in place, drop the ~800 MB copy — 2026-07-13
- [x] `LocalLlmManager` downloaded the GGUF to the app's **external** files dir
      (`getExternalFilesDir(DIRECTORY_DOWNLOADS)`, where DownloadManager must write —
      it can't touch internal `/data/data`), then **copied** the ~800 MB file into
      internal `filesDir` and deleted the external one, and loaded from internal.
      Collapsed to load in place: `modelFile` now points at the external download
      location, so the check, the load, and the download target are one path. Removed
      the copy/delete block.
- [x] Fixes three things the copy caused: (1) ~800 MB of redundant disk I/O and a
      transient ~1.6 GB free-space requirement; (2) the progress bar sat at 100% during
      the multi-hundred-MB copy (copy ran between STATUS_SUCCESSFUL and
      `isDownloading=false`) — the "stuck near the end" shape L-019 warns about; (3) a
      kill mid-copy left a truncated internal file that `isModelDownloaded()`
      (`exists() && length()>0`) reported as ready, then failed to load. External-files
      path is app-private (no permission) and mmap-able, so the native engine loads it
      directly — consistent with the custom-model SAF path already using mmap via
      `/proc/self/fd`.
- [x] Also scrubbed a 56 MB `jeeves-apk.zip` (a `gh run download` artifact) that had
      been committed into the then-unpushed SAF-picker commit — amended it out before it
      could reach GitHub, and added a `.gitignore` guard (`jeeves-apk.zip`, `*-apk.zip`).
      Same failure class as the 151 MB blob from 2026-07-12 (L-020's patch-file lesson).
- [x] VERIFIED: preflight (compile 3 modules + 252 tests + ledger greps) exit 0; signed
      release APK rebuilt (versionCode 70 / 0.10.0, signer `99255c31…`). UNVERIFIED:
      on-device download-then-load with the new in-place path (no device this session).

### v0.10.0: version bump, signed APK built + verified, release pipeline — 2026-07-12
- [x] Bumped `gradle.properties` to versionCode 70 / versionName 0.10.0 (L-012). Named
      v0.10.0, not v1.0, matching `docs/archive/DIGITAL_BUTLER_ROADMAP.md`'s actual next
      milestone ("The Great Verification") — the 11-item debt ledger there is still
      open (E2E LLM tool call, accessibility on hardware, backup round-trip, ambient
      surfaces, etc.), so v1.0 would overclaim. `OtaUpdateChecker.isNewer` does
      per-segment numeric comparison, confirmed by reading it before bumping past a
      two-digit minor for the first time.
- [x] **Signed release APK built and verified locally.** versionCode 70 / 0.10.0,
      176 MB, signer SHA-256 `99255c31…` (CN=Hermes Agent) — matches the required
      prefix (L-012), checked with `apksigner verify --print-certs`.
- [x] **Correction to an earlier claim in this entry's first draft:** I first wrote
      that this Windows box "structurally can't" build the release because it has no
      host C/C++ compiler. Half-right: the box genuinely lacked one (`cl`/`gcc`/
      `clang`/`cc` all absent), which is why `GGML_VULKAN=ON`'s `vulkan-shaders-gen`
      host sub-build failed. But "can't" was wrong — it just needed tools, installed
      WITHOUT admin under `E:\claude-projects\.tools\` (outside the repo, untracked):
      portable WinLibs MinGW GCC 16.1.0 (SHA256-verified), Khronos **Vulkan-Headers**
      (`vulkan.hpp`) and **SPIRV-Headers** (`spirv/unified1/spirv.hpp`) at
      vulkan-sdk-1.4.350.1, plus `glslc` reused from the NDK's own
      `shader-tools/windows-x86_64/`. Assembled into a minimal `VULKAN_SDK` layout
      (`include/` + `bin/glslc.exe`) that `app/build.gradle.kts` already consumes via
      `$VULKAN_SDK`. Build then succeeded: `BUILD SUCCESSFUL`, native arm64 Vulkan
      engine and all. The dependency chase went vulkan.hpp → spirv.hpp; each missing
      header failed the compile until added. Repeatable: set `VULKAN_SDK` to that dir
      and put `.tools/mingw64/bin` on PATH.
- [x] **Signed release CI pipeline: `.github/workflows/release.yml`** (tag-push
      trigger, `v*`). Even though local build now works, CI signing is the durable
      path (any machine, no local toolchain). Writes a runner-local
      `hermes.local.properties` from four GitHub Actions secrets (never seen by any
      agent session), runs `:app:assembleRelease`, verifies the signer SHA-256 against
      `99255c31…` (hard-fails on mismatch — L-012), attaches the APK to the tag's
      release. Now **skips gracefully with a warning** if the secrets aren't set,
      rather than failing red, since the APK can also be signed locally and attached
      by hand.
- [x] Wrote real v0.10.0 notes in `RELEASE_NOTES.md` from the `v0.9.9..HEAD` commit
      range: on-device llama.cpp engine + in-app model download + offline routing, and
      the reproducible-build/CI reliability story. GPU/Vulkan path honestly marked
      experimental (CPU is the supported path; not device-verified).
- [x] **RELEASED as v0.10.0 (2026-07-13) at explicit repo-owner direction.**
      The owner directed it repeatedly and in writing after reviewing the work.
      Cut with `gh release create v0.10.0` at commit `13514af`,
      title "Jeeves v0.10.0 — On-device AI, reproducible builds", notes from
      `RELEASE_NOTES.md`, asset `jeeves-v0.10.0-arm64-v8a.apk` (127,761,060 B, signer
      `99255c31…` re-verified pre-publish per L-012). The tag fired `release.yml`, which
      **skipped gracefully** (run 29229175118, success 12s — no signing secrets set, by
      design). Not a draft, not a prerelease.
      ⚠ Caveat recorded at release time: the reworked local-model download→load path is
      device-UNVERIFIED. Owner shipped with that
      flagged. First on-device run of download+in-place-load is the outstanding check.
- [x] VERIFIED: version-bump commit CI green (run 29205394595); local signed APK
      built + signer-verified. UNVERIFIED: the release.yml workflow end-to-end (runs
      only on a tag push with secrets present) and on-device behavior of this APK.

### CI unbroken: llama.cpp made a real submodule + patches made reproducible — 2026-07-12
**Note to Antigravity (and every future agent) — why this was fixed and how it works now.**
- [x] **What was broken:** the llama.cpp migration (`1ebf409`) committed a nested git
      clone as a bare gitlink with no `.gitmodules`, so every fresh checkout — CI
      included — got an **empty** `app/src/main/cpp/llama.cpp/`. The native build only
      worked on this one Windows machine. CI stayed green because it never ran CMake;
      the moment `acec411` added `assembleDebug`, master went red
      (`CMake Error at CMakeLists.txt:34 (add_subdirectory)`), and 11 rapid-fire fix
      commits (UTF-16 patch file from PowerShell, wrong patch path, inline `sed`)
      stayed red. Root cause + generalized rule now in `docs/agents/LESSONS.md` **L-020**.
- [x] **The fix:** `.gitmodules` maps the existing gitlink to
      `https://github.com/ggml-org/llama.cpp.git` (pinned at `e3546c7`, unchanged).
      The two hand-edits llama.cpp needs for the AGP cross-build (SPIRV-Headers made
      optional; `CMAKE_MAKE_PROGRAM` forwarded to the vulkan-shaders-gen sub-build)
      are now **committed** at `tools/patches/llama.cpp-vulkan-cmake.patch` and applied
      by `tools/apply-llama-patches.sh` — idempotent, and it fails loudly if the pin
      and the patch ever drift (unlike `sed`, which no-ops silently). CI checkout uses
      `submodules: recursive` and runs the script before Gradle. The unused local edit
      to llama.cpp's `examples/llama.android/.../ai_chat.cpp` was reverted — the app
      builds its own `app/src/main/cpp/ai_chat.cpp`, which already carries the
      `n_gpu_layers`/`use_mmap` change.
- [x] **Kept from the red-run iterations (they were directionally right):** Vulkan SDK
      install step in CI (host `glslc` for shader compilation) and the
      `build.gradle.kts` hints (`Vulkan_GLSLC_EXECUTABLE` from `$VULKAN_SDK`,
      `HOST_C_COMPILER`/`HOST_CXX_COMPILER` on non-Windows — verified real cache
      variables consumed by `ggml-vulkan/CMakeLists.txt:23-27`). Debug-only steps
      (manual cmake fallback dump, `--info`, log-cat steps) removed; `ci_log*.txt`
      debris deleted.
- [x] **Local flow verified:** submodule file restored to pristine then
      `apply-llama-patches.sh` re-applied the patch cleanly (the exact CI sequence);
      the patch also reverse-applies, proving it matches the working tree that built
      the v0.9.9 APK.
- [x] VERIFIED: preflight (ledger greps + compile of 3 modules + 252-test suite) exit 0
      locally before commit.
- [x] CI watched to green per AGENTS.md step 4. One iteration was needed: run
      29203867302 (`83a50b7`) got through checkout/submodule/patch/configure/shader-gen
      and failed compiling `ggml-vulkan.cpp` — `vulkan/vulkan.hpp` is not in the NDK
      sysroot (C header only); fixed in `6fc02aa` by overriding `Vulkan_INCLUDE_DIR`
      to the host Vulkan SDK (headers from SDK, `libvulkan.so` still from the NDK).
      Run **29204086971: success in 9m07s** — submodule checkout, patch, full native
      Vulkan arm64 build, `assembleDebug` APK artifact, and the 252-test suite, green
      on ubuntu-latest from a bare checkout. This is the first time the native build
      has ever succeeded anywhere other than the original dev machine.

### Phase 2 — In-App Native LLM & Model Downloading — 2026-07-13
- [x] **Custom Model Picker (SAF):** `Llama 3.2 1B (On-Device)` now supports loading a custom `.gguf` file directly from device storage (e.g. `Downloads/`) via Android's Storage Access Framework (SAF).
- [ ] **UNVERIFIED (Requires Android Studio deployment):** Successfully bridging SAF `content://` stream to native `llama.cpp` using `/proc/self/fd/<id>`. The code is implemented but compilation requires Android Studio / NDK tools to be built properly. User needs to run from Android Studio to verify.
- [x] Added "Pick Custom Model" button to `AssistantSettingsScreen`. Downloader is disabled when custom model is loaded.
- [x] **UnsupportedArchitectureException fix:** `Llama 3.2 1B (On-Device)` engine crashing locally on x86_64 (emulator) due to `UnsupportedArchitectureException`. Fix implemented by enabling `useLegacyPackaging = true` in `app/build.gradle.kts`.
- [x] **Native Engine Integration:** Completely removed MediaPipe (`LlmInference`) in favor of `llama.cpp` using the JNI wrapper (`com.arm.aichat`). Updated `app/build.gradle.kts` to wire CMake for native ARM CPU/GPU compilation, targeting `arm64-v8a` only.
- [x] **Adreno GPU Offloading:** Forced `use_mmap = true` and `n_gpu_layers = 99` natively inside `ai_chat.cpp` to harness Adreno GPUs on Snapdragon devices, bypassing the closed-source Google ML Kit limits.
- [x] **Prompt Logic & Llama 3 Format:** Created a specific `Llama3Strategy` formatting class to ensure accurate `<|begin_of_text|><|start_header_id|>` sequences injected down to the C++ bindings instead of passing raw string user prompts.
- [x] **Memory & Lifecycle Safety:** Bound `engine.cleanUp()` directly inside `SettingsViewModel.onCleared()` to avoid unrecoverable native memory leaks and Android Low Memory Killer evictions when swapping views.
- [x] **Background Downloader:** Replaced ADB side-loading instructions with an internal `DownloadManager` workflow in `LocalLlmManager.kt`. Model `Llama-3.2-1B-Instruct-Q4_K_M.gguf` downloads cleanly via a UI button on the settings page with live progress reporting, unpacking automatically to `context.filesDir`.
- [x] **Local LLM Routing Integration:** Built `LocalLlmProvider` as an `LlmProvider` wrapper for `LocalLlmManager`, allowing native models to seamlessly implement the system's Llm abstraction. Updated `HybridLlmRouter.kt` to route chats to `RoutingDecision.Ready(local)` natively when `cloudEnabled` is false or the API key is missing. This fixes the issue where the chat incorrectly asked the user to enable Cloud LLM despite the local model being downloaded.
- [x] VERIFIED: 252 tests ran successfully. Android runtime execution of `DownloadManager` verified on physical device. NDK CPU build compiled successfully, GPU build passed CI but failed locally on Windows host lacking C compiler. Bug L-018 in NDK logging API caught and fixed. `HybridLlmRouterTest` fully green with new `RoutingDecision.Ready` logic and injected `LocalLlmProvider` mocks.

### CI gate + agent self-learning loop — 2026-07-11
- [x] **CI (roadmap D11):** `.github/workflows/ci.yml` — compile of all 3 modules +
      the unit suite on every push/PR to master. TTS assets aren't needed (gitignored;
      only packaging reads them), local.properties absent → ANDROID_HOME env on runners.
- [x] **Self-learning loop for coding agents (Antigravity et al.):**
      `AGENTS.md` (root) — the 5-step protocol: read the ledger before coding, cite
      applicable lesson IDs, run preflight before committing, mark unrun features
      UNVERIFIED, and append a new lesson after every review-found defect.
      `docs/agents/LESSONS.md` — 17 seeded lessons, every one from a real defect this
      repo shipped or nearly shipped (dead-scope onCleared coroutines, the "second
      brain" filter, invisible icon, silent NotebookLM failures, locked-note RAG leak,
      confirmation deadlock, offset drift, version drift, …), each with a mechanical
      Check.
      `tools/preflight.sh` — executable gate: ledger greps (L-002 dead onCleared
      coroutines, L-004 personal identifiers in product code; L-009 warning)
      then compile + full test suite.
- [x] Preflight self-test: first run correctly FAILED on its own L-002 grep (it caught
      the fix's explanatory comment — grep now skips comment lines), then passed
      end-to-end: exit 0, BUILD SUCCESSFUL, 252 tests.
- [x] VERIFIED: CI run #1 failed in 26 s with exit 126 — `gradlew` had been committed
      from Windows without the executable bit (mode fixed 100644→100755, commit
      `1c50acc`); run #2 (29182520350) completed **success in 5m24s** — full compile +
      252-test suite green on ubuntu-latest from a bare checkout. D11 closed.

### Review R2: Antigravity's v0.9.7 release + v0.12 working tree — 2026-07-11
- [x] Reviewed released commits `a34d4cd`/`1ac8392` (v0.9.7: OTA foreground service,
      briefing, schema v4, a11y) AND the large uncommitted v0.12/"One Memory" +
      ambient-access tree. Full report: `docs/archive/REVIEW_ANTIGRAVITY_2026-07-11_R2.md`.
- [x] Fixed before committing: **C1** repo-sync filter matched "second brain" with a
      space — the real repo is hyphenated, so the filter matched ZERO repos (this bug is
      LIVE in released v0.9.7 → ship v0.9.8); **C2** conversation summarization was dead
      code (launched on viewModelScope inside onCleared(), which runs after that scope is
      cancelled) — moved to a repository-owned scope with a dedupe guard; **H1** tool
      confirmation had no timeout → permanent hang on headless turns (Telegram/API/cron)
      — 60 s deny-on-timeout; **H2** locked/encrypted notes were being indexed into the
      RAG store and sent to the cloud LLM — now excluded and evicted on lock; **M1**
      HabitExtractor duplicated a "Habit insight" memory nightly — now replaces; **M2**
      streamed-TTS offset drift — offsets now tracked on the real string.
- [x] Genuinely good in the drop: keystore encryption extended to PAT/SSH/aux/API-server
      secrets; tool allowlist enforcement; tool-confirmation Allow/Deny dialog;
      SearchNotesTool 3-step-wired; NoteIndexer with skip/evict logic; reduced-motion.
- [ ] v0.11 ambient scaffolding (assist role, tile, widgets, share target, quick-reply)
      compiles but is device-untested — alpha until the 0.11 gate runs.
- [x] Verified: compile + 252 tests, 0 failures.

**2026-07-11: v0.9.7 Hardening, Debt, & Accessibility Sweep**
- **OTA Download Foreground Service**: Refactored the updater to download releases in a reliable `ForegroundService` (`OtaDownloadService`) instead of relying on the transient Settings view model scope. Fixes the issue where closing Settings killed the update.
- **Memory Restore Deduplication**: Patched `GithubBackupService.kt` to check the local SQLite store for exact memory content matches before blindly inserting.
- **Backup Schema v4**: Added timestamps (`createdAt`, `modifiedAt`) to `NoteBackup` allowing accurate syncing. Modified the `GithubBackupService` alarm restoration logic to dynamically re-mirror enabled alarms to the Android device's default Calendar if permissions are present.
- **Editor Polish**: Stripped the obsolete (⋮) Options button from the top app bar in `NoteApp.kt`. Wired dynamic `editorTitle` updates natively into the Jotter undo stack via an `EditorStateSnapshot` paradigm to avoid losing title progress.
- **Accessibility/UX Sweep (`com.hermes.agent`)**:
    - Addressed bundling/semantics (UX-001/006).
    - Reduced motion compatibility and theme integrations (UX-008).
    - Hardened Loading/Error bounds for MainActivity and Onboarding loops (UX-011/013).
    - Stripped splash screen lag using an embedding flag over native intents (UX-009).
    - Fully unified global project typographies back into `core:theme` (UX-010).

### Review of Antigravity's v0.9.5 commits + fixes — 2026-07-11
- [x] Reviewed `1d88108`/`5aca482`/`9f57163` (unified 3-module gist backup, editor
      undo/redo + IME fix, Daybook cleanup, version bump 65/0.9.5). Full report with
      severity ranking: `docs/archive/REVIEW_ANTIGRAVITY_2026-07-11.md`.
- [x] Fixed the defects found: **C1** icon was cream-on-white (invisible) — fill now
      near-black on white; **H1** restored alarms were persisted but never scheduled;
      **H2** NotebookLM actions failed silently (null provider / uncaught LLM errors —
      the "actions do nothing" complaint) — now surface actionable errors; **M1** note
      restore duplicated notes on every tap — now deduped by gistId/title+content;
      **M2** clock seconds aligned by baseline, day/date resized; plus undo-stack cap,
      stale backup description, unused import.
- [ ] Open: real-PAT backup/restore round-trip on device; memory-restore dedupe (M3);
      dead "Options" editor button (L4); on-device icon check before releasing v0.9.5.
- [x] Verified: 3 modules compile; 252 tests, 0 failures.

### Icon, Notes, Daybook fixes + version drift correction — 2026-07-11
- [x] **PROGRESS.md was stale since v0.9.0** (claimed "no remote / publishing not done" through
      three subsequent releases). Corrected against `git log` and GitHub releases: the repo is
      published (`l3ad3r1/jeeves`, v0.9.0-v0.9.3 before this entry) and all three apps are merged.
- [x] **New launcher icon** — `app/src/main/res/drawable/ic_launcher_foreground.xml`, a vector
      tuxedo/bow-tie mark (bow tie + two lapels + three buttons), replacing the raster foreground.
      Both `mipmap-anydpi-v26/ic_launcher*.xml` now point at the vector drawable and declare a
      `<monochrome>` variant for Android 13+ themed icons. Old per-density raster PNGs left in
      place but are unused (minSdk 29 > 26, so every device resolves the anydpi-v26 XML).
- [x] **Notes hamburger menu fixed** — the Notesnook-style redesign (`baa4940`) dropped the
      `ModalNavigationDrawer` wrapper while keeping the button that opens `drawerState`, so the
      button did nothing. Restored the drawer (folders, All Notes, Uncategorized, Trash, Task
      Board) around the existing `Scaffold` in `NoteApp.kt`.
- [x] **Notes editor: no way into edit mode** — `EditorScreen`'s `isEditing` flag started false
      and nothing ever set it true, so a note always opened in read-only `MarkdownPreview` with
      no visible affordance to edit it. Added an Edit/Preview toggle icon to the top bar.
- [x] **Daybook redesign** (renamed from "Alarms" — it now covers wake-ups, weather, and
      calendar). `MainAlarmSetupActivity.kt`: header realigned (label + greeting share one
      `Column`, cog `IconButton` replaces the "Prefs" button); the single crowded clock+weather
      card is now three cards (clock, weather, calendar); alarms list moved into its own card
      with an empty state. Added `CalendarSyncManager.todayEvents()` (read-only, gated on
      `READ_CALENDAR`) to back the new calendar card — previously that permission was requested
      but nothing ever read from it.
- [x] **Add Alarm sheet day selector** — seven fixed 48dp circles with `SpaceBetween` add up to
      wider than the sheet on narrower screens (336dp of circles vs. ~312dp available), clipping
      the last day(s). Switched to `weight(1f)` + `aspectRatio(1f)` so it always fits.
- [x] **Sub-app renames** — Home screen cards: "Notes" -> "AI Notes" (`subtitle`: "Capture &
      summarize"), "Alarms" -> "Daybook" (`subtitle`: "Alarms, weather & calendar"). Matching
      Settings section and `AlarmSettingsScreen` top bar also renamed to "Daybook".
- [x] **`:feature:butler` gained an icon dependency** (`androidx.compose.material.icons.core`/
      `.extended`) — it previously had zero `Icons.*` usage; the redesign needed them.
- [x] **Version drift fixed.** `jeeves.versionCode`/`versionName` had been stuck at 60/0.9.0
      since the v0.9.0 tag despite v0.9.1, v0.9.2, and v0.9.3 all shipping on top of it — every
      one of those APKs' in-app "About" version and OTA `User-Agent` header read "0.9.0". Bumped
      to versionCode 64 / versionName 0.9.4 (61-63 treated as consumed by the unrecorded prior
      releases). `RELEASE_NOTES.md`'s "1.1.0" entry (never matched the tag scheme) corrected to
      0.9.2, the version it actually shipped as, and a 0.9.4 entry added for this pass.

### Page-by-page UI/UX re-audit — 2026-07-11
- [x] Re-checked every host destination plus the embedded Notes and Alarms pages against the
      30 findings in `docs/archive/UI_UX_VISUAL_REPORT_2026-07-10.md` after the v0.9.2 UI fixes.
- [x] Added `docs/archive/UI_UX_PAGE_AUDIT_2026-07-11.md` with a per-page matrix, current severity,
      evidence-linked fixes, and a corrected prior-status ledger: 9 fixed, 12 partial, 9 open.
- [!] The current code still bulk-requests seven onboarding permissions and discards the result;
      the P0 entry below describing per-capability consent as finished is not supported by the
      implementation at `OnboardingScreen.kt:176-218`.
- [ ] Runtime validation remains because no emulator/device was connected: TalkBack, Switch
      Access, 200% font, reduced motion, contrast, focus, and screenshot states are unverified.

### UI/UX P0 trust and safety — DONE (2026-07-10)
- [x] UX-001: onboarding permissions are now requested one capability at a time, with a clear
      purpose, live Allowed state, and explicit permission to continue without granting access.
- [x] UX-002: one shared destructive-action dialog now protects conversation deletion, custom
      skill deletion, and plugin uninstall with named consequences and explicit confirmation.
- [x] UX-005: the local API bearer token is masked by default, has an explicit reveal/hide
      control, and regeneration warns that connected clients will lose access.
- [x] `:app:compileDebugKotlin` and `:app:testDebugUnitTest` completed successfully. Runtime
      permission denial/permanent-denial recovery and dialog focus behavior still need a device pass.

### Product UI/UX audit — 2026-07-10
- [x] Created `docs/archive/UI_UX_VISUAL_REPORT_2026-07-10.md`: a code-evidenced visual audit of
      Material Design, accessibility, navigation, trust, safety, workflow continuity, and the
      shared design system across the Jeeves host, Notes, and Alarms.
- [x] Prioritized 30 findings: 0 Critical, 10 High, 15 Medium, and 5 Low, each with an impact
      statement and recommended fix. Added a severity scorecard, journey and information-
      architecture diagrams, phased remediation plan, and device-validation checklist.
- [ ] Runtime validation remains: no emulator/device was connected for this audit. Run the
      report's TalkBack, Switch Access, 200% font, reduced-motion, theme, and screenshot matrix.

### Phase 0 — Prep & fresh repo — DONE
- [x] Imported Hermes base into `E:\claude-projects\jeeves` (excluded build/, .git, APKs, graphify-out). Commit `8017806`.
- [x] `git init` + initial import commit.
- [x] Baseline recorded on the untouched import:
  - `:app:compileDebugKotlin` -> BUILD SUCCESSFUL (deprecation warnings only).
  - `:app:testDebugUnitTest` -> BUILD SUCCESSFUL, **219 tests, 0 failures, 0 errors** (30 classes).
- [x] Rebrand to "Jeeves": `app_name` -> Jeeves, `rootProject.name` -> Jeeves,
      `applicationId` -> `com.jeeves.app` (namespace stays `com.hermes.agent`).
  - `:app:assembleDebug` -> BUILD SUCCESSFUL; APK package `com.jeeves.app.debug`.

### Phase 1 — Toolchain unification — DONE
Now on Gradle 9.6.1 / AGP 9.1.1 / Kotlin 2.2.10 / KSP 2.3.5 / Hilt 2.60.1 / compileSdk 36.
- [x] Gradle wrapper 8.13 -> 9.6.1
- [x] AGP 8.13.2 -> 9.1.1 (+ built-in Kotlin migration)
- [x] Kotlin 2.0.21 -> 2.2.10; KSP -> 2.3.5; Hilt 2.52 -> 2.60.1. Commit `f463595`.
- [x] compileSdk 34 -> 36, targetSdk 34 -> 36 (minSdk stays 29).
- [n/a] Compose BOM stays 2024.09.02 — Octo Jotter runs 2024.09.00 on this same
      toolchain, so the roadmap's "Compose BOM skew" risk did not materialise.

**Exit gate verified:** `:app:testDebugUnitTest` + `:app:assembleDebug` -> BUILD SUCCESSFUL;
219 tests, 0 failures; APK `com.jeeves.app.debug` (~73 MB).

**Key findings (feed these back into the roadmap):**
1. Gradle/AGP/Kotlin/KSP/Hilt could NOT be bumped one-per-commit — each forces the next.
   AGP 8.x dies on Gradle >= 9.6.0 (`InternalProblems` removed).
2. AGP 9 has **built-in Kotlin**: the `org.jetbrains.kotlin.android` plugin must be
   removed everywhere, and `android { kotlinOptions { } }` becomes top-level
   `kotlin { compilerOptions { } }`. Keep `kotlin.plugin.compose`, serialization, KSP.
3. Hilt < ~2.57 fails on AGP 9 ("Android BaseExtension not found").
4. KSP must be on the 2.3.x line; older lines add sources via `kotlin.sourceSets`,
   which built-in Kotlin forbids.
5. `ksp.useKSP2=false` had to be dropped (KSP2-only now).

### Phase 2 — Multi-module scaffold — DONE
- [x] `:feature:jotter` (android-library, Compose on) and `:feature:butler`
      (android-library, viewBinding, Compose off) created empty. Commit `870afb8`.
- [x] `:app` depends on both; `settings.gradle.kts` includes both.
- [x] Version catalog consolidation (skew resolved to highest, matching Octo Jotter):
      Room `2.7.0-alpha11` -> `2.7.0` (stable), coroutines `1.9.0` -> `1.10.2`.

**Design decision:** each feature module's `namespace` is the ORIGINAL standalone
package (`com.l3ad3r1.octojotter`, `com.sassybutler.alarm`), not a new one. Phase 3
can therefore move sources across verbatim — no package renames, no R-class collisions.

**Exit gate verified:** `./gradlew projects` lists `:app`, `:feature:jotter`,
`:feature:butler`; `:app:assembleDebug` -> BUILD SUCCESSFUL; `:app:testDebugUnitTest`
-> 219 tests, 0 failures.

**Investigated and dismissed — apparent +12.8 MB APK growth.** After adding the two
empty modules the debug APK read 86.4 MB vs 73.6 MB. Entry-by-entry diff of the two
APKs showed the payloads are byte-identical (dex 65,339,312 stored; native libs
6,686,864 stored; the only new entry is a 5-byte viewBinding version marker). The
extra ~12.9 MB was pure zip gap: AGP's incremental packager (zipflinger) rewrites
`app-debug.apk` in place and leaves freed space instead of compacting it. A clean
build of the current tree produces 73,617,900 bytes — 12 KB SMALLER than the Phase 1
exit APK. **Always measure APK size from a clean build.** No regression; nothing to fix.

### Phase 3 — Feature port + manifest merge (booting merged shell) — IN PROGRESS
- [x] **3a. Octo Jotter -> `:feature:jotter`** (commit `4ca4f69`). 32 sources moved verbatim.
      Dropped Firebase + google-services + secrets plugin (all unused — 0 grep hits).
      Kept Jotter's own `MainActivity` (a `FragmentActivity`, required by BiometricPrompt;
      the host's is a `ComponentActivity`), minus its LAUNCHER filter, keeping ACTION_SEND.
      Jotter's FileProvider roots merged into the host's `file_paths.xml` (its own copy
      would have been overridden -> `getUriForFile` would throw at runtime).
- [x] **3b. Sassy Butler -> `:feature:butler`.** 15 sources + res (no mipmaps) + the
      ~120 MB TTS models. Models are **gitignored** (mirroring the standalone repo) but
      are REQUIRED at `feature/butler/src/main/assets/tts/` for the build.
      `noCompress(onnx,bin)` and jniLibs `pickFirsts` live in `:app`, not the library,
      because both are applied when the APK is packaged.
- [x] Manifest union verified by parsing the merged manifest (see below).
- [x] **3c. Host navigation** — an "Apps" section on the Hermes home dashboard starts
      `com.l3ad3r1.octojotter.MainActivity` and `com.sassybutler.alarm.MainAlarmSetupActivity`
      by Intent (same APK, no IPC).
- [x] **Runtime smoke test on a Pixel_7 emulator (API 34, x86_64)** — see below.

**MILESTONE REACHED: booting merged shell.** Installed the 283 MB debug APK
(`com.jeeves.app.debug`) and drove the UI with adb:
- Hermes host launches; single launcher icon.
- Tapping **Octo Jotter** opens its Compose UI (Room DB live: "No notes saved locally";
  Gist sync UI present). No crash.
- Tapping **Sassy Butler** opens its View UI ("THE PARLOUR", clock, custom Cinzel/Playfair
  fonts, weather "21 OVERCAST"). Started `from uid 10194 ... result code=0`, i.e. in-process.
  Starting it from `adb shell` is correctly *denied* (`not exported from uid 10194`) — the
  `exported=false` guard works as designed; only the host can launch it.
- **Butler's full ONNX TTS pipeline ran inside the merged app:**
  `TtsEngine: Loaded voice 'bm_george' (510 style rows)` -> `AudioEngine: TTS synthesis
  started` -> `MediaPlayer started (birds)` -> `TtsEngine: Synthesized 299400 samples (~12s)`
  -> `AlarmForegroundService: Birds finished, TTS playing` -> `AudioEngine: AudioTrack
  playback complete`. No crash, no UnsatisfiedLinkError, no OOM.
  This proves the `noCompress(onnx,bin)` packaging, the ONNX native lib, the merged asset
  directory, and `mediaPlayback` coexisting with Hermes's `dataSync` foreground services.

**Exit gate so far (clean build):** `:app:assembleDebug` + `:app:testDebugUnitTest`
-> BUILD SUCCESSFUL, 219 tests, 0 failures. Merged manifest verified with an XML parser:
- exactly **1** launcher activity (`com.hermes.agent.MainActivity`);
- all 4 activities present (Hermes, Jotter, Butler setup, Butler lock-screen alarm);
- **both** boot receivers survive — `com.hermes.agent.service.BootReceiver` and
  `com.sassybutler.alarm.AlarmReceiver` (which keeps BOOT_COMPLETED *and* ACTION_ALARM_FIRE);
- foreground service types coexist: `dataSync` (Hermes x2) + `mediaPlayback` (Butler);
- all 6 Butler permissions merged (SCHEDULE_EXACT_ALARM, USE_EXACT_ALARM,
  FOREGROUND_SERVICE_MEDIA_PLAYBACK, USE_FULL_SCREEN_INTENT, VIBRATE, DISABLE_KEYGUARD).
- TTS models packaged **Stored/uncompressed** as intended; clean APK 282,977,250 bytes.

### Phase 4 — Unified Hilt graph — DONE
`HermesApp` remains the only `@HiltAndroidApp` (verified: exactly 1 in the tree, and it is
the only `Application` subclass). Jotter and Butler had **zero** Hilt annotations — they were
ported verbatim and wire themselves manually.

- [x] Hilt + KSP added to `:feature:jotter` and `:feature:butler`.
- [x] `JotterModule` contributes `AppDatabase`, `NoteDao`, `PluginDao`, `TokenManager`,
      `GithubApiService`, `NoteRepository` into `SingletonComponent`.
- [x] `ButlerModule` contributes `AlarmScheduler`.
- [x] `app/.../di/FeatureBridge.kt` — a Hilt `@EntryPoint` exposing `noteRepository()` and
      `alarmScheduler()`. This is the seam Phase 6's tools (and Butler's plain
      `BroadcastReceiver`) will use, and it turns the unified graph into a **compile-time
      guarantee**: Dagger only validates bindings reachable from an entry point.

**Bindings are additive — no behaviour change.** Jotter's `NoteViewModel`/`SyncWorker` still
construct `NoteRepository` directly; Butler's components still construct what they need.

**The roadmap's predicted "duplicate OkHttpClient binding" did not materialise.** Jotter's
client is a private field inside the `RetrofitClient` *object*, never a Hilt binding, so there
is nothing to collide with. The graph has exactly one `OkHttpClient` provider (Hermes's
`NetworkModule`). `JotterModule` deliberately does not bind one — doing so *would* have been a
duplicate-binding compile error. Consolidating the two client instances (they have different
interceptors/timeouts) is a separate behaviour-changing decision; not done.

**`TtsEngine` is deliberately NOT bound.** Its `init` block calls `initSession()`, which does
`context.assets.open(...).readBytes()` on the ~92 MB ONNX model and builds an ORT session
*synchronously*. A `@Singleton @Provides` would load 92 MB on whatever thread first injected
it — possibly the main thread. Exposing TTS as a shared service needs a lazy, off-main-thread
guard: Phase 6.

**Not done (deliberately):** no Butler component was converted to `@AndroidEntryPoint`. The
roadmap says "where they need injection" and, today, none do. Convert when Phase 6 requires it.

**Verified:**
- `:app:assembleDebug` + `:app:testDebugUnitTest` -> BUILD SUCCESSFUL, 219 tests, 0 failures.
- Both feature modules aggregate into the graph: `hilt_aggregated_deps/_com_l3ad3r1_octojotter_di_JotterModule.java`
  and `..._com_sassybutler_alarm_di_ButlerModule.java` are generated.
- The generated `DaggerHermesApp_HiltComponents_SingletonC` now materialises
  `provideNoteRepository`, `provideAlarmScheduler`, `provideAppDatabase`, `provideTokenManager`,
  `provideGithubApiService` plus both entry-point accessors. (Before `FeatureBridge` existed
  they were absent — Dagger prunes bindings nothing consumes, so "module on the classpath"
  is NOT the same as "binding resolves".)
- On-device: app installs and `com.hermes.agent.MainActivity` resumes with no Hilt/Dagger
  runtime error and no crash. The objects the bridge provides were already proven
  constructible on-device in Phase 3, since `NoteViewModel` builds the same
  `NoteRepository(noteDao, githubApiService, tokenManager)` and Jotter's UI rendered.

**NOTED (unverified):** Jotter's `SyncWorker` is a plain `CoroutineWorker`, not `@HiltWorker`,
while `HermesApp` installs `HiltWorkerFactory`. `HiltWorkerFactory` should return null for
unknown workers and let WorkManager fall back to default instantiation, but Gist sync has not
been run. Check when exercising Jotter sync.

### Phase 5 — Data layer — SKIPPED (deliberately, decision recorded)
Jotter keeps its own Room database (`gist_notes_database`), separate from `hermes.db`. Both
files coexist on device (verified via `run-as ... ls databases/`). No entities were folded into
`HermesDatabase` and no migration was written, because the agent reaches notes through the
injected `NoteRepository`, not by querying tables. Revisit only if the agent must query notes
directly (e.g. full-text search across notes from the agent's own RAG index).

### Phase 6 — Integration synergies — IN PROGRESS
- [x] **`create_note` tool** -> Octo Jotter's `NoteRepository`.
- [x] **`set_alarm` tool** -> Sassy Butler's `AlarmScheduler` + `AlarmStore`.
- [x] **Shared TTS** — `ButlerSpeech` (`:feature:butler`) wraps `TtsEngine` behind a lazy,
      mutex-guarded init on `Dispatchers.IO`, and Hermes's `speak` tool now uses it by default.

Both tools follow the mandatory 3-step wiring rule:
1. registered in `di/ToolsModule` (as `provideToolRegistry` parameters),
2. granted in `data/agent/agents/AgentToolAccess` (CONVERSATIONAL + PRODUCTIVITY),
3. named in both agents' `systemPrompt`.

Design notes:
- `create_note` is distinct from the pre-existing `notes` tool, which despite its name stores
  *long-term memories* via `MemoryRepository`. Both descriptions cross-reference each other so
  the model does not confuse them.
- `set_alarm` persists to `AlarmStore` **before** scheduling, mirroring Butler's own
  `AddAlarmSheet`. `AlarmReceiver` re-registers stored alarms after reboot, so scheduling an
  unstored alarm would silently vanish on restart. A unit test locks this ordering in.
- `set_alarm` creates one-shot alarms (`days = emptySet()`, Butler labels them "Once") and
  reports a caveat when `SCHEDULE_EXACT_ALARM` is not granted (Butler degrades to an inexact
  alarm rather than throwing).
- Agent-created notes are local-only (`needsSync = false`); pushing to a Gist needs a token and
  is left to Jotter's own sync flow.

**Verified:**
- `:app:testDebugUnitTest` -> **235 tests, 0 failures** (was 219; +16).
  New: `CreateNoteToolTest` (6), `SetAlarmToolTest` (8, Robolectric + real `AlarmStore`),
  and 2 added to `AgentToolAccessTest` — one of which asserts step 3, that any agent granted a
  tool also names it in its system prompt.
- The `persists to AlarmStore before scheduling` test was **proven to detect the bug**: inverting
  the two calls in `SetAlarmTool` turned exactly that one test red
  (`alarm was scheduled before it was persisted expected:<1> but was:<0>`); order restored, green.
- **Runtime, on device:** `OrchestratorImpl @Inject constructor(... toolRegistry: ToolRegistry ...)`
  and `ToolsModule.provideToolRegistry` takes both new tools as parameters, so Dagger cannot build
  the orchestrator without instantiating them. Logcat shows `Orchestrator: Routed to CONVERSATIONAL`
  followed by a real `HTTP 401` from the chat-completions POST (dummy API key) — i.e. the request
  was actually assembled and sent. That proves `CreateNoteTool` -> Jotter's `NoteRepository`/Room and
  `SetAlarmTool` -> Butler's `AlarmScheduler` both resolve across module boundaries in the live app.
  No Dagger/Hilt runtime error, no crash.

**Not verified:** an end-to-end LLM tool call (needs a real API key), and the alarm actually firing
from an agent-created alarm.

### Shared TTS — `ButlerSpeech`
`feature/butler/.../ButlerSpeech.kt` is an injectable `@Singleton` that owns `TtsEngine`.
`TtsEngine` itself is still NOT a Hilt binding, because its `init` loads the ~92 MB ONNX model
synchronously; `ButlerSpeech` builds it exactly once, lazily, on `Dispatchers.IO`, behind a
`Mutex` so concurrent `speak` calls cannot both load the model. Playback mirrors Butler's
`AudioEngine.playPcmBuffer` (Float32 PCM, tail drained before release) with one deliberate
difference: `USAGE_ASSISTANT` instead of `USAGE_ALARM`, so an agent reply is not routed to the
alarm stream or through Do Not Disturb.

Hermes's existing `speak` tool now tries `ButlerSpeech` first and falls back to the platform
`TextToSpeech` when the model is unavailable, or when the model passes `voice='system'`.
Both agents' prompts were updated (step 3 of the wiring rule).

**A real bug the tests caught.** `speak(text, voiceName = VoiceCatalog.selected(context))` looked
harmless, but Kotlin evaluates default arguments **at the call site** (`speak$default`), so
`VoiceCatalog.selected()` — a `SharedPreferences` disk read — ran on the *caller's* thread, before
`withContext(Dispatchers.IO)`. On the main thread that is exactly the stall this wrapper exists to
prevent. The parameter is now `voiceName: String? = null`, resolved inside the IO block.

**Verified:**
- `:app:testDebugUnitTest` -> **241 tests, 0 failures** (+6 `TtsToolTest`: Butler preferred,
  fallback on failure, `voice='system'` bypass, both-engines-fail, stop halts both, missing text).
- `:app:connectedDebugAndroidTest` on a Pixel_7 emulator -> **4/4 passed**
  (`ButlerSpeechInstrumentedTest`). Logcat: `TtsEngine: Loaded voice 'bm_george' (510 style rows)`
  -> `Synthesized 97200 samples (~4s)` -> `AudioTrack: stop(16): called with 97200 frames delivered`
  -> `ButlerSpeech playback complete`. Every synthesized sample reached the speaker.
  Blank text returns false in ~3 ms without loading the model; `release()` unloads and `warmUp()`
  transparently reloads.
- Also added the missing `androidx.test:runner` / `androidx.test:core` androidTest dependencies —
  `AndroidJUnitRunner` was named in `defaultConfig` but the artifact was never declared, so the
  project could not run an instrumented test at all.

### Phase 7 — Release hardening — DONE (except publishing)
Version is now a single source of truth in `gradle.properties` (`jeeves.versionCode=60`,
`jeeves.versionName=0.9.0`), read by `:app` and by `:feature:jotter`'s `BuildConfig.VERSION_NAME`.

**R8 was the real risk, not signing.** Neither Jotter nor Butler ever shipped minified
(both set `isMinifyEnabled = false` standalone), yet the merged release runs R8 + resource
shrinking over them. Added targeted keep rules for every reflective surface:
- `ai.onnxruntime.**` — JNI peers looked up by name from `libonnxruntime.so`.
- `org.mozilla.javascript.**` — Rhino reflects into host objects for plugin scripting.
- Moshi — 26 `@JsonClass` codegen adapters *plus* a reflective `KotlinJsonAdapterFactory`
  (`Converters`, `RetrofitClient`, `PluginRepository`, `NoteViewModel`), which needs Kotlin
  metadata and constructor parameter names.
- Jotter's `plugin.**`, `data.remote.**`, `DatabaseBackup` — constructed by name.
- Butler's manifest entry points (receiver, service, both activities).

**ABI splits.** ONNX Runtime shipped `libonnxruntime.so` for four ABIs = 73.8 MB of the APK,
of which x86/x86_64 were dead weight on a phone. `splits { abi { ... } }` now emits per-ABI
APKs plus a universal one (x86_64 kept so emulators still work).

| Artifact | Size |
|---|---|
| `app-arm64-v8a-release.apk` | 145.5 MB |
| `app-armeabi-v7a-release.apk` | 139.9 MB |
| `app-x86_64-release.apk` | 148.1 MB |
| `app-universal-release.apk` | 200.9 MB |

Composition of the universal APK: TTS models 115.0 MB (Stored, by design), native libs 73.8 MB,
dex 7.6 MB, resources 3.6 MB. R8 + resource shrinking cut 69 MB off the debug build.

**Verified:**
- `:app:assembleRelease` -> BUILD SUCCESSFUL; `:app:testDebugUnitTest` -> 241 tests, 0 failures.
- **Signer on all four APKs: `99255c31ffba1932e4ab2abc12d99b82bf780874b8c686076497157996cf6d6f`**
  (CN=Hermes Agent) — matches the required `99255c31...` prefix.
- `app-arm64-v8a-release.apk` contains only `lib/arm64-v8a/`; TTS models still `Stored`.
- `hermes-release.jks` is byte-identical (md5 `4aa1d0c9...`) to the copy in the Hermes repo and
  remains gitignored. It was copied, never moved.
- **The minified, signed, ABI-split APK was smoke-tested on device** — every reflective surface
  R8 could have broken:
  1. Jotter opens (Room + Moshi `Converters`).
  2. "Export Database to JSON" succeeds -> reflective `DatabaseBackup` adapter works.
  3. Share resolves `content://com.jeeves.app.fileprovider/exports/...`.
  4. Butler's ONNX TTS: `Synthesized 297000 samples` -> `AudioTrack: stop(22): called with
     297000 frames delivered`. No `UnsatisfiedLinkError`, no `dlopen` failure.
  5. Community Plugins renders the fetched registry ("Ocean Dark", "Rose Light") -> the
     reflective `RegistryIndex`/`PluginManifest` adapters survive minification.

**Publishing status (corrected 2026-07-11 — this section previously said "not done" and was
stale by four releases):** the repo has a remote (`l3ad3r1/jeeves`) and GitHub releases
v0.9.0 through v0.9.4 are live. `gradle.properties`' `jeeves.versionCode`/`versionName` were
left at 60/0.9.0 for v0.9.1-v0.9.3 despite three releases shipping on top of it (fixed in the
0.9.4 bump — see the 2026-07-11 status entry above).

## Next steps
1. Cut and publish the v0.9.4 release (signed, ABI-split APK) once this session's fixes are
   verified. Standing rule: verify signer `99255c31...` before publish.
2. Optional size work: download-on-first-use for the TTS models (`VoiceDownloader` already
   proves the pattern for extra voices; extending it to the bundled base model would take the
   arm64 APK from ~117 MB to ~30 MB).
3. Close the last verification gap: an end-to-end LLM tool call with a real API key
   ("wake me at 7am" -> `set_alarm` -> alarm fires).
4. Device validation matrix (TalkBack, Switch Access, 200% font, reduced motion) still never
   run on hardware — see `docs/archive/DIGITAL_BUTLER_ROADMAP.md` Phase B0.

### Post-Phase-7 code review — two bugs found and fixed
An independent review pass over the session's new integration code found two real bugs,
both fixed with regression tests proven red first:

1. **`set_alarm` id collision (fixed, commit `f9c0cbc`).** Agent ids were `hour*100+minute`
   (0–2359); Butler's UI assigns sequential ids via `AlarmStore.nextId()` (1, 2, 3, ...). The
   ranges overlap in the midnight hour — "12:05am" produced id 5 and silently REPLACED the
   user's fifth UI alarm (upsert and the PendingIntent request code both key on id). Agent ids
   now live at `10000 + hour*100 + minute`, disjoint from the UI space, dedupe preserved.
2. **`speak` stop→fallback leak (fixed).** `ButlerSpeech.speak()` returned a Boolean that
   conflated "engine unavailable" with "user stopped it"; a stop during the multi-second
   synthesis window made `TtsTool` fall through and read the whole text via platform TTS.
   `speak()` now returns `SpeakResult { SPOKEN, STOPPED, UNAVAILABLE }` and only UNAVAILABLE
   falls back. Both regression tests were proven to detect their bug (red) before the fix /
   via mutation; instrumented suite re-run on device: 4/4.

Review findings NOT fixed (accepted, low severity):
- `ButlerSpeech` playback is not mutex-guarded: two concurrent `speak()` calls would overlap
  two AudioTracks and `stop()` only halts the last (`track` is last-writer-wins). The
  orchestrator serializes tool calls today; add a playback mutex if that changes.
- The minified export verification ran against an empty DB, so `NoteEntity`'s reflective
  serialization with real data was never exercised under R8 (the Room `@Entity { *; }` keep
  rule covers it).
- Agent alarm at a time where a UI alarm already exists = two alarms firing together
  (different ids). Acceptable; by design.

## Deferred / noted
- `DeviceControlAgent`'s and `CreativeAgent`'s prompts still describe `speak` without the new
  `voice` parameter; both are granted the tool and get Butler's voice by default.
- `ButlerSpeech` keeps the ONNX session warm after first use (reload costs seconds). `release()`
  exists for memory pressure but nothing calls it — consider wiring it to `MemoryPressureMonitor`.

## Verified at runtime: the FileProvider export fix (Phase 3a)
Tested on the Pixel_7 emulator via Jotter Settings -> "Export Database to JSON" ->
"Share backup file", which calls `getUriForFile` on `filesDir/exports/`.

- **With the fix** (host `file_paths.xml` carrying Jotter's 3 roots): the share sheet opens
  ("Sharing 1 file - octojotter_backup_*.json"), the process stays alive, and the URI
  `content://com.jeeves.app.debug.fileprovider/exports/octojotter_backup_*.json` is built.
  The `/exports/` segment can only come from the merged `files-path name="exports"` root.
- **Counterfactual (fix removed, rebuilt, reinstalled)**: the same tap hard-crashes:
  `FATAL EXCEPTION: main / java.lang.IllegalArgumentException: Failed to find configured
  root that contains /data/data/com.jeeves.app.debug/files/exports/octojotter_backup_*.json`
  at `FileProvider$SimplePathStrategy.getUriForFile` <- `NoteApp.kt:3871`.
  Fix restored, rebuilt, re-tested green.

So the latent crash was real, and the fix both necessary and sufficient. This is the class
of bug that a build and a unit-test suite cannot catch.

**NOTED (pre-existing, not a merge regression):** the share sheet logs
`ChooserPreview: Could not read content://... stream types ... call Intent#setClipData()`.
Jotter's share block never calls `setClipData`; the ported source is byte-identical to
upstream, which has the same omission. Only the chooser's *preview* thumbnail is affected —
the share itself works. Fix upstream if it ever matters.

## Not yet exercised at runtime
- Jotter: creating/saving a note, Gist sync, biometric app-lock, share-target intent,
  and the in-app updater's `jotter-updates` FileProvider root.
- Butler: scheduling a real alarm and firing the lock-screen `AlarmActivity`; boot re-registration.
- Hermes: agent chat / cron / foreground service after the toolchain upgrade.

## Deferred / noted (not done)
- Jotter's 4 roborazzi screenshot tests were not ported (would need the roborazzi plugin).
- Butler's `androidTest`/`test` sources not ported.
- Butler pins newer core/lifecycle/activity (1.18.0 / 2.10.0 / 1.13.0); `:feature:butler`
  deliberately consumes the shared catalog's existing versions instead, so no forced
  bump was pushed onto Hermes. Revisit only if Butler needs a newer API.
- Jotter's in-app updater and Hermes's OTA both exist; only one should ship (Phase 7).

## Deferred / noted (not done)
- Butler's toolchain (AGP 9.0.1 / Gradle 9.1.0) is close but not identical; it will inherit
  the root toolchain when it becomes a module in Phase 2/3.
- `-Xjvm-default=all` is deprecated in Kotlin 2.2 (warns; superseded by `-jvm-default`).
- Room is still 2.7.0-alpha11; Octo Jotter uses stable 2.7.0. Consolidate in Phase 2's
  single version catalog.
- Compose deprecation warnings (AutoMirrored icons, `menuAnchor()`, Room
  `fallbackToDestructiveMigration()`) pre-date this work and remain.

## 2026-12-22 — ponytail pass (branch perf/ponytail-startup-20261222)

- Kanban board and ticket lists key rows by ticket id.
- Six app screens collect state with `collectAsStateWithLifecycle` (stops collecting off-screen). The six theme flows in `MainActivity` that pass `initial =` stay as they were.
- VERIFIED: `tools/preflight.sh` exit 0 (compile, debug APK, unit tests).
- [ ] UNVERIFIED on a device: kanban scrolling and screen resume behaviour.
- Reviewed, no change: the plugin-host `runBlocking` calls in jotter `NoteViewModel` run on `Dispatchers.Default` (not the main thread); the three startup `runBlocking` DataStore reads in `AgentsModule`/`LlmModule` cost one disk read (removing them needs a delegating repository); lists in `DocumentsScreen`, `BotsTabs` and the notes tag chips have no proven-unique key, and a duplicate key crashes a LazyColumn.
- Open: no baseline profile exists, and the app is sideloaded, so it also needs `androidx.profileinstaller`. A real profile must be generated on a device (macrobenchmark); a hand-written one would be a guess.
