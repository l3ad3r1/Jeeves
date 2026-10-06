# Jeeves — AI Assistant & Butler

**Jeeves** is an Android super-app: a proactive productivity suite and a
conversational agent in one APK. It merges the Hermes agent engine with a
morning-alarm butler and a Markdown notebook, routes each turn to the best
available model (cloud-first, on-device GGUF fallback), and keeps every secret
in the Android Keystore.

> **Status — v1.1.4 (2026-10-06).** Signed release APKs are attached to each
> [GitHub release](https://github.com/l3ad3r1/Jeeves/releases). Jeeves shares its
> engine with the public **Hermes** app through the
> [`agent-core`](https://github.com/l3ad3r1/agent-core) library (pinned per build
> in `agent-core.ref`); it keeps its own `com.jeeves.app` identity, branding, and
> release signing so it installs alongside a standalone Hermes.
>
> Since 1.0.3: full encrypted **backup and restore** and **cloud backup to a
> private GitHub repo**, the **Bots hub** with a hybrid Chief of Bots, the agent
> can delete Sassy Butler alarms (with approval), Kokoro on-device voice, a
> **feature-evolution** loop that proposes improvements from how you use the app,
> and **hot-fix patches** delivered without a reinstall. 1.1.4 is the first
> Jeeves release built so those patches can be applied.

---

## Direction

Jeeves and [Hermes](https://github.com/l3ad3r1/Hermes-Agent-Android) are two
products on one engine. Hermes is the focused agent; Jeeves is the everything-app
— the same agent plus a notebook and a morning-alarm butler, for people who would
rather have one icon than three.

Current priorities:

1. **On-device inference that is pleasant to use.** KV prefix reuse, a separate
   KV lane for background work, and one model slot per role so a tool call stops
   evicting the chat model.
2. **Your data survives your phone.** Full backups, daily cloud backup, and
   hot-fix patches instead of reinstalls. Retrieval is next — real MiniLM embeddings are wired, but
   the model is not downloaded and the index is in-memory (see
   [docs/BUGS.md](docs/BUGS.md)).
3. **Deeper merge.** Jotter and Butler still feel like guests. Notes that the
   agent can actually reason over, and alarms it can set conversationally, are
   where this app earns its shape.

Engine work belongs in [`agent-core`](https://github.com/l3ad3r1/agent-core) and
lands in both apps; see [CONTRIBUTING.md](CONTRIBUTING.md).

---

## What's in the app

### Agent core (shared with Hermes)
- **Model routing** — `HybridLlmRouter` ranks configured cloud providers by
  quality/cost/latency, fails over in order, then falls back to an on-device
  Llama 3.2 1B (or any `.gguf` you supply) via a pinned `llama.cpp` submodule.
- **On-device prefill** — each turn reuses the longest token prefix already in
  the KV cache instead of re-prefilling the system block, and background work
  (the conversation brief) runs on a second KV lane so it cannot evict the
  conversation's cached prefix.
- **Hands-free voice** — the composer microphone runs a voice session on tap:
  Jeeves listens, answers aloud, then listens again. Long-press is plain
  dictation, for speaking a message without being answered out loud.
- **Multi-agent orchestration** — five roles (Conversational, Productivity,
  Research, Device control, Creative), plan-then-execute with a per-step
  tool-call loop; deterministic phone commands skip the LLM.
- **~50 tools** behind two gates (per-role grants + a runtime allow/confirm/deny
  policy): calendar, alarms, communication, media, navigation, device settings,
  camera, Home Assistant, web search/fetch, file read/write/patch, shell + Termux
  (biometric-gated), accessibility screen automation, Kanban, memory, skills,
  delegation.
- **Memory & RAG** — sliding-window + long-term semantic store (vector + BM25),
  daily fact consolidation while charging, document indexing.
- **Plugins** — in-app JavaScript plugins (`ScriptPluginEngine`, Room-backed),
  first-party native plugins, and SHA-256-pinned community modules over HTTPS.
- **Gateways** — Telegram, Discord, Signal, WhatsApp, webhooks, and a local API
  server other apps on your network can call.
- **Proactivity** — background heartbeat runs standing orders on a schedule,
  ambient presence beacon (labelled places only, coordinate discarded), digest
  and nudges with quiet hours.
- **Home Assistant** — read/control with a per-category approval model, plus an
  embedded dashboard (token-seeded WebView + optional Home-screen tile).
- **Bots hub** — chat with and manage on-device personas, desktop bots on your PC
  gateway, and the hybrid Chief of Bots (PC agent plus on-device model in one
  thread; the phone answers if the PC is unreachable).
- **PC gateway & Tailscale** — talk to a desktop agent over LAN or an embedded
  Tailscale node, with a relay fallback; the local API server fails closed
  without a key.
- **Security** — provider keys/tokens AES-256-GCM under a non-exportable Keystore
  key, TLS enforced, OAuth `state` verified, plugin sandbox with an
  uncatchable instruction deadline, in-app security-audit panel.

### Jeeves features
- **Sassy Butler** — an intelligent alarm clock: daily briefing on wake, honorifics
  (Sir / Madam / Boss), sass that scales with your snoozes, weather + calendar.
- **Jotter** — Markdown notes, to-dos, and long-form documents that Jeeves pulls
  into context automatically.
- **Self-improvement** — Jeeves reflects on how its skills and agents performed on
  your device and proposes changes; every change is approved by you and version-
  tracked for rollback.
- **Backup & restore** — **Full Backup** (Settings → Advanced) puts the whole
  app — database, settings, keys, preferences, workspace — into one
  password-encrypted file; restore is verified first and applied on next launch.
  **Cloud backup** uploads it to a private GitHub repo you choose, one folder per
  device, with an optional daily upload (newest ten kept).
- **Butler from chat** — the agent can set and delete Sassy Butler alarms; deleting
  asks for approval first. Daybook keeps working while permissions are requested.
- **Kokoro voice** — a bundled on-device voice model (the APK is about 130 MB
  because of it).
- **Feature evolution** — from your usage Jeeves proposes improvements; a desktop
  bot builds an approved one and another reviews it, and you read the code and
  permissions before anything installs. Kotlin changes ship as hot-fix patches.
  See [docs/FEATURE-EVOLUTION.md](docs/FEATURE-EVOLUTION.md).
- **Hot-fix patches** — small signed patches (Tencent Tinker) fix a bug in a
  shipped release without a reinstall. Settings → About → Updates downloads,
  verifies and stages a patch; nothing restarts until you tap, and a crash guard
  removes a patch that crashes the app three times right after start. Removed or
  rolled-back patches are remembered per release. Releases from 1.1.4 are built to
  be patchable (no obfuscation, no class merging); that path is verified on
  Hermes and not yet tested on a device for Jeeves.
  See [docs/TINKER-HOTFIX.md](docs/TINKER-HOTFIX.md).
---

## Getting started

1. Install the latest APK from [Releases](https://github.com/l3ad3r1/Jeeves/releases).
2. Grant permissions as prompted — Jeeves asks only when a feature needs one, and
   **Settings → Device & security → About, permissions & security** shows every
   permission as a live toggle.
3. **Settings → Assistant → Providers** — add your LLM provider and API key
   (entered in-app, encrypted).
4. Set your morning alarm from **Sassy Butler** on the Home screen.

## Building from source

```bash
git submodule update --init            # pinned llama.cpp
./gradlew :app:assembleDebug           # debug APK

# Release build needs the Vulkan + MinGW toolchain on PATH
# (JAVA_HOME=JBR, ANDROID_HOME, VULKAN_SDK, mingw64/bin) or the
# vulkan-shaders-gen host tool fails.
./gradlew :app:assembleRelease
```

| Toolchain | |
|---|---|
| Gradle / AGP / Kotlin / KSP | 9.6.1 / 9.1.1 / 2.2.10 / 2.3.5 |
| JDK | 21 (JetBrains Runtime) |
| minSdk / targetSdk | 29 / 36 |
| Native | `llama.cpp` submodule, arm64-v8a |

The code namespace stays `com.hermes.agent`; only the `applicationId` is
`com.jeeves.app`.

## Advanced usage

- **CRON routines** — schedule background agent tasks with 5-field CRON expressions
  (Settings → Connections & automation → CRON routines).
- **Delegate** — one-shot background agent tasks via WorkManager, results on Home.
- **A/B benchmark** — compare two models on one prompt with live TTFT / tok-s.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) and
[docs/BUGS.md](docs/BUGS.md) for the design and known issues.

## Attribution

Shares the `agent-core` engine with [Hermes](https://github.com/l3ad3r1/Hermes-Agent-Android),
conceptually aligned with [NousResearch/hermes-agent](https://github.com/NousResearch/hermes-agent)
(no source taken). Butler alarm lineage: `l3ad3r1/Sassy-Butler-Alarm`; Jotter
lineage: `l3ad3r1/Octo-Jotter`. Direction: **l3ad3r1**. Build/test assistance:
**OpenAI Codex** and **Claude**.
