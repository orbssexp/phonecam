# PhoneCam for Android: implementation plan

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (or superpowers:executing-plans). Steps use checkbox (`- [ ]`) syntax. This plan is **contracts only**: files, signatures, behavior, tests and commands. The worker writes the code. The orchestrator checks results by build and test output, not by reading every diff line. At most 3 code-writing workers per round, each on its own branch or worktree.

**Goal:** A native Android app (min Android 8.0) that streams the phone camera to the PhoneCam desktop app using the existing "native v1" protocol, with hardware H.264, USB-tethering support, an in-app update banner, and a tester kit.

**Architecture:** Two Gradle modules. `:protocol` is **pure Kotlin/JVM** (wire format, auth, control messages, the peer server with injectable sockets/clock, backpressure, update-check parsing) so everything about the protocol is tested on this PC without a device. `:app` is the Android layer (Camera2, MediaCodec, NSD, foreground service, Compose UI) with thin classes that implement interfaces owned by `:protocol`.

**Tech Stack:** Kotlin, Gradle (Kotlin DSL, version catalog), kotlinx-serialization-json, JUnit 5, Jetpack Compose, Camera2, MediaCodec, NsdManager, ZXing embedded, EncryptedSharedPreferences, DownloadManager.

**Spec:** `docs/superpowers/specs/2026-12-14-android-app-design.md` (protocol summary is verified; do not re-derive it from memory, use `docs/android/protocol-vectors.json` from Plan A Task 1).

**Prerequisite:** Plan A Task 1 (protocol vectors) is merged. Plan A's `PHONECAM_PHONE_ADDR` override (Task 3) is needed for the emulator smoke test in Chunk 3.

## Environment on this PC

- Android SDK: `ANDROID_HOME=C:\Users\gusta\AppData\Local\Android\Sdk` (platform `android-37.0`, build-tools, emulator, platform-tools present). AVD `Medium_Phone` (API 37) exists.
- JDK: only Android Studio's bundled runtime, `C:\Program Files\Android\Android Studio\jbr`. `java` is not on `PATH`: every Gradle command sets `JAVA_HOME` to that folder first (PowerShell: `$env:JAVA_HOME='C:\Program Files\Android\Android Studio\jbr'`).
- No Gradle install: generate the wrapper once by downloading a Gradle distribution zip into a **temp dir** (not the repo), running `gradle wrapper` from `apps/android`, and committing `gradlew`, `gradlew.bat`, `gradle/wrapper/*`. Use the current stable Gradle/AGP/Kotlin that supports compile SDK 36 or 37 and JDK 17+; pin exact versions in `gradle/libs.versions.toml`.
- Emulator camera: use the virtual scene camera. It is good for smoke tests, **not** for judging quality or 60 fps.

## Layout

```
apps/android/
  settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml, gradlew(.bat)
  protocol/            (kotlin jvm)  package com.orbssexp.phonecam.protocol
  app/                 (android app) package com.orbssexp.phonecam
docs/android/TESTING.md, docs/android/protocol-vectors.json
.github/workflows/android.yml, .github/ISSUE_TEMPLATE/android-bug.yml
```

---

## Chunk 1: scaffold and the pure protocol

### Task 1: Gradle scaffold

**Files:** Create everything under `apps/android/` listed above (empty modules that build), `.gitignore` additions (`apps/android/**/build/`, `.gradle/`, `local.properties`, `*.jks`, `*.keystore`).

- [ ] **Step 1:** create the multi-module project; `:app` has applicationId `com.orbssexp.phonecam`, `minSdk 26`, `targetSdk` = compile SDK, `versionName` read from one place (`apps/android/version.properties`, key `version=0.2.3`) and `versionCode = major*10000 + minor*100 + patch`. The release keystore config is read from env vars/Gradle properties and absent builds fall back to the debug key (so a fresh clone builds).
- [ ] **Step 2:** `./gradlew :protocol:test :app:assembleDebug` → BUILD SUCCESSFUL (run in the background, filter output with `tail`).
- [ ] **Step 3: Commit** `android: gradle scaffold`.

