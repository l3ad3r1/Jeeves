# Hot-fix patches (Tinker)

Jeeves can fix its own Kotlin/Java code, native libraries and resources **without a
reinstall**: a small patch built on the release PC is published with the release, the phone
offers **Apply fix (restart required)**, verifies it, and Tinker loads it the next time Jeeves
starts. It is not "live": the user always restarts, and always chooses to.

This is the delivery path for `APP_CHANGE` fixes from [feature evolution](FEATURE-EVOLUTION.md)
once their pull request is merged, and for any other small fix to a published release.

Runtime: Tencent Tinker `1.9.15.2` (`tinker-android-lib` / `tinker-android-loader`).
Patch generation: Tinker's own `tinker-patch-lib` of the same version, driven by `tools/tinker`.

```
merged PR ──► PC: build-patch (fix build vs archived base, tinker-patch-lib, release-key signature)
                 └─► publish: jeeves-patch-<baseTinkerId>-<n>.apk + jeeves-patch.json on release v<base>
phone: OTA check ──► patch for *this* TINKER_ID? ──► "Apply fix (restart required)"  [user taps]
        ──► download to app-private storage ──► PatchGate (sha256, TINKER_ID, every entry signed by
            this app's certificate) ──► Tinker :patch process (signature + TINKER_ID again)
        ──► "Restart now" [user taps] ──► Tinker loads the patch at start (and re-checks it)
```

## What a patch can and cannot change

| Can | Cannot (ship a full release) |
|---|---|
| Any Kotlin/Java code outside the loader classes below — UI, ViewModels, the Hilt graph, workers, agent-core engine code, library code | The loader classes (`HermesTinkerApplication`, `com.tencent.tinker.loader.**`) |
| Resources (strings, layouts, drawables), with stable resource ids | `AndroidManifest.xml`: new activities/services/receivers/providers, permissions, versionCode |
| `libai-chat.so` and other `System.loadLibrary` libraries | llama.cpp / ggml libraries (see risks) |
| | Anything a patch built against another base; the Room schema is code, but a migration still needs care |

## Trust model

A patch is executable code with all of Jeeves' permissions, so the rule is narrow:

> **Dex/native code is loaded only from Tinker patches that pass the checks below. Code
> produced on the device, by a model, or by a bot is never loaded.** Patches are produced only by
> the PC build pipeline from reviewed, merged code, and signed there with the release key.

The checks, all of which must pass:

1. **Signature (Tinker).** Tinker's `ShareSecurityCheck` verifies the patch's JAR signature on its
   `*_meta.txt` entries against the MD5 of the installed app's signing certificate, and the meta
   files carry the MD5 of every dex/so/resource file. This runs when the patch is installed *and*
   on every load at start-up.
2. **Signature (Jeeves, stricter).** `data/hotfix/PatchGate` + `PatchSignatureVerifier` require
   **every** non-`META-INF` entry to verify under the JAR signature and every signer
   certificate's **SHA-256** to be one of the installed package's current signing certificates
   (`PackageManager.GET_SIGNING_CERTIFICATES`, `apkContentsSigners`). For release builds that is
   the release key `99255c31…`; the PC scripts also refuse to write a patch whose signer is not.
3. **Base build (TINKER_ID).** The manifest's `baseTinkerId`, the patch's own
   `assets/package_meta.txt` `TINKER_ID`, and the installed manifest's `TINKER_ID` must be
   identical. Tinker re-checks the last two itself at install and at every load.
4. **Published digest.** The downloaded file's exact size and SHA-256 must match
   `jeeves-patch.json` from the same GitHub release.
5. **Signed patch version.** The manifest is not signed, so its `patchVersion` must equal the
   `HERMES_PATCH_VERSION` that `tinker_config.xml` writes into the patch's signed
   `assets/package_meta.txt`. An older signed patch cannot be replayed under a higher number, and
   a removed or rolled-back fix cannot come back under a new one.
6. **One door.** `tinker/HermesPatchListener` is Tinker's only patch listener. It admits only a
   file that belongs to a verified record (`data/hotfix/PatchAdmission`): the OTA flow's staged
   download (path and MD5), or Tinker's own copy of the staged/applied patch inside its private
   `tinker` directory, which Tinker re-runs to rebuild compiled code after the system discarded it
   (e.g. an Android system update). Either way it re-runs `PatchGate` with the recorded SHA-256
   and size before Tinker's own checks. Nothing else in the app calls into Tinker with a path.

