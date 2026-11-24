# Jeeves on Wear OS

A watch companion (`:wear`) ported from AllFather's Wear OS app (MIT, kaishi00 + JusticeFist,
`licenses/ALLFATHER-LICENSE.txt`). The watch has no agent of its own: it sends a question to the Jeeves
phone app, which runs it and streams the answer back.

- **Ask:** tap the mic (or the keyboard) in the app, or the tile's *Ask* chip. Speech recognition runs on the watch.
- **Answer:** shown as it streams and read aloud sentence by sentence with the watch's TTS (*Read aloud* toggle).
  With the app closed, a finished answer arrives as a notification.
- **Tile and complication:** next calendar event (if Jeeves has calendar permission) or "Jeeves working".

## How it works
| Direction | Path | Payload |
|---|---|---|
| watch → phone | message `/jeeves/ask` | `{q}` |
| phone → watch | message `/jeeves/reply` | `{text, done, error?}`: an empty one on receipt, then at most twice a second |
| phone → watch | data `/jeeves/status` | `{name, next_title, next_at, working, stamp}` |

On the phone, `WatchListenerService` hands each question to `WatchAskWorker` (expedited WorkManager), which
runs a saved BACKGROUND turn in the **From the watch** chat via `ChatRepository.sendMessageOrchestrated`.
BACKGROUND means tools that need a confirmation are refused, since nobody can confirm from the wrist.

## Build and install
The Data Layer only pairs apps with the same applicationId **and** signing key, so `:wear` mirrors `:app`
(`com.jeeves.app`, `.debug` on debug builds, release key from `hermes.local.properties`). Build both on the same machine.

```
./gradlew :wear:assembleDebug :wear:testDebugUnitTest
adb -s <watch> install -r wear/build/outputs/apk/debug/wear-debug.apk
```
Test without speaking: `adb -s <watch> shell am start -n com.jeeves.app.debug/com.jeeves.wear.MainActivity --es ask "What's next today?"`

Not ported (yet): AllFather's "Talk live" call from the wrist (its phone half streams duplex PCM into a
live-call engine; wiring that to Jeeves' TalkSessionController is a separate job) and phone-voiced answers
(AllFather sends clips from its host's TTS; this watch uses its own TTS instead).
