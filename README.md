# Jeeves — AI Assistant & Butler

**One icon instead of three.** Jeeves is an Android super-app that puts a
privacy-first AI agent, a sassy morning-alarm butler and a Markdown notebook in a
single APK. The agent routes every turn to the best model available — cloud
providers first, a local `llama.cpp` model as the fallback that works with no
network — acts on your phone and home through an explicit approval model, and can
set your alarms and read your notes. Every key and token is sealed in the Android
Keystore.

[![Latest release](https://img.shields.io/github/v/release/l3ad3r1/Jeeves-releases)](https://github.com/l3ad3r1/Jeeves-releases/releases)

**Current version: 1.1.7** · Android 10+ (API 29) · arm64-v8a · signed APKs on the
[releases page](https://github.com/l3ad3r1/Jeeves-releases/releases) (signing certificate
SHA-256 starts `99255c31`).

Jeeves is built from three apps:

| Part | What it is | Lineage |
|---|---|---|
| **Agent** | The Hermes agent engine: routing, tools, memory, bots, gateways, backup | [Hermes](https://github.com/l3ad3r1/Hermes-Agent-Android) via the shared [`agent-core`](https://github.com/l3ad3r1/agent-core) library (pinned in `agent-core.ref`) |
| **Sassy Butler** | An intelligent, voiced alarm clock | `l3ad3r1/Sassy-Butler-Alarm` |
| **Jotter** | Markdown notes with GitHub sync and plugins | `l3ad3r1/Octo-Jotter` |

Jeeves keeps its own `com.jeeves.app` identity, branding and release signing, so it
installs alongside a standalone Hermes.

---

## Contents

- [Highlights](#highlights)
- [How Jeeves is organised](#how-jeeves-is-organised)
- [Install](#install)
- [The butler](#the-butler)
- [Jotter notes](#jotter-notes)
- [The agent](#the-agent)
- [Safety and approvals](#safety-and-approvals)
- [Your data: backup, restore, hot-fix](#your-data-backup-restore-hot-fix)
- [Building from source](#building-from-source)
- [Repository layout](#repository-layout)
- [Documentation](#documentation)
- [Roadmap](#roadmap)
- [Attribution](#attribution)

---

## Highlights

- **A butler that wakes you up and briefs you,** with honorifics, sass that grows
  with every snooze, weather and calendar, spoken by an on-device voice.
- **Notes the agent can use.** Markdown notes and to-dos pulled into context
  automatically; the agent can create and search them, and set or delete your alarms
  by talking to it.
- **Works with or without the cloud.** Any OpenAI-compatible provider, ranked and
  failed over, then an on-device GGUF model with prefix reuse and one slot per role.
- **About 50 tools,** five cooperating agents, a Bots hub, Home Assistant, a PC
  gateway over LAN or Tailscale, and messaging gateways.
- **It improves itself, with you in the loop:** Jeeves proposes improvements from how
  you use it; a bot builds an approved one, another reviews it, you read the code.
- **Backups you own:** a password-encrypted full backup and a daily upload to a private
  GitHub repo.
- **Hot-fix patches** fix a shipped release without a reinstall.

---

## How Jeeves is organised

One assistant, four tabs. Settings opens from the avatar at the top-right of every tab.

| Tab | What it is |
|---|---|
| **Talk** | One running conversation with Jeeves. Messages sent mid-reply wait in a queue; Jeeves' face shows what it is doing. "New chat" opens a separate side chat. |
| **Today** | A briefing from your real data: next alarm, calendar, weather, what is waiting on you. **Ideas** from things you said you would do, and **Watches** that check a page or topic and tell you only when it changes. |
| **Library** | Notes, chats, documents, memory and skills, with one search across them (locked and encrypted notes stay inside Notes). |
| **Activity** | Every piece of work: task board tickets, background tasks, routines and watches, in one list with one set of states. A tool call waiting for your OK shows here and on any screen. |

Developer and experimental screens (feature evolution, refinement, modules, plugins,
usage, A/B, logs) are under **Settings → Lab**, off by default.

---

## Install

1. Download `jeeves-vX.Y.Z.apk` from the
   [latest release](https://github.com/l3ad3r1/Jeeves-releases/releases/latest) and install it.
   It updates over any earlier release signed with the same key. The APK is about
   130 MB because it bundles the Kokoro voice model.
2. Grant permissions as prompted. Jeeves asks only when a feature needs one;
   **Settings → Device & security → About, permissions & security** shows every
   permission as a live toggle.
3. **Settings → Assistant → Providers** — add your provider and API key (OpenAI,
   OpenRouter, Nous, Gemini, Groq, DeepSeek or any OpenAI-compatible `/v1` endpoint).
   Keys are typed in the app and stored encrypted. Or download an on-device model from
   the in-app catalog, or point Jeeves at your own `.gguf`.
4. Set your morning alarm: **Today → Daybook** (or tap the alarm line in the briefing).
5. Optional: connect a PC gateway, Home Assistant or a messaging gateway, link Jotter to
   GitHub, or restore a backup during first-run setup.

---

## The butler

**Sassy Butler** is an alarm clock with a personality.

- **Daily briefing on wake:** the butler greets you and reads your day — weather and
  calendar events — composed fresh and pre-generated ahead of time so the alarm is
  never waiting on a network call.
- **Honorifics:** it addresses you as Sir, Madam or Boss.
- **Sass that scales:** the more you snooze, the sharper it gets. You choose the *sass
  level* and the *snooze duration*.
- **Spoken on-device:** a bundled Kokoro voice model plus a voice catalogue and
  downloader for more voices; phoneme-based speech, a foreground alarm service, and an
  alarm screen that takes over when it fires.
- **Reliable:** alarms are re-armed after a reboot or a restore.
- **Talk to it:** the agent has `set_alarm` and `delete_alarm` tools, so "wake me at 6:30
  tomorrow" or "cancel my Monday alarm" works from chat. Deleting asks for your
  approval first.

---

## Jotter notes

**Jotter** is a Markdown notebook that the agent can read.

- **Markdown notes, to-dos and long-form documents,** with tags, folders and drafts.
- **GitHub sync:** notes sync as Gists or to a repository you pick, in the background.
- **App lock,** themes, and a database backup that is part of Jeeves' full backup.
- **Plugins:** community plugins installable from a registry — declarative themes and
  script plugins — plus a debug log screen.
- **Note AI:** summarise and refine notes through the same router as the rest of the app.
- **Agent access:** the agent creates and searches notes (`create_note`,
  `search_notes`) and pulls relevant ones into context automatically. Notes are reached
  through the repository and the retrieval index, never raw SQL, and Jotter's database
  stays separate from the agent's.
- A quick-jot widget puts a new note one tap away.

---

## The agent

The agent is the Hermes engine, so everything Hermes does, Jeeves does.

### Models and routing

- **Hybrid router.** `HybridLlmRouter` ranks every configured provider by quality, cost
  and latency, fails over in order, and only then uses the on-device model. A *primary /
  specialist* split sends simple turns to a fast model and reasoning-heavy turns to a
  stronger one. Routing aliases let a prompt ask for depth (`ultrabrain`) or speed
  (`quick`).
- **Error handling.** Failures are classified — retry, fail over or surface — so a bad
  key or TLS error is shown instead of marched across every provider, and an empty
  completion triggers failover instead of a blank bubble. Reasoning models get a
  10-minute read timeout.
- **Provider caching.** Prompts carry the tool schema only and the system prompt is
  split so the stable half can hit prompt caching; about 18 rarely used tools sit behind
  a tool-search bridge, cutting request payloads by roughly 42%.
- **PC relay** for turns that should run on a model on your own PC.
- **Reasoning effort** (minimal to high) is set from the composer.

### On-device inference

- A pinned `llama.cpp` submodule (arm64, CMake/NDK) runs Llama 3.2 1B, Qwen 2.5 or any
  `.gguf` you supply.
- **KV prefix reuse** reuses the longest token prefix already cached; recall sits after
  the history and the history window drops in quanta so the prefix holds still.
- **Two KV lanes** keep background work (the conversation brief) from evicting the chat
  prefix, at no extra memory.
- **One model slot per role** keeps the tool-calling model (FunctionGemma 270M, with
  confidence scoring) resident beside the chat model, gated on available RAM.
- Prefill on a long thread is about 9x faster than it was; a chat turn with a tool call
  reused 741 of 778 tokens with zero reloads on a Galaxy S24 Ultra.

### Agents, tools and skills

- **Five roles** — Conversational, Productivity, Research, Device control, Creative —
  with plan-then-execute and a per-step tool-call loop. Deterministic phone commands are
  parsed locally and skip the model.
- **About 50 tools:** calendar, alarms, to-dos, notes, bookmarks, contacts, calls and
  messages, media, navigation, device settings and control, camera, notifications, web
  search and fetch, a WebView browser, file read / write / patch / search with
  checkpoints, shell and Termux, vision, image generation, text-to-speech and
  transcription, Home Assistant, Kanban, scheduler and standing orders, webhooks, memory,
  session search, skills, delegation, desktop-bot control — plus the butler and Jotter
  tools above.
- **Screen automation** through an accessibility service (analyse, tap, swipe, type,
  launch apps), always interactive.
- **Skills** the agent matches, creates and improves, vetted before use and size-limited;
  install more from a SHA-256-pinned hub.
- **Delegate** background tasks, **CRON routines** (5-field expressions), a **heartbeat**
  for standing orders, and **MCP servers and connectors**.
- **Kanban** tickets with an evidence state (prepared, running, verified).
- **Learning and ledger:** a user model and learned facts you can edit, and a persisted
  *What Jeeves did* ledger of every tool run.
- **A/B benchmark** to compare two models on one prompt with live time-to-first-token
  and tokens/s.

### Feature evolution

Jeeves improves itself from how it is used. It mines your usage for places it falls short,
proposes improvements, has a desktop **builder** bot make each approved one and a
**reviewer** bot check it, and tests it on the phone in a scratch sandbox. You read the
exact code, permissions and test results before anything installs. Script modules
hot-load; changes that need Kotlin go through a draft pull request and a human merge and
arrive as a hot-fix patch. Modules may not shadow `create_note` or `set_alarm`.
Nothing is built or installed without your approval. See
[docs/FEATURE-EVOLUTION.md](docs/FEATURE-EVOLUTION.md).

### Memory and retrieval

Sliding window plus a long-term semantic store (hybrid vector + BM25) with separate
spaces for saved memory and documents, daily consolidation while charging, an index
rebuilt from the database after a restart or restore, document indexing, and FTS5 session
search. Embeddings come from on-device all-MiniLM-L6-v2 when the model files are present,
otherwise hash vectors (see [docs/BUGS.md](docs/BUGS.md)).

### Bots hub

Chat with and manage every bot in one place: **L**ocal on-device personas, **D**esktop bots
on your PC gateway (with availability badges), and the **C**hief of Bots — one thread
backed by your PC's default agent and the on-device model, answered by the phone if the PC
is unreachable. Creating, listing and removing bots is handled by the app behind the
usual Allow/Deny prompt, and the Chief can discover the bots already on your PC.

### Connectivity

- **PC gateway** over LAN or an embedded **Tailscale** node.
- **Local API server:** an OpenAI-compatible endpoint other apps and machines on your
  network can call; bearer-token only, it fails closed with no key.
- **AI Post Office** (Settings → Connections) for conversations the courier files from other agents.
- **Messaging gateways:** Telegram, Discord, Signal and WhatsApp bridges and webhooks.
- **Home Assistant:** read and control entities with per-category approvals (locks,
  covers and alarm panels always ask) and an embedded dashboard you can pin as a tile.
- **Companion apps:** one-tap F-Droid installs of Termux and Shizuku.

### Proactivity, voice and interface

- **Proactivity:** a heartbeat that runs standing orders (skipping under Battery Saver),
  an ambient presence beacon for your own labelled places (coordinate discarded), a daily
  digest, nudges and commitment follow-ups with quiet hours and a ping budget, and
  notification triage.
- **Voice:** speech input and text-to-speech, hands-free Talk mode with barge-in. In the
  composer the microphone taps into a hands-free session and long-presses into dictation;
  send only sends or stops. Jeeves can be set as the device assistant.
- **Plugins:** in-app JavaScript plugins in a sandbox with an uncatchable instruction
  deadline, first-party native plugins, and SHA-256-pinned community modules.
- **Interface:** Jetpack Compose and Material 3, OLED-monochrome theme, a two-row composer,
  auto-titled conversations, four tabs (Talk, Today, Library, Activity), grouped Settings
  with a Lab switch, quick-jot widgets, a Quick Settings tile, crash reports,
  accessibility strings, and English, Spanish, French, German, Japanese and Simplified
  Chinese.

---

## Safety and approvals

- Deterministic phone actions are parsed locally before any model runs.
- **Two gates:** per-role grants decide which tools a role sees; a runtime policy (allow /
  confirm / deny by origin) decides whether a call runs.
- Auto-approval is opt-in under **Settings → Assistant → Actions & approvals**. Screen
  automation, app launching, shell and Termux stay interactive; shell and Termux need
  biometrics or the device PIN every time. Deleting an alarm and clicking in the browser
  ask first.
- **Secrets:** AES-256-GCM under a non-exportable Keystore key, TLS enforced, OAuth `state`
  verified, output redaction fails closed, SSH needs a verified host-key fingerprint.
- External input (shared text, notifications) only pre-fills the composer.
- **Code loading:** the only code loaded after install is a hot-fix patch that passes
  Tinker's signature check, Jeeves' own patch gate and a listener check. Code produced on
  the device, by a model or by a bot is never loaded.
- An in-app security-audit panel summarises the above.

---

## Your data: backup, restore, hot-fix

### Backup and restore

- **Backup & Restore** (Settings → Advanced) exports selected parts — memory, skills,
  config, chat history, Bots setup, cloud API keys.
- **Full Backup** takes the app's whole storage — databases (including Jotter's), settings,
  keys and tokens, preferences, private files and the workspace — into one file encrypted
  with a password you choose (AES-GCM, PBKDF2). Restore is verified first and applied on
  the next launch; a wrong password or damaged file changes nothing, and the old database
  is kept. Credentials carry over to a new install, re-sealed under its Keystore.
- **Cloud backup** (Settings → Advanced) uploads a full backup to a private GitHub repo you
  choose, under `backups/jeeves/<device>/`, one folder per device, with an optional daily
  upload that keeps the newest ten. It is encrypted on the phone before it leaves. The
  Tailscale sign-in belongs to one device and is not carried across; after a restore Jeeves
  asks for permissions once. Hot-fix state is not included in backups.

### Hot-fix patches

Jeeves uses [Tencent Tinker](https://github.com/Tencent/tinker) to fix a shipped release
without a reinstall. Settings → About → Updates downloads a patch from the release
channel, checks its signature, size and base build, and stages it; **nothing restarts until
you tap**. A crash guard removes a patch that crashes the app three times right after
start, you can remove one yourself, and removed or rolled-back patches are remembered
**per release**.

Releases from **1.1.4** are built to be patchable: `-dontobfuscate`, R8 class merging off
(a larger APK), and tooling that refuses a patch whose loader classes or manifest differ
from the base. Only **1.1.5 and later can receive** patches: the source repo is private, so
updates and patches are published to the public
[Jeeves-releases](https://github.com/l3ad3r1/Jeeves-releases) repo, which earlier builds do not
check.

**Verified on a device** (Galaxy S24 Ultra, the signed 1.1.5 release): a patch was offered,
downloaded, prepared, applied on restart (a visible label changed) and removed again, and a
removed patch was not offered again; a patch that crashed at start was rolled back by the crash
guard after three crashes; and a string-resource patch (the Settings title) was applied and
removed. See [docs/TINKER-HOTFIX.md](docs/TINKER-HOTFIX.md).

---

## Building from source

```bash
git submodule update --init            # pinned llama.cpp
./gradlew :app:assembleDebug           # debug APK
./gradlew :app:testDebugUnitTest       # unit tests (Robolectric)
./gradlew :app:assembleRelease         # signed release (see below)
```

A release build needs `JAVA_HOME` (JetBrains Runtime), `ANDROID_HOME`, `VULKAN_SDK` and
`mingw64/bin` on `PATH`, or the `vulkan-shaders-gen` host tool fails. Signing values are in
the gitignored `hermes.local.properties`; versions are the `jeeves.*` values in
`gradle.properties`. Archive every release with `tools/tinker/jeeves-tinker.ps1
archive-base` so it can be patched later.

| Toolchain | |
|---|---|
| Gradle / AGP / Kotlin / KSP | 9.6.1 / 9.1.1 / 2.2.10 / 2.3.5 |
| JDK | 21 (JetBrains Runtime) |
| minSdk / targetSdk | 29 / 36 |
| UI / DI / DB | Compose + Material 3 / Hilt / Room (schema v24) |
| Native | `llama.cpp` submodule, arm64-v8a |

The code namespace stays `com.hermes.agent`; only the `applicationId` is `com.jeeves.app`.

---

## Repository layout

```
app/                  # the agent app (namespace com.hermes.agent, applicationId com.jeeves.app)
feature/butler/       # Sassy Butler (com.sassybutler.alarm): alarms, briefing, voices, tools
feature/jotter/       # Jotter (com.l3ad3r1.octojotter): notes, GitHub sync, plugins, tools
core/                 # app-level settings and theme modules
tools/tinker/         # hot-fix patch CLI and scripts (archive-base, build-patch, publish)
tsnet-bridge/         # embedded Tailscale node
docs/                 # architecture, build, bugs, hot-fix, feature evolution
```

Feature modules reach the agent through Hilt bridges and keep their original packages.
The butler's text-to-speech engine is not a Hilt binding (it is a 92 MB synchronous load):
always go through `ButlerSpeech`.

---

## Documentation

| | |
|---|---|
| [ARCHITECTURE.md](docs/ARCHITECTURE.md) | Layered design |
| [MODULES.md](docs/MODULES.md) | Package reference |
| [BUILD.md](docs/BUILD.md) | Toolchain, signing, release |
| [BUGS.md](docs/BUGS.md) | Known issues and limits |
| [TINKER-HOTFIX.md](docs/TINKER-HOTFIX.md) | Hot-fix patches end to end |
| [FEATURE-EVOLUTION.md](docs/FEATURE-EVOLUTION.md) | How the app proposes improvements |
| [REBUILD_PLAN.md](docs/REBUILD_PLAN.md) | The one-assistant rebuild: tabs, phases, decisions |
| [STATE.md](docs/STATE.md) | Working state, constraints and decisions |
| [archive/](docs/archive/) | Past plans, phase notes, audits and reviews |
| [CONTRIBUTING.md](CONTRIBUTING.md) | How to contribute |
| [PROGRESS.md](PROGRESS.md) | Verified and unverified work, newest first |

---

## Roadmap

1. **On-device inference that stays pleasant** — OpenCL offload for Adreno is wired but off
   by default and not yet built or run.
2. **Retrieval that survives a restart** — a persistent vector index and a download for the
   MiniLM embedder.
3. **Rebuild follow-ups** ([docs/REBUILD_PLAN.md](docs/REBUILD_PLAN.md)): typed result cards
   in chat, durable reviews that wait for you instead of timing out, and a stored task model
   behind the Activity list.
4. **More device coverage for hot-fix** — apply, remove, crash-guard rollback and string-resource patches are verified on a Galaxy S24 Ultra release build; layout and drawable patches and other Android versions are not.

Engine work belongs in [`agent-core`](https://github.com/l3ad3r1/agent-core) and lands in
both apps; see [CONTRIBUTING.md](CONTRIBUTING.md).

---

## Attribution

Shares the `agent-core` engine with [Hermes](https://github.com/l3ad3r1/Hermes-Agent-Android),
conceptually aligned with [NousResearch/hermes-agent](https://github.com/NousResearch/hermes-agent)
(no source taken). Hot-fix patching uses [Tencent Tinker](https://github.com/Tencent/tinker).
Butler alarm lineage: `l3ad3r1/Sassy-Butler-Alarm`; Jotter lineage: `l3ad3r1/Octo-Jotter`.
Direction: **l3ad3r1**. Build and test assistance: **OpenAI Codex** and **Claude**.