### Task 2: `Auth` and `Frames` (pure, vector-tested)

**Files:** Create `protocol/src/main/kotlin/.../Auth.kt`, `Frames.kt`; tests `protocol/src/test/kotlin/.../AuthTest.kt`, `FramesTest.kt`; the Gradle test task copies `docs/android/protocol-vectors.json` into the test resources (no duplicate of the file in the module).

**Contracts:**

```kotlin
object Auth {
    fun serviceId(k: ByteArray): String                                  // 16 lowercase hex chars
    fun newNonce(random: java.security.SecureRandom = SecureRandom()): String   // 32 lowercase hex chars
    fun phoneProof(k: ByteArray, pcNonce: String, phoneNonce: String): String
    fun desktopProof(k: ByteArray, phoneNonce: String, pcNonce: String): String
    fun verifyDesktopProof(k: ByteArray, phoneNonce: String, pcNonce: String, candidate: String): Boolean  // constant time
    fun parsePairingLink(text: String): ByteArray?      // extracts k=<64 hex> from "#...&k=..." or a bare fragment; null if malformed
}

object Frames {
    const val TYPE_CONTROL = 1; const val TYPE_VIDEO = 3; const val MAX_FRAME = 8 * 1024 * 1024
    class Frame(val type: Int, val payload: ByteArray)
    fun encode(type: Int, payload: ByteArray): ByteArray
    fun videoPayload(ptsUs: Long, keyframe: Boolean, rot: Int, annexB: ByteArray): ByteArray
    class Decoder { fun feed(bytes: ByteArray, len: Int); fun next(): Frame? /* null when incomplete; throws ProtocolError on len 0 or > MAX_FRAME */ }
}
class ProtocolError(message: String) : Exception(message)
```

- [ ] **Step 1: Failing tests:** every vector in the JSON (service id, both proofs, all `frame_hex` for hello/auth/auth_ok/video_key/video_delta via `encode`/`videoPayload`); `Decoder` handles a frame split across arbitrary chunk boundaries (property-style loop over split points), two frames in one chunk, rejects length 0 and `MAX_FRAME + 1`; `parsePairingLink` accepts a full link, a bare `k=...`, rejects 63 or 65 hex chars and non-hex; `newNonce` is 32 hex and two calls differ. `./gradlew :protocol:test` → FAIL.
- [ ] **Step 2: Implement** → PASS.
- [ ] **Step 3: Commit** `android(protocol): Auth and Frames against shared vectors`.

### Task 3: `Control` messages

**Files:** Create `protocol/.../Control.kt`, `ControlTest.kt`.

**Contract:** a sealed class with kotlinx-serialization, **snake_case**, tag `"type"` for control messages (the handshake messages use tag `"t"` and live in `Handshake` below). Unknown fields ignored; optional fields omitted when null.

```kotlin
sealed interface Control {
    data class Lens(val id: String, val label: String)
    data class Caps(val lenses: List<Lens>, val current: String, val zoomMin: Float, val zoomMax: Float,
                    val torch: Boolean, val rotation: Int?, val width: Int?, val height: Int?, val fps: Float?) : Control
    data class Set(val profile: String?, val zoom: Float?, val torch: Boolean?, val lens: String?) : Control
    data class Ping(val t: Long) : Control
    data class Pong(val t: Long, val battery: Float?, val charging: Boolean?) : Control
    object Keyframe : Control
    data class Paused(val reason: String) : Control        // "call" | "background" | "locked" | "unknown"
    object Resumed : Control
    companion object { fun parse(json: String): Control?; fun toJson(c: Control): String }   // parse returns null for unknown types
}
object Handshake { /* hello/auth/auth_ok data classes with tag "t", parse + toJson */ }
```

