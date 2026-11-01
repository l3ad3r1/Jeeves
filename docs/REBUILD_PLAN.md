# Jeeves rebuild plan: from three merged apps to one assistant

Date: 2026-10-31. Code: `E:\claude-projects\hermes\jeeves` (master `0653820`, v1.1.7) + `agent-core`.
Reference: CopilotKit/OpenMuse (cloned and read; it is MIT licensed). We take its *product model*, not its stack.

---

## 1. What is wrong today

**Too many places to go.** `TopLevelDestination` has 13 entries and the nav graph adds 22 more routes. The bottom
bar is Home / Chats / Board / Settings, so Notes and Alarms, which are two of the three apps Jeeves was built from,
are not in the main navigation at all. Home is a grid of tiles (New chat, Messaging, Post Office, Bots,
Home Assistant, spaces) with no daily view.

**One concept split across many screens.** "Work Jeeves is doing" is spread over Kanban tickets, Delegate, CRON,
Bots/desktop-bot runs, Evolution bot runs and Post Office. "What Jeeves knows" is spread over Memory, Learning,
Skills and Documents/Artifacts. "Connections" is spread over Connect, Bots, Post Office, `settings_connections` and HA.

**Developer tools shown as features.** Experiment, Evolution, Refine prompts, Refine skills, Logs, Activity
ledger, Usage insights and Plugins sit next to user features.

**Three UI identities.** The agent and Notes are Compose. Alarms is View-based. Each has its own patterns and its own
settings history (five legacy settings stores were already unified into `JeevesSettings`).

**Repo sprawl.** There are 11 local branches. The checkout is on `ccr-b107e716-mc0grf` with 28 modified files that
are not committed (+625/−30, touching native `ai_chat.cpp`, the orchestrator and tool access). Docs: 35 files, many of
them point-in-time audits.

## 2. What to take from OpenMuse

| OpenMuse idea | What it becomes in Jeeves |
|---|---|
| **One main conversation** by default, with side chats when needed | Talk opens the same "Jeeves" thread. Chats are a secondary list. |
| **Outcome-first: ask, see the plan, come back to the result** | Every multi-step request becomes a *Task* with a visible plan card in chat. |
| **Durable tasks**: plan, progress, input requests, pause/resume/cancel/retry, receipts | One `Task` model behind Kanban, Delegate, CRON, bot runs and watches. |
| **Stored action review**: exact recipient, action and accept/reject before any outward write | One Review gate for send/post/delete/pay-adjacent tools, shown as cards and in an inbox. |
| **Inline rich result cards** (email, browser, PDF, plan) | Typed cards for Note, Alarm, Task, Web page, HA entity, Draft message and Bot run. |
| **Avatar = status**: tap it to see current activity and what needs your input | Bloub's face shows the state (idle / working / needs you). Tapping it opens Activity. |
| **Ideas**: suggestions with source evidence, which you can edit, accept or dismiss | Ideas are proactive suggestions on Today, built on the existing habit/proactive engine. |
| **Goals & Tracking**: recurring page checks with dedup and backoff | "Watch this" routines are scheduled Tasks that alert you only when something changes. |
| **Personal context**: editable name, tone, avatar and memories | One "About you & Jeeves" page that merges persona, bot face, memory and learning. |
| **Composer**: send turns into stop, stop keeps the draft, follow-ups wait in a visible queue | The same composer behaviour in ChatScreen. |
| **"Content is evidence, not permission"** | Already in agent-core (injected-text rejection). It becomes a stated product rule. |
| **Agent computer + "Take control"** | Map this to the PC Hermes desktop (Tailscale gateway, `desktop_bots`, browser_exec), so the phone delegates browser and terminal work to the PC. |

**What not to take:** React Native, CopilotKit Intelligence or any cloud-required server. Jeeves stays native
Kotlin, works on-device first and can use the cloud or the PC.

## 3. Target product

> **Jeeves is one butler you talk to. It does the work, shows you its work, and asks before acting on the world.**

### Four tabs
1. **Talk** (default): the main conversation, voice (mic tap = session, long-press = dictation), inline cards,
   plan cards and review cards.
2. **Today**: a briefing with the next alarm, the agenda, what needs you (reviews and input requests), running tasks,
   Ideas, Watches and HA quick controls. It replaces the tile Home.
3. **Library**: Notes (Jotter), Artifacts/Documents and Memory, with **one search** across all of them. Chats history
   lives here too.
4. **Activity**: every task (one-off, scheduled, PC/bot, watch) with filters, plus the **Reviews inbox** and receipts.
   It replaces Kanban, Delegate, CRON and the Bots run views.

The **avatar (top-right) opens a profile sheet** with About you & Jeeves, Models, Connections (messaging, HA, PC bots,
Post Office, MCP, Tasker/Shizuku), Alarms & sounds, Privacy & backup, Updates and **Lab**.