The signature is the trust anchor. The SHA-256 and TINKER_ID checks are integrity and
compatibility checks: someone who could edit the GitHub release could also change the JSON,
but still could not produce a patch this app accepts without the release key — the same
guarantee that protects a full APK update. Everything happens in app-private storage.

The user approves every step: nothing is downloaded, applied or restarted without a tap.

## Runtime architecture (Hilt + Tinker)

Tinker installs a patch in `Application.attachBaseContext` by giving the process a **new class
loader** (a `DelegateLastClassLoader` over the patched dex). Classes loaded before that — the
Application and whatever it references — stay on the original class loader forever and can never
be patched ("loader classes"); worse, a class resolved from both loaders exists twice, and a cast
between the two copies crashes.

That rules out making the `@HiltAndroidApp` class the manifest Application (with or without the
intermediate "B extends TinkerApplication" class from Tencent/tinker#1474): Hilt would build the
whole singleton component on the old loader, every injected class would be unpatchable, and
patched activities would receive old-loader objects. So:

| Class | Loader? | Role |
|---|---|---|
| `tinker/loader/HermesTinkerApplication` (Java) | **yes** | Manifest `android:name`. Extends `TinkerApplication` (`TINKER_ENABLE_ALL`, `DelegateLastClassLoader`), implements Hilt's `GeneratedComponentManager` and forwards it. Nothing else. |
| `dagger.hilt.internal.GeneratedComponentManager` | **yes** | The one interface Hilt's generated activities/services/receivers/entry points check the Application for. Listed as a loader class so both loaders share it: tinker-patch-lib strips loader classes from every patched dex (`removeLoaderForAllDex`), so the patched loader falls back to the original copy. |
| `com.tencent.tinker.loader.**`, `com.tencent.tinker.anno.**` | **yes** | Tinker's loader. |
| `tinker/HermesApplicationLike` | no | Tinker's delegate, created **through the patched loader**. Installs the Hilt component manager (built lazily), installs Tinker, runs the start-up. |
| `tinker/HermesComponentFactory` | no | Builds `DaggerHermesApp_HiltComponents_SingletonC` exactly as `Hilt_HermesApp` would (by name: Hilt generates the root after the app compiles). |
| `HermesApp` | no | `@HiltAndroidApp` **code-generation root only**; never instantiated, not in the manifest. |
| `HermesAppStartup` | no | What `HermesApp.onCreate` used to do, unchanged, members-injected through an entry point. |

Consequences:

- The whole Dagger graph, every activity, worker, service and receiver is created from patched
  classes. `@ApplicationContext` / `Application` bindings are the shell instance (the real
  Application), so nothing observable changes for app code.
- WorkManager can no longer be configured through `Configuration.Provider` on the Application
  (that would drag `androidx.work` into the loader set), so `HermesAppStartup.start` calls
  `WorkManager.initialize(app, config)` with the Hilt worker factory (taken from the entry point)
  right after a staged restore and **before** members injection — Jeeves injects its
  `AgentFeature` set eagerly, so nothing in that graph may reach WorkManager uninitialized. The
  manifest already removes WorkManager's default initializer. Butler's alarm receiver/service and
  Jotter's sync work run in the main process after this start-up, as before.
- `tinker-patch-lib` enforces the rules at build time: a loader class that refers to a
  non-loader class, or a loader class that differs between base and fix, fails patch generation
  (`ignoreWarning=false`). `TinkerWiringTest` mirrors the first rule on the source, and CI builds
  a real patch (below).
- Tinker's `:patch` process runs the delegate but skips `HermesAppStartup`.

### Failure handling and rollback

- **Tinker safe mode:** a start that dies before the delegate attaches is counted; after
  `TINKER_SAFE_MODE_MAX_COUNT` (3) the patch is deleted.
- **Jeeves crash guard** (`tinker/PatchCrashGuard`, `CrashLoopPolicy`): with a patch loaded, three
  crashes in a row within 10 s of start remove it, record "Fix #n was removed after Jeeves crashed
  3 times right after start", and block that patch version from being offered again. Surviving
  10 s resets the count.
- **Load exceptions:** Tinker's `DefaultLoadReporter` behaviour is kept: a dex/resource load
  exception disables Tinker for this base (the app runs as installed; Settings says so) until the
  next full update.
- **Remove patch** (Settings → About → Updates → Hot-fixes) cleans the patch and blocks its version;
  it takes effect on restart.
- Tinker's `DefaultTinkerResultService` kills the app after a successful install. Jeeves uses
  `HermesPatchResultService`, which never does; the UI asks the user to restart.

State shared between the main and `:patch` processes lives in `files/hotfix/state.json`
(`HotfixStateStore`, file-locked, atomic replace).

## Delivery through the OTA channel

A GitHub release may carry, next to (or instead of) the APK:

- `jeeves-patch-<baseTinkerId>-<n>.apk` — the signed patch;
- `jeeves-patch.json` — its manifest:

```json
{
  "schema": 1,
  "baseTinkerId": "jeeves-110-1a2b3c4d5e6f",
  "baseVersionName": "1.1.3",
  "newTinkerId": "jeeves-110-9f8e7d6c5b4a",
  "patchVersion": 1,
  "asset": "jeeves-patch-jeeves-110-1a2b3c4d5e6f-1.apk",
  "sha256": "<64 lowercase hex>",
  "size": 482113,
  "notes": "Fixes the calendar tool crash",
  "minRestartPrompt": true
}
```

`minRestartPrompt`: `true` asks the user to restart as soon as the fix is prepared (a filled
"Restart now" button); `false` only shows that it applies on the next start, with a quiet
"Restart now" text button (`restartPromptWanted` in `ui/settings/HotfixSection.kt`). Either way
nothing restarts by itself.

Patches are attached to **the base's own release** (`v<versionName>`); the checker also looks at
the newest release. `decideOta` (pure, unit-tested) picks:

1. the highest `patchVersion` whose `baseTinkerId` equals the installed TINKER_ID, that is newer
   than what is applied or waiting, not blocked (rolled back / removed), with its asset present
   and sized as declared → **Apply fix (restart required)**, plus "Install full update X instead"
   when a newer full release also exists;
2. else a newer full release → **Download & install** as before;
3. else nothing.

Patch assets are never mistaken for the full APK. The daily `OtaUpdateWorker` only notifies.

## PC pipeline (`tools/tinker`)

Prerequisites (the release PC): JBR 21 (`JAVA_HOME`), Android SDK (`ANDROID_HOME`, for
`apksigner`), `hermes.local.properties` + `hermes-release.jks` as for any release (never moved or
regenerated), `gh` authenticated for publishing. The scripts build the patch CLI themselves
(`./gradlew -p tools/tinker/patch-cli installDist`; Maven Central only).

The Tinker Gradle plugin is **not** used: it needs `applicationVariants` and the Transform API,
both removed in AGP 8/9. `app/build.gradle.kts` does its parts by hand:

| What | How |
|---|---|
| `TINKER_ID` | Manifest meta-data + `BuildConfig.TINKER_ID` = `jeeves-<versionCode>-<git sha12>`; `-Pjeeves.tinkerId=` overrides. |
| Resource-id table | `archive-base` reads it from the base APK (`aapt2 dump resources`, needs `ANDROID_HOME`) into `<archive>/stable-ids.txt`; `build-patch` refuses a fix build in which any base resource id moved. (An aapt2 `--emit-ids` side output was tried first; it is an undeclared task output and CI showed it is not reliably written.) |
| Patch build mode | `-Pjeeves.tinker.base=<archived base>`: versionCode/versionName pinned to the base's, aapt2 `--stable-ids <base>/stable-ids.txt`, R8 `-applymapping <base>/mapping.txt` (release). |

### 1. Every release: archive the base (mandatory)

A patch can only target a base whose artifacts were archived **from the exact build that was
published**. Build the release this way (it is the normal signed `assembleRelease`, plus the
archive), then publish `base.apk` as usual:

```powershell
# Windows, repo root, clean tree at the release commit
.\tools\tinker\jeeves-tinker.ps1 archive-base
# → tinker-archive\jeeves-110-1a2b3c4d5e6f\ {base.apk, mapping.txt, stable-ids.txt, R.txt, tinker-base.properties, SHA256SUMS}
gh release create v1.1.3 app\build\outputs\apk\release\app-release.apk --title "Jeeves v1.1.3" --latest
```

```bash
tools/tinker/jeeves-tinker.sh archive-base        # Linux/macOS equivalent
```

The script refuses a dirty tree (the git sha is part of the TINKER_ID), an unsigned APK, a signer
other than `99255c31…`, a missing mapping or id table, and overwriting an archived base. Keep
`tinker-archive/` (gitignored; `JEEVES_TINKER_ARCHIVE` moves it) backed up: without it no patch can
ever target that release.

### 2. After the fix is merged: build the patch

On the commit to ship (the base commit plus the merged fix — typically a branch from the release
tag with the fix cherry-picked, or `master` if nothing else changed since):

```powershell
.\tools\tinker\jeeves-tinker.ps1 build-patch -Base tinker-archive\jeeves-110-1a2b3c4d5e6f -PatchVersion 1 `
    -Notes "Fixes the calendar tool crash"
```

It builds `assembleRelease -Pjeeves.tinker.base=…`, checks the fix has the base's
versionCode/versionName/package and a different TINKER_ID, refuses llama.cpp/ggml library changes,
runs tinker-patch-lib with `tools/tinker/tinker_config.xml`, signs the patch with the release key
(`jarsigner -digestalg SHA-256`, passwords via environment variables, never on the command
line), verifies the signer, and writes `patches/1/jeeves-patch-<base>-1.apk` and
`patches/1/jeeves-patch.json`.

Rules: `patchVersion` starts at 1 and increases per base; every patch is diffed against the
**base**, never against a previous patch (a new patch replaces the old one on the phone).

### 3. Publish

```powershell
.\tools\tinker\jeeves-tinker.ps1 publish -PatchDir tinker-archive\jeeves-110-1a2b3c4d5e6f\patches\1
```

Uploads both files to release `v1.1.3` with `gh` after re-checking the SHA-256 and that the
release does not already carry an equal or newer patch; asks for confirmation (`-Yes` skips).
Phones on that build see the fix at their next check (daily, or Settings → Check for updates).

### CI

`ci.yml` has an unsigned **Tinker patch smoke check**: it archives the debug build as a base,
builds a second debug APK against it with a different TINKER_ID, and runs the same
`build-patch` with `--unsigned`. That exercises the Gradle gating, stable ids, the patch CLI and
tinker-patch-lib's loader-class checks on every PR. It holds no key and publishes nothing.

## Feature evolution

`APP_CHANGE` proposals still go through `RepairReporter` → issue → draft PR, reviewed and merged by
a human; nothing merges automatically. The issue body now asks for delivery as a hot-fix patch.
Once merged, the maintainer runs steps 2–3 against the current release base, and the fix reaches
phones without a reinstall. The Feature evolution screen says so on filed app changes. Bots never
build or sign patches.

## R8 and loader classes (release builds)

Tinker requires the loader classes to be identical in base and fix and to refer only to each other
and the framework, and checks that on the dex bytes. R8 output cannot satisfy that on its own:

- R8 pulls repeated code (string building, log messages) into synthetic helper classes
  (`X$$ExternalSyntheticOutlineN`, `$$ExternalSyntheticLambdaN`, `EnumUnboxingSharedUtility`) and
  renames and regroups them on every build, so the same loader class calls a differently named helper
  in the fix than in the base. `-applymapping` cannot pin them: they are not the same original class.
  tinker-patch-lib then refuses the patch ("some loader class has been changed in new primary dex").
- Worse, R8 merges unrelated helpers into one class, and such a class refers to app classes. A loader
  class runs before the patch loads, in the original class loader, so calling one makes that loader
  load (or verify against) its own copies of those app classes. When the fix then starts, the patched
  copies clash with them. Seen on a device (Hermes 1.1.4, same code and R8 setup as Jeeves): an
  `AbstractMethodError` in kotlinx.coroutines at start, three crashes, and the crash guard removed the
  patch ("Fix #1 was removed after Hermes crashed 3 times right after start"); Hermes then ran the
  installed version with all its data. That is also the rollback test on a release build.

So `jeeves-tinker` runs its own check on release builds (`tools/tinker/patch-cli`, `LoaderClassCheck`,
`ManifestCheck`, unit-tested), given both R8 mappings and `dexdump` from the build tools. It applies
Tinker's two rules with one allowance, a call into an R8 helper counts as the same call whatever the
helper is called, and only when every helper the loader classes call is self-contained (refers to the
framework and other such helpers only). It also compares the whole manifest, and only then lets
tinker-patch-lib run with `ignoreWarning` (that flag also relaxes Tinker's manifest and resource
checks, hence the manifest comparison; resource ids are pinned by the stable-ids table).

**A release whose loader classes call a helper that refers to app classes cannot be patched, and the
check says so.** Run the patch CLI's `check` command on a fix build against the archived base to find
out before publishing; to make a release patchable, its R8 output must not make loader classes call
such helpers.

## Known risks and limits

- **Android 16 / target 36 hidden APIs.** Tinker has no hidden-API bypass. It swaps the class
  loader through `LoadedApk.mClassLoader`, `ContextImpl.mClassLoader`, `Resources.mClassLoader`,
  and patches resources through `AssetManager`/`ResourcesManager` internals. These are on the
  "unsupported" list today; if a future Android blocks one for target 36, loading fails, Tinker
  reports a load failure, disables itself for that base and Jeeves runs unpatched (a partial
  class-loader swap could still crash the start — the safe mode and crash guard then remove the
  patch). Resource patching is the most exposed part: prefer code-only fixes. A string-resource
  patch (`resources.arsc` plus `res_meta.txt`, 5 KB) was verified on an S24 Ultra (Android 16) on both
  published 1.1.5 releases: the changed title showed after the restart and went back after removal. Layouts,
  drawables and other Android versions are untested; test every new Android version with a trivial
  patch before relying on it.
- **Loader classes are not patchable** (table above), and neither is anything that changes the
  manifest. `DelegateLastClassLoader` means library classes are patchable too.
- **R8 mapping / resource-id drift.** `-applymapping` is advisory for R8 in full mode (it may still
  rename or merge differently), which only makes the dex diff bigger; persisted class names
  (WorkManager rows) are kept by keep rules either way. Stable ids keep manifest-referenced and
  already-posted resource ids valid; resource shrinking can still drop a resource the fix starts to
  use, which then comes in the resource patch. Never build a patch from a base that was not
  archived — without its mapping and id table the diff is meaningless.
- **Native libraries and patch size.** llama.cpp's ggml backends are `dlopen()`ed from the
  installed `nativeLibraryDir`, which Tinker does not patch, so patched `libllama`/`libggml` next to
  unpatched backends could mix ABIs: the scripts refuse those changes. If the guard trips without a
  llama.cpp change, the native build is not reproducible on that machine — ship a full release.
  Jeeves also packages `libgojni.so` (the gomobile tsnet bridge) and ONNX Runtime (Butler's TTS);
  the scripts do not refuse changes to those, but treat any native change as a full release
  unless it has been tried on a device.
  Tinker bsdiffs libraries; dex patches are usually tens to hundreds of KB, resources more.
- **Start-up cost.** A loaded patch runs from Tinker's own optimized dex; first start after
  applying includes dex2oat in the `:patch` process.
- **Hilt internals.** `HermesComponentFactory` relies on Hilt's generated root name and
  `ApplicationContextModule`; `HermesComponentFactoryTest` fails if a Hilt upgrade changes them.
- **Google Play policy.** Play forbids apps from downloading executable code outside Play.
  Jeeves is sideloaded and updated through its own signed OTA channel, so this does not apply;
  it would if Jeeves were ever published on Play.
- **Tinker maintenance.** Tinker 1.9.15.x is the last line; Android 14 read-only-dex and
  Android 15 resource fixes are in it, nothing newer is guaranteed.

## Ported from Hermes

This is Hermes' hot-fix pipeline (Hermes-Agent-Android PR #20), kept code-identical where possible
so future changes sync cleanly. What differs in Jeeves, and why:

| Hermes | Jeeves | Why |
|---|---|---|
| `hermes.tinker.base`, `hermes.tinkerId` | `jeeves.tinker.base`, `jeeves.tinkerId` | Jeeves' Gradle properties use the `jeeves.` prefix (`jeeves.versionCode/versionName/updateRepo`). |
| TINKER_ID `hermes-<versionCode>-<sha>` | `jeeves-<versionCode>-<sha>` | Distinct bases per app; archives never collide. |
| `hermes-patch.json`, `hermes-patch-<id>-<n>.apk` | `jeeves-patch.json`, `jeeves-patch-<id>-<n>.apk` (`PatchManifest.ASSET_PREFIX`) | Release assets on `l3ad3r1/jeeves` carry the app's name. |
| `tools/tinker/hermes-tinker.{sh,ps1}`, `HERMES_TINKER_ARCHIVE` | `tools/tinker/jeeves-tinker.{sh,ps1}`, `JEEVES_TINKER_ARCHIVE` | A separate archive per app. |
| — | `build-patch` also passes `-Pjeeves.versionName=<base>` | `:feature:jotter` reads `jeeves.versionName` into its own `BuildConfig`; pinning it keeps that dex identical to the base. |
| WorkManager initialized first thing in `onCreate` | initialized in `HermesAppStartup.start`, before members injection | The eagerly injected `AgentFeature` set (see above). |
| `HermesAppStartup` = Hermes' `HermesApp.onCreate` | = Jeeves' `HermesApp.onCreate` | Keeps Jeeves' own start-up: alarm re-arm after a restore, note indexing, `AgentFeature.onAppCreate`, `JeevesSettings` warm-up. |

Unchanged: the class names (`HermesTinkerApplication`, `HermesApplicationLike`, …, since the
Kotlin namespace stays `com.hermes.agent` and the Hilt root stays `HermesApp`), `HERMES_PATCH_VERSION`
in `package_meta.txt`, `tools/tinker/patch-cli`, the signing files (`hermes.local.properties`,
`hermes-release.jks`) and the release signer `99255c31…`, which Jeeves shares with Hermes.

## Verification status

- Unit tests (JVM): `PatchManifestTest` (parsing/validation, TINKER_ID matching),
  `PatchGateTest` (SHA-256, size, TINKER_ID, signed/unsigned/foreign/tampered/partially-signed
  fixtures), `OtaDecisionTest` (patch vs full APK vs nothing), `CrashLoopPolicyTest` (crash guard,
  state store), `TinkerWiringTest` (manifest, loader-class rule, config/proguard agreement, Gradle
  gating), `HermesComponentFactoryTest`.
- CI: compile, debug APK, unit tests, and the unsigned patch smoke check (ci.yml; also runnable
  by hand through `workflow_dispatch`).
- **Not verified:** loading a patch on a device (no device was available), resource patching on
  Android 15/16, the release (R8) path end to end, and the PowerShell script on Windows (parsed,
  not run). On Hermes' release build a signed patch was offered, loaded and rolled back
  by the crash guard on a device (see "R8 and loader classes"). Jeeves 1.1.5 on a release build: a
  signed patch was offered, downloaded, prepared, loaded after the restart (the Save bar label changed),
  removed, and not offered again after removal. A patch that throws in `MainActivity.onCreate` crashed 3 times
  right after start and was then rolled back by the crash guard ("Fix #2 was removed after Jeeves crashed 3
  times right after start"); the next start ran normally and the fix was not offered again. Note for test
  patches: a crash that makes the rest of a method unreachable lets R8 shrink the dex, which changes the
  loader classes and the patch tool correctly refuses it; use a crash R8 cannot fold (a runtime condition).
  Before a real fix, dry-run on the release you are about to ship:
  archive its base, build a trivial patch, apply it, confirm it starts cleanly.

## R8 and release builds (1.1.4)

A release patch used to crash at start (`AbstractMethodError`): R8 renames members per build and merges its
synthetic helper classes, so patched loader classes clashed with base copies. Jeeves releases are therefore
built with `-dontobfuscate` (`app/proguard-rules.pro`) and without R8 horizontal class merging
(`gradle.properties`), and patch builds skip `-applymapping` when not obfuscating. Patches are then a few KB.
Costs about 6% APK size. `jeeves-tinker` also refuses a patch whose loader classes or manifest differ from the
base (R8-aware checks). Releases before 1.1.4 cannot be patched; 1.1.4 is the first that can.
The hot-fix block list is keyed by base TINKER_ID, so a removed patch no longer hides the next release's #1.
Details and the device test history: the Hermes repo's `docs/TINKER-HOTFIX.md`.

### Update channel (Jeeves)

The Jeeves source repo is private and the app checks for updates without credentials, so releases from
1.1.5 are published to the public repo `l3ad3r1/Jeeves-releases` (`jeeves.updateRepo` in
`gradle.properties`). Publish patches there by setting `GH_REPO=l3ad3r1/Jeeves-releases` before
`jeeves-tinker publish`. Jeeves 1.1.4 and earlier look at the private repo and can never receive an
update or patch: install 1.1.5 by hand once.