- [ ] **Step 1: Failing tests:** round-trip every type; field names exactly as in the spec protocol section (`zoom_min`, `zoom_max`); `parse` of `{"type":"set","profile":"fps60"}` → `Set(profile="fps60", others null)`; unknown type → null; `Caps` with null optionals omits them; the `hello` JSON from the vectors parses and the `auth` JSON produced equals the vector's `payload_utf8`.
- [ ] **Step 2: Implement** → PASS. **Step 3: Commit** `android(protocol): control and handshake messages`.

### Task 4: `Backpressure` and `Updates` (pure logic)

**Files:** Create `protocol/.../Backpressure.kt`, `Updates.kt` + tests.

**Contracts:**

```kotlin
class Backpressure(private val bitrateBps: Int, private val nowMs: () -> Long) {
    fun limitBytes(): Int                       // max(bitrate/8/5, 600_000)
    fun shouldDrop(isKeyframe: Boolean, backlogBytes: Int): Boolean   // drop deltas over the limit until backlog < limit/4; keyframes dropped only if backlog > limit
    fun needsKeyframeRequest(): Boolean         // true once, right after recovering from a drop
    fun captureStride(): Int                    // 1 → 2 → 3 on drops; back down one step after 8 s without drops
}
object Updates {
    class Release(val version: String, val apkUrl: String, val notes: String)
    fun parseLatest(githubReleaseJson: String): Release?   // tag "v0.2.3" → version "0.2.3"; picks the first asset whose name ends with ".apk"; null if none
    fun isNewer(installed: String, latest: String): Boolean // numeric X.Y.Z compare; malformed → false
    fun shouldCheck(lastCheckMs: Long, nowMs: Long): Boolean // at most every 6 h
}
```

- [ ] **Step 1: Failing tests:** backpressure limit math (5 Mbps → 600 KB floor, 30 Mbps → 750 000), drop/recover sequence with a fake clock, stride escalation and recovery after 8 s; `parseLatest` with a real-shaped GitHub JSON (use a fixture with setup exe, `.sig`, `latest.json`, `.ipa`, `.apk` assets), without an apk, with a malformed tag; `isNewer("0.2.2","0.2.10")` true, `("0.2.3","0.2.3")` false, `("0.3.0","0.2.9")` false, garbage false; `shouldCheck` boundaries.
- [ ] **Step 2: Implement** → PASS. **Step 3: Commit** `android(protocol): backpressure and update-check logic`.

---

## Chunk 2: the peer server (still no device)

### Task 5: `PeerServer`

**Files:** Create `protocol/.../PeerServer.kt`, `Interfaces.kt`; tests `PeerServerTest.kt` with a `FakeDesktop` helper in the test sources.

**Contracts:**

```kotlin
interface Advertiser { fun start(name: String, port: Int, serviceId: String); fun stop() }   // `:app` implements it with NsdManager
interface PeerEvents {
    fun onSet(set: Control.Set)
    fun onKeyframeRequested()
    fun onDesktopConnected(authenticated: Boolean)
}
class PeerServer(
    secret: ByteArray, deviceName: String, preferredPort: Int = 47810,
    advertiser: Advertiser, events: PeerEvents, log: (String) -> Unit,
    statusProvider: () -> Pair<Float?, Boolean?>,   // battery 0..1 and charging, for `pong`
    clock: () -> Long = System::currentTimeMillis,
    handshakeTimeoutMs: Long = 5_000, rxWatchdogMs: Long = 6_000, maxPendingPeers: Int = 4
) {
    fun start()                       // binds preferredPort; after 2 failed binds uses port 0; advertises with the real port
    fun stop()
    val port: Int
    fun sendControl(c: Control)       // to the active desktop, no-op if none
    fun sendVideo(ptsUs: Long, keyframe: Boolean, rot: Int, annexB: ByteArray)   // applies Backpressure; drops deltas until a keyframe after (re)auth
    fun backlogBytes(): Int
    var bitrateBps: Int               // settable, feeds Backpressure
}
```