**Lab** is hidden until developer mode is on. It holds Experiment, Evolution, Refine prompts/skills, Plugins,
Logs, Ledger and Usage. Nothing is deleted in the first pass.

### Alarms
Alarms become an agent capability with a Compose list and editor in the shared design system. The **ringing path
(foreground service, full-screen activity, AudioEngine) stays as it is** because it decides whether you wake up.

## 4. Architecture changes

1. **`Task` model** (Room migration v24→v25 or later): `kind` (oneoff / scheduled / remote / watch), `status`,
   `steps[]`, `inputRequest?`, `reviews[]`, `receipts[]`, `origin` (chat id, cron, bot). Adapters move
   Kanban tickets, cron jobs, delegate jobs and desktop-bot runs into it, so there is one repository and one Flow.
2. **Review gate**: one `ActionReview` entity and one interceptor in the tool pipeline (agent-core
   `ToolOverridePolicy` / `AgentToolAccess`). It replaces the per-feature confirmations, such as the Reddit approval
   digest and per-call delegation confirms. Each review is bound to an exact payload digest, as Reddit already does.
3. **Card registry**: tool results carry a typed `CardPayload` that is rendered by a `ResultCard` registry in ChatScreen.
   Unknown payloads fall back to text.
4. **Briefing engine**: one `TodayRepository` that combines alarms, calendar, tasks, reviews, ideas, watches and HA.
5. **Unified search**: one FTS index over notes, artifacts, memory and chats. The vector search in `:core:memory` is
   reused.
6. **Kept unchanged**: the applicationId and `com.hermes.agent` packages (renaming risks updates and the signer
   `99255c31`), the agent-core split, Tinker hot-fix and the OTA channel.

## 5. Phases (each one is a PR and a release, with tests green before merging)

| # | Phase | Done when |
|---|---|---|
| 0 | **Hygiene**: decide what happens to the work on `ccr-b107e716-mc0grf`, prune stale branches, create a `rebuild/cohesive` worktree from master, get a green `tools/preflight.sh` baseline | Clean branch, green baseline |
| 1 | **New shell**: 4 tabs, avatar profile sheet, Lab gate. Every old screen is still reachable | Nav tests; every old route resolves; screenshot pass on the emulator |
| 2 | **Task model + Activity + Reviews inbox**, with adapters for kanban, cron, delegate and bots | Migration test on a copy of the real DB; review gate unit tests |
| 3 | **Talk upgrades**: main thread, plan and result cards, follow-up queue, stop keeps the draft, status avatar | ChatViewModel tests; device run on the S24U |
| 4 | **Today**: briefing, Ideas, Watches | Repository tests; a manual morning-briefing check |
| 5 | **Library**: Notes + Artifacts + Memory + unified search; Alarms editor in Compose | Search tests; a real alarm fires after reboot |
| 6 | **Cleanup**: remove superseded screens, reduce the 35 docs to about 6 (README, ARCHITECTURE, BUILD, RELEASE, STATE, ROADMAP), full device pass | Old routes deleted; preflight green; device checklist done |

The release rule still applies to every version bump: a signed APK published to the public Jeeves-releases repo,
**only after you say so**.

### Status (2026-11-01, branch `rebuild/cohesive-shell`)

| # | Result | Differs from the plan |
|---|---|---|
| 0 | WIP committed and merged (`3234493`) | Baseline was the unit suite, not `tools/preflight.sh` |
| 1 | Four tabs, avatar → Settings, Lab switch | — |
| 2 | `WorkItem` read model over tickets, background tasks, routines; approvals on every screen + Activity badge | **No Room migration**: a live read model, not a stored `Task` table; reviews still time out (60 s, deny) |
| 3 | `FollowUpQueue`, status face, Settings on Talk, auto-title fix | **Typed result cards deferred** |
| 4 | Today briefing, Ideas (consolidator commitments), Watches (`[watch]` routines, silent on `NO_CHANGE`) | — |
| 5 | `LibrarySearch` across notes/chats/documents/memory; open a note from a result | Alarms were already Compose; no rewrite |
| 6 | Back arrows and Activity names on pushed screens; 24 docs moved to `docs/archive/` | **No routes deleted**: every one is still reached from a tab, Settings or Lab |

Still open: typed result cards, durable reviews and a stored task model.

## 7. Phase 7: the phone is the agent's computer (decided 2026-11-01)

OpenMuse gives its agent a server-side Chromium and a Docker Linux box. Jeeves runs on the phone, so the phone is
the computer, not the PC. The tools already exist (`browser`, `shell`/`termux`, file tools, accessibility app
control); this phase adds what OpenMuse is good at: seeing the work and taking it over.