Behavior (all from the spec's protocol section): the **desktop** opens the conversation, so the phone waits for `hello`, replies `auth`, then verifies `auth_ok`; handshake timeout 5 s closes the socket; invalid JSON/version/nonce (empty or >128 chars)/proof closes it; at most 4 unauthenticated peers (evict oldest); a newly authenticated desktop **replaces** the previous active one (old socket closed); a dedicated writer thread per active peer tracks unsent bytes for `backlogBytes()`; no inbound frame for 6 s closes the active peer; `ping` is answered with `pong` (battery fields supplied by a `statusProvider` lambda); `{"type":"keyframe"}` calls `events.onKeyframeRequested()`; `set` calls `events.onSet`; on auth the server emits `events.onDesktopConnected(true)` so the app can send `caps` and a keyframe.

- [ ] **Step 1: Failing tests** with `FakeDesktop` (plain `java.net.Socket` speaking the protocol using `Auth`/`Frames` and the vectors): `handshake_completes_and_peer_becomes_active`, `wrong_proof_closes_socket`, `silent_peer_is_closed_after_handshake_timeout` (inject a short timeout), `second_authenticated_desktop_replaces_first`, `more_than_four_pending_peers_evicts_the_oldest`, `ping_gets_pong_with_same_t`, `keyframe_request_reaches_events`, `set_reaches_events_with_fields`, `video_frames_arrive_with_pts_flags_rot_and_annexb_intact`, `deltas_are_dropped_until_first_keyframe_after_auth`, `slow_reader_triggers_backpressure_drop_then_keyframe_request`, `rx_watchdog_closes_silent_active_peer`, `falls_back_to_ephemeral_port_when_preferred_is_taken` (bind a dummy socket on a free port first and pass it as `preferredPort`), `advertiser_receives_name_port_and_service_id`. Run `./gradlew :protocol:test --tests '*PeerServerTest*'` → FAIL.
- [ ] **Step 2: Implement** → PASS (all of `:protocol:test` green).
- [ ] **Step 3: Commit** `android(protocol): PeerServer with fake-desktop tests`.

---

## Chunk 3: the Android layer

### Task 6: Pairing, logging, advertiser

**Files:** Create under `app/src/main/kotlin/com/orbssexp/phonecam/`: `PairingStore.kt`, `LogBuffer.kt`, `NsdAdvertiser.kt`.

**Contracts:**
- `PairingStore(context)`: `fun save(k: ByteArray)`, `fun load(): ByteArray?`, `fun clear()`; EncryptedSharedPreferences. **Never log or display `k`.**
- `LogBuffer`: `fun log(line: String)` (timestamped, appended to `filesDir/logs/phonecam.log`, rotated at ~1 MB, keeps 2 files); `fun shareIntent(context): Intent` (ACTION_SEND via FileProvider, mime text/plain); `redact(line)` replaces any 64-hex string and any `k=` value with `***` and has a JVM unit test (put the pure `redact` function in `:protocol` so it is testable: `object Redact { fun line(s: String): String }`, tests: 64-hex, `k=` in a URL, normal lines unchanged).
- `NsdAdvertiser(context) : Advertiser`: registers `_phonecam._tcp` with attributes `v=1`, `name=<device name>`, `id=<serviceId>`, service name = device name (fallback "Android"); unregisters on `stop()`; logs registration success/failure; re-registers if NSD reports a failure once.

- [ ] **Step 1:** `Redact` tests first (JVM). **Step 2:** implement the three classes; `./gradlew :app:assembleDebug :protocol:test` green. **Step 3: Commit** `android: pairing store, log buffer with redaction, NSD advertiser`.

### Task 7: Camera and encoder

**Files:** Create `CameraController.kt`, `VideoEncoder.kt`, `Profiles.kt` (pure profile table, JVM-testable → put `Profiles` in `:protocol`).

**Contracts:**
- `Profiles` (in `:protocol`): `data class Profile(name, width, height, fps, bitrateBps)`; table from the spec/iOS: `economy` 1280×720@30 5 Mbps, `balanced` 1920×1080@30 10 Mbps, `quality` 3840×2160@30 30 Mbps, `smooth`/`fps60` 1920×1080@60 16 Mbps. `fun resolve(requested: Profile, supported: List<Size>, fpsRanges: List<IntRange>): Profile` clamps resolution to the largest supported size not above the request and fps to the highest supported not above the request (never promises more than the phone does). Tests: `quality` on a 1080p-max phone → 1080p@30; `fps60` on a phone whose best range is 30 → 30; exact match returns unchanged; empty supported list throws a clear error.
- `VideoEncoder`: `MediaCodec` `video/avc`, Surface input, High profile, CBR-ish at the profile bitrate, no B-frames, IDR interval 2 s, low-latency flags where available; produces Annex-B access units with **SPS+PPS prepended to every IDR** (cache `csd-0`/`csd-1` from `INFO_OUTPUT_FORMAT_CHANGED`/codec-config buffers); callback `(ptsUs: Long, keyframe: Boolean, annexB: ByteArray) -> Unit`; `requestKeyframe()` via `PARAMETER_KEY_REQUEST_SYNC_FRAME`; `setBitrate(bps)` at runtime; watchdog: if no output for 2.5 s, restart and log.
- `CameraController`: Camera2; lists back lenses (wide/ultra-wide/tele) from `CameraCharacteristics` (focal length and logical/physical cameras) with ids and human labels; `open(profile, surface, lensId)`, `setZoom`, `setTorch`, `switchLens`; picks the target FPS range from `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES`; computes `rot` (0..3, ×90° clockwise to be upright) from `SENSOR_ORIENTATION` and the device rotation; exposes `caps(): Control.Caps` with the **real** width/height/fps.
- Unit-test what is pure (`Profiles`, a `rotFrom(sensorOrientation, deviceRotation, lensFacing)` function in `:protocol` with a table test of all 4×4 combinations for a back camera). Hardware classes are checked on the emulator in Task 9 and by the tester.

- [ ] **Step 1:** `Profiles` and `rotFrom` failing tests → implement → PASS (`:protocol:test`). **Step 2:** implement `VideoEncoder` and `CameraController`; `:app:assembleDebug` green. **Step 3: Commit** `android: camera, encoder and profile resolution`.

### Task 8: Foreground service wiring

**Files:** Create `StreamService.kt`, `AppState.kt`; Modify `AndroidManifest.xml`.

**Contract:** `StreamService` (foreground, `foregroundServiceType="camera"`, persistent notification "PhoneCam is streaming" with a Stop action, partial wake lock while streaming) owns `PeerServer`, `CameraController`, `VideoEncoder` and connects them: on `onDesktopConnected(true)` → send `Caps`, request a keyframe; on `onSet` → apply profile (re-resolve + restart encoder/camera with new size/fps/bitrate, then send fresh `Caps` + keyframe), zoom, torch, lens; encoder output → `peerServer.sendVideo(...)`; on screen off/app background keeps streaming (foreground service); on an incoming phone call or camera interruption sends `Paused(reason)` and `Resumed` + `Caps` + keyframe afterwards; low-memory/capture stall → restart pipeline and log. `AppState` (a `StateFlow`) exposes: pairing present, desktop connected, current profile/lens, fps, battery, update banner state. Manifest permissions: `CAMERA`, `INTERNET`, `ACCESS_NETWORK_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CAMERA`, `POST_NOTIFICATIONS` (13+), `REQUEST_INSTALL_PACKAGES`, `WAKE_LOCK`; `uses-feature camera` not required.

- [ ] **Step 1:** implement; `:app:assembleDebug` green. **Step 2: Commit** `android: stream service wiring camera, encoder and server`.

### Task 9: Emulator smoke test against the real desktop (orchestrator-run)

Needs a debug-only entry to pair without scanning (also kept in release as "Paste link"): see Task 10 (`PairScreen`). Order: do Task 10 first if the paste-link UI is not there yet.

- [ ] **Step 1:** start the AVD (`emulator -avd Medium_Phone`, virtual scene camera), install `app-debug.apk` with `adb install -r`, grant camera and notification permissions with `adb shell pm grant`.
- [ ] **Step 2:** `adb forward tcp:47810 tcp:47810`. Start the desktop with `PHONECAM_PHONE_ADDR=127.0.0.1:47810` (from a build of Plan A). Copy the pairing link from the desktop QR (`k`) into the app's paste field.
- [ ] **Step 3:** expect in `%APPDATA%\PhoneCam\phonecam.log`: `[native] live`, `caps: ... 1920x1080` (or what the emulator offers), decoded frames per second, and the app's own log through `LogBuffer`. Record the result in the handoff. This proves protocol, handshake, SPS/PPS handling and decode on the real desktop. **It does not prove camera quality, 60 fps or tethering: those stay with the tester.**

---

## Chunk 4: UI, update banner, branding

### Task 10: Screens

**Files:** Create `MainActivity.kt`, `ui/PairScreen.kt`, `ui/StatusScreen.kt`, `ui/LogSheet.kt`, `ui/UpdateBanner.kt`, `ui/Theme.kt`; assets: IBM Plex Mono (Regular/Medium/SemiBold from the iOS app's `apps/ios/PhoneCam/Fonts/`, OFL license file included), launcher icon from `target`/icon art (adaptive icon: foreground = lens, background = dark tile; derive from `apps/desktop/src-tauri/icons/icon.png`).

**Contracts:**
- `PairScreen`: "Scan the QR code on your PC" with a ZXing scanner (`ScanContract`), a **"Paste link instead"** text field (uses `Auth.parsePairingLink`), clear error text for malformed input, a one-line hint "Open PhoneCam on your PC to see the code". Saves `k` with `PairingStore`, then starts `StreamService`.
- `StatusScreen`: connection (waiting / connected over Wi-Fi), current lens, resolution and fps (from `Caps`), battery, "Unpair", "Share log", a short tip about battery saving linking to the system battery settings. Keeps the screen on while visible (`FLAG_KEEP_SCREEN_ON`).
- Runtime permission flow: camera on first use, notifications on Android 13+, each preceded by one plain sentence explaining why. Denied camera → clear screen with a button to open app settings.
- `UpdateBanner`: bound to `AppState.updateBanner`. See Task 11.
- Strings in pt-BR and English (`values/` and `values-pt/`).

- [ ] **Step 1:** implement; `:app:assembleDebug` green; run Task 9. **Step 2: Commit** `android: pairing, status and log screens`.

### Task 11: In-app update check

**Files:** Create `UpdateChecker.kt` (+ wiring in `AppState`/`MainActivity`).

**Contract:** on app start and at most every 6 h while open (`Updates.shouldCheck`, last check in SharedPreferences), `GET https://api.github.com/repos/orbssexp/phonecam/releases/latest` (User-Agent `PhoneCam-Android/<version>`, 10 s timeout, failures silent and logged); `Updates.parseLatest` + `Updates.isNewer(BuildConfig.VERSION_NAME, ...)` decide whether a banner shows ("New version available" + **Update**). **Update**: if `packageManager.canRequestPackageInstalls()` is false, show one plain sentence then open `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` for this app; when true, download the `.apk` with `DownloadManager` to the app's external files dir, then launch the system installer through `FileProvider` + `ACTION_VIEW` (`application/vnd.android.package-archive`). No banner when the latest release has no `.apk`.

- [ ] **Step 1:** implement (pure logic is already tested in Task 4). **Step 2:** manual check on the emulator against a local fake: temporarily point `UpdateChecker` at a local JSON through a debug-only constant to see the banner, then revert. **Step 3: Commit** `android: in-app update banner`.

---

## Chunk 5: CI, release, docs, tester kit

### Task 12: Signing key and CI

**Files:** Create `.github/workflows/android.yml`; Modify `scripts/release.ps1`, `docs/RELEASING.md`.

**Contract:**
- **Keystore (owner action, guided):** create `%USERPROFILE%\.phonecam\android-release.jks` with `keytool` from the Android Studio JBR (alias `phonecam`, RSA 4096, validity 10000 days); the orchestrator guides the owner to **back it up outside the repo** and to add four GitHub Actions secrets (`ANDROID_KEYSTORE_B64`, `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_PASSWORD`). The worker never prints or commits the key or passwords.
- Workflow: triggers on push to `main` with `paths: apps/android/**, docs/android/**, workflow file` and on `workflow_dispatch`; ubuntu runner, JDK 17, Gradle cache; steps `:protocol:test`, decode keystore from secret, `:app:assembleRelease`, rename to `PhoneCam.apk`, upload artifact `PhoneCam-apk`. On forks/PRs without secrets it builds unsigned/debug and still runs tests.
- `release.ps1`: new optional `-Apk` parameter next to `-Ipa` (validation at the `-Ipa` check near L42, asset append near L110).
- `RELEASING.md`: add the Android steps (bump `apps/android/version.properties` with the other three files; attach `.apk` and `.ipa` to every release).

- [ ] **Step 1:** workflow + script + docs. **Step 2:** `gh workflow run android.yml --ref <branch>`; wait; download artifact; `aapt2 dump badging` (from build-tools) shows the right package, versionName and minSdk 26. **Step 3: Commit** `ci: android workflow, release script -Apk`.

### Task 13: Tester kit and README

**Files:** Create `docs/android/TESTING.md`, `.github/ISSUE_TEMPLATE/android-bug.yml`; Modify `README.md`, `apps/desktop/src/guide.ts` (`ANDROID_AVAILABLE = true`).

**Contracts:**
- `TESTING.md` (English, written for the tester **and for his Claude**): prerequisites (Windows PC with PhoneCam, Android phone, same Wi-Fi), install steps, a numbered checklist with expected result per item (pair over Wi-Fi; pair again after reboot; lens switch; zoom; torch; profiles economy/balanced/quality/fps60 with what to look for; lock the screen 1 min; app in background; call interruption; USB tethering on and reconnect; update banner), how to export the log (Share log) and the desktop log (`%APPDATA%\PhoneCam\phonecam.log`), and the exact fields to put in a report. Includes the `PHONECAM_PHONE_ADDR` note for developers only.
- Issue template fields: phone model, Android version, app version, PC app version, what happened, steps, expected vs actual, log attachment (required).
- README (pt-BR): new "Android" subsection under Passo 2 (download `.apk`, allow installing from the browser, open the app, scan), USB tethering how-to in plain words, and the update banner explanation. Keep the ELI5 tone.
- Flip `ANDROID_AVAILABLE` so the guide's Android tab shows the real steps; the guide tests must still pass.

- [ ] **Step 1:** write docs and flip the flag; `npm test && npm run build` in `apps/desktop` green. **Step 2: Commit** `docs: Android tester kit, README and guide`.

### Task 14: First Android release (0.3.0)

- [ ] **Step 1:** bump all four version files to `0.3.0` (the three desktop ones, `apps/ios/project.yml`, plus `apps/android/version.properties`). **Step 2:** merge to `main`, grouped check (`cargo test --workspace`, clippy, `npm test && npm run build`, `./gradlew :protocol:test`), push, wait for iOS and Android CI, download both artifacts. **Step 3:** `release.ps1 -Version 0.3.0 -Ipa ... -Apk ...`; verify five assets on the release and that the installed desktop offers the update. **Step 4:** send the tester the release link and `docs/android/TESTING.md`. **Step 5:** handoff update.

---

## Done when

`./gradlew :protocol:test` and the Rust/desktop checks are green; the emulator smoke test reaches `live` against the real desktop; release 0.3.0 carries exe, sig, latest.json, ipa and apk; the tester has the link and the guide; every issue he sends arrives with both logs.

## Known limits to tell the owner

Quality, 60 fps, USB tethering behavior and vendor battery savers can only be confirmed on real phones. The emulator proves the protocol, not the camera.