| Step | What | Done when |
|---|---|---|
| 7a | **Visible browser + Take control.** `BrowserSessionMonitor` (agent-core) shares the agent's live WebView; a Browser screen hosts that same view. Take control pauses the agent's browser actions; Hand back resumes them. Password, card and one-time-code fields are never read into snapshots. | Monitor/tool tests; on device: watch a page load, take control, hand back |
| 7b | **Browser chip in Talk and Activity** while a session is open ("Browsing example.com · Watch") | Shown on device |
| 7c | **Receipts**: each browser, shell and app-control step is recorded and listed under its run in Activity | Receipt tests |
| 7d | **"Jeeves is driving" overlay** for app control, with Stop and Take over; app control limited to apps you allow | On device, Stop works mid-run |
| 7e | **Files** in Library for the agent's workspace, with PDFs in and out | On device |
| 7f | **Approvals for background work** by notification (Allow needs unlock, 5-minute wait, then deny) instead of an instant refusal. Not durable across a process restart: a run that dies takes its question with it. | Notification Allow/Deny on device |

### Chat options (from Agora, 2026-11-01)

Per-chat Options (instructions, temperature, longest reply, history budget), a ⋮ menu (search,
rename, regenerate title, share, delete), reply Info, and Settings → Chat (stick to bottom,
thinking, tool details, haptics, reduce motion). Agora is GPL-3.0: ideas only, no code.

Rules that do not change: opening and reading pages needs no approval; every click, typing, shell command and app
action goes through the approval gate. The browser still only reaches public http(s) addresses, and a session's
cookies are forgotten when it closes.

## 8. Phase 8: Jeeves the butler (planned 2026-11-01)

> A butler is noticed for what he has already taken care of. Jeeves should think ahead about your
> day, tell you what matters before you ask, and have the fix ready for one tap, but never act on
> the world without your OK.

**Already there to build on:** the Home briefing (next alarm, weather, calendar, what needs you,
Ideas, Watches); `ProactiveNotifier`, the single gate for pings, with consent, DND, quiet hours,
daily and per-source caps and "Less of this"; `DailyDigestWorker` and `CommitmentNudgeWorker`;
presence places; the consolidator's commitments; the approval gate (in-app and by notification);
the alarm's voice (`ButlerSpeech`).

**One new idea: a Suggestion.** A small rule (a "noticer") looks at your data and proposes
something specific: *"Meeting at 9:00 across town, no alarm set: wake at 7:15?"* Each
suggestion has why (the evidence), a prepared action, and an expiry. It shows as a card on Home with
**Do it / Not now / Never this**, and only as a notification when it is time-critical and the
ping budget allows. "Do it" runs the action through the normal approval gate.

| Step | What | Done when |
|---|---|---|
| 8a | **Home is where you meet Jeeves.** Home is the first tab and the start screen; Bloub wears the coat; Talk's bar loses the face, + and profile (☰ holds New chat / All chats / Settings) | Shown on the S24 Ultra (done 2026-11-01) |
| 8b | **Morning and evening briefings.** Morning: after the wake alarm is dismissed (or at a set time), Jeeves says and shows the day: weather, first event and when to leave, what is due. Evening: what got done, tomorrow's first thing, and a check that an alarm is set for it | Briefing generated from device data with no model needed; spoken once after an alarm; budgeted |
| 8c | **Suggestions and the first noticers**, all on-device: no alarm before an early event; leave-by for an event with a place; rain during your commute → umbrella; double-booked events; a commitment due within 24 h; low battery before a long day | Unit tests per noticer; cards on Home; at most N pings a day through `ProactiveNotifier` |
| 8d | **Prepared actions.** "Do it" sets the alarm, adds the reminder, drafts the message or opens the route, through the approval gate; every result lands in Activity | One tap from card to done; nothing outward-facing without approval |
| 8e | **Learning what you want.** Not now / Never this and ignored cards lower a noticer's weight; a "What Jeeves watches for" page lists every noticer with an on/off switch | Settings page; weights persist; a muted noticer never fires |
| 8f | **Routines Jeeves learns** (later, opt-in): usual leave times by place and weekday from presence, so leave-by and "running late?" use your real habits | Needs a week of presence data; off by default |

Rules: every ping goes through `ProactiveNotifier` (budget, quiet hours); suggestions are context,
not permission (L-008, L-009); private notes and locked items never feed a noticer; no personal
literals (L-004): places, times and names come from the user's own data.

## 6. Decisions (2026-11-01)

1. The uncommitted work on `ccr-b107e716-mc0grf` was committed (`24ee1ae`; agent-core `37fcf48`) and merged into
   master (`3234493`) before the rebuild started.
2. Lab features are hidden behind a Lab switch in Settings, not removed.
3. The Alarms list and editor move to Compose; the ringing path stays View-based. (Phase 5 found they already were
   Compose on the shared `jeevesColorScheme`; no rewrite was needed. The "View-based" note above was stale.)
4. The PC as the "agent computer" is undecided and left for after Phase 3.
