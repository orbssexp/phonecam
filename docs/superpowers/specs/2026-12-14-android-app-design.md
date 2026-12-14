# PhoneCam for Android: design

Date: 2026-12-14. Status: draft for review.

## Goal

A native Android app that does what the iPhone app does: the phone's camera becomes the PC webcam "PhoneCam". Quality comes first (hardware H.264, up to 1080p at 60 fps where the phone supports it). A person with no technical background must be able to install it from the README, connect over Wi-Fi or over a USB cable, and learn about new versions from inside the app.

## Non-goals (v1)

- PWA or browser sender for Android (rejected by the owner: quality first).
- Google Play distribution (the `.apk` on GitHub Releases is enough; Play can come later).
- 4K. The protocol allows it, but encoder and camera support vary too much across phones. Ship 1080p first, revisit later.
- Audio, front-camera special handling, ADB-based USB.

## Key decision: speak the existing "native v1" protocol

The iPhone app is a TCP server that the PC finds and connects to. Android implements the same sender side, so the desktop app treats it like an iPhone and the core transport stays unchanged. Reference implementations: `apps/ios/PhoneCam/Wire.swift`, `NativeServer.swift`, `AppModel.swift`, `Encoder.swift`, and `crates/phonecam-transport/src/native.rs`, `crates/phonecam-core/src/native_auth.rs`.

### Protocol summary (verified against the code on 2026-12-14)

- **Discovery:** mDNS service `_phonecam._tcp`, instance name = device name. TXT: `v=1`, `name=<device name>`, `id=<first 16 hex chars of SHA-256("phonecam-id-v1" || k)>`. Port: 47810 preferred; fall back to an ephemeral port after repeated bind failures.
- **Pairing:** the PC's QR code encodes `<page_url>#room=<id>&relay=<url>&k=<64 hex>`. Native mode only uses `k` (32 raw bytes). Store `k` in encrypted storage. Never log `k`.
- **Framing:** `u32 BE length` (covers type + payload) | `u8 type` | payload. Type `0x01` = control (UTF-8 JSON), `0x03` = video access unit. Unknown types are skipped. Max frame 8 MiB.
- **Handshake (5 s timeout):**
  1. PC sends `{"t":"hello","v":1,"nonce":"<32 hex>"}`.
  2. Phone replies `{"t":"auth","nonce":"<32 hex>","proof":HMAC-SHA256(k, "phonecam-native-v1|phone|" + pcNonce + phNonce)}` (hex).
  3. PC sends `{"t":"auth_ok","proof":HMAC-SHA256(k, "phonecam-native-v1|desktop|" + phNonce + pcNonce)}`. The phone verifies it in constant time.
  4. Phone sends `caps` and then a keyframe. A newly authenticated desktop replaces the previous one. At most 4 unauthenticated connections are kept.
- **Video AU (type 0x03):** `u64 BE pts_us` | `u8 flags` (bit0 = keyframe) | `u8 rot` (0..3, ×90° clockwise to be upright) | H.264 Annex-B. Keyframes carry SPS+PPS before the IDR. No B-frames, IDR every 2 s. Drop delta frames until a keyframe after auth or after backpressure.
- **Control JSON (`"type"`, snake_case):** `caps` (lenses, current, zoom_min/max, torch, rotation, width/height/fps), `set` (profile, zoom, torch, lens), `ping`/`pong` (pong carries battery, charging), `keyframe`, `paused{reason}`, `resumed`.
- **Profiles the PC can request:** `economy` 720p30, `balanced` 1080p30, `quality` 4K30, `smooth`/`fps60` 1080p60. On Android, `quality` is clamped to the best the phone offers and `caps` reports the real width/height/fps.
- **Timings:** PC pings every 2 s and drops the link after 10 s of silence. The phone closes a peer after 6 s without receiving anything. Phone-side backpressure: backlog limit `max(bitrate/8/5, 600 KB)`; drop deltas over the limit, ask for a keyframe after recovery. Capture watchdog restarts capture if frames stall for more than 2.5 s.

## Architecture (new directory `apps/android`)

Kotlin, minSdk 26 (Android 8.0), Gradle, package `com.orbssexp.phonecam`. Small units with one job each:

| Unit | Responsibility | Replaces on iOS |
|---|---|---|
| `Wire` | framing, JSON messages, HMAC, `id` derivation. Pure Kotlin, no Android imports, fully unit-testable | `Wire.swift` |
| `NativeServer` | `ServerSocket`, accepts peers, handshake, active-peer replacement, writer thread that tracks the unsent backlog, watchdogs, NSD registration | `NativeServer.swift` |
| `Encoder` | `MediaCodec` `video/avc`, Surface input, no B-frames, bitrate/IDR settings per profile, SPS/PPS prepended to IDR | `Encoder.swift` |
| `CameraController` | Camera2: lens list and switching, zoom, torch, target FPS range chosen from `CameraCharacteristics`, rotation hint from the sensor and device orientation | `Camera.swift` |
| `StreamService` | foreground service (type camera) with a wake lock so streaming survives the screen turning off; pause/resume reasons | lifecycle code in `AppModel` |
| `PairingStore` | `k` in EncryptedSharedPreferences / Keystore | Keychain |
| `QrScanner` | ZXing embedded (works without Google Play services) | `Scanner.swift` |
| `UpdateChecker` | see below | new (also a gap on iOS) |
| `LogBuffer` | rolling log file, secrets redacted, share button | `DebugLog.swift` |
| UI | Jetpack Compose: pair screen, status screen (connected / source / lens / battery), log sheet. Same dark look and IBM Plex Mono as the other apps; the lens icon as the adaptive launcher icon | `PhoneCamApp.swift` |

The phone UI stays minimal. Camera controls live on the PC, as on iOS.

## USB cable: USB tethering

The user turns on "USB tethering" in Android settings and the cable becomes a small network between phone and PC. The app needs no extra code for the cable itself, but there are two things to handle:

1. **Discovery may not work on the tethering interface.** Android's NSD often does not advertise on the tethering network. The desktop therefore gets a fallback: when mDNS finds nothing, also try port 47810 on the default gateway of each network adapter (with USB tethering the phone is the gateway, typically `192.168.42.129`). This is a small change in `crates/phonecam-transport/src/native.rs` and must be tested without a phone using a fake listener.
2. **The "USB" badge** in the PC app only appears for the Apple usbmuxd path. Over tethering the PC will say Wi-Fi/network. Acceptable for v1; refine the label later.

Windows needs the built-in RNDIS or NCM driver for tethering. Most Windows 10/11 installs have it, but this is the main hardware risk and the tester must confirm it (see Testing).

## Update check (requirement from the owner)

On app start, and at most once every 6 hours while it is open, `UpdateChecker` calls the GitHub API `releases/latest` for `orbssexp/phonecam`, finds an asset ending in `.apk`, and compares the release version with the installed `versionName`. If newer:

- A banner at the top: "New version available" with an **Update** button.
- **Update** downloads the `.apk` (DownloadManager) and opens Android's installer screen. The user taps Install once. The first time, Android asks to allow installs from this app (`REQUEST_INSTALL_PACKAGES`); the app explains this in plain words before sending the user to that setting.
- If the latest release has no `.apk`, no banner is shown. No errors are surfaced to the user when offline.

Versioning: the Android version number equals the desktop version for each release (lockstep). `versionCode = major*10000 + minor*100 + patch`. This lets one GitHub release carry the setup `.exe`, the `.ipa` and the `.apk`.

## Build and release

- GitHub Actions workflow `.github/workflows/android.yml` on an Ubuntu runner builds a signed release `.apk` and uploads it as an artifact, like the iOS workflow.
- Signing: one release keystore, created once, kept at `%USERPROFILE%\.phonecam\android-release.jks` and as GitHub Actions secrets (base64 keystore, alias, passwords). It must never be committed, and it must never change, because Android only installs updates signed with the same key.
- `scripts/release.ps1` gains an `-Apk` parameter that attaches the file, the same way `-Ipa` works.
- README (pt-BR) gets an Android section: how to install the `.apk` (allow "install unknown apps" for the browser), how to pair, how to turn on USB tethering.

## Testing

No Android device is available to the developer. Strategy:

1. **Unit tests (JVM, no device):** `Wire` framing, HMAC and `id` derivation against test vectors exported from the Rust core (`docs/android/protocol-vectors.json`, generated by a small Rust test so desktop and Android cannot drift). A fake desktop (JVM) speaks the full handshake against `NativeServer`.
2. **Desktop side:** the gateway-probe fallback is tested in Rust with a fake TCP listener.
3. **Remote tester (owner's contact, real phone):** installs the `.apk`, follows `docs/android/TESTING.md`, and reports issues. This covers camera, encoder quality and fps, tethering, battery saving and the update banner. The tester needs the PC app too (Windows).

### Tester kit

- `docs/android/TESTING.md`: written for the tester and for his Claude: install steps, a checklist (pair over Wi-Fi, pair after reboot, lens switch, zoom, torch, 720/1080/60 fps profiles, lock screen, tethering, update banner), and exactly what to attach to a report.
- In-app **Share log** button: exports the rolling log (secrets redacted) through the Android share sheet.
- GitHub issue template `.github/ISSUE_TEMPLATE/android-bug.yml` asking for phone model, Android version, app version, PC app version, steps, and the log.

## Risks

| Risk | Mitigation |
|---|---|
| mDNS not advertised over tethering | desktop gateway-probe fallback (above) |
| Windows lacks the tethering driver | tester confirms; document the manual driver step in README if needed |
| Vendor battery savers (Xiaomi, Samsung, Huawei) kill the service | foreground service with a notification; in-app tip that links to the phone's battery settings; tester checks per brand |
| Phones that cannot do 1080p60 or report odd FPS ranges | choose the best supported range from `CameraCharacteristics`, report real values in `caps`, never promise more than the phone does |
| Encoders emit SPS/PPS only once, not on every keyframe | `Encoder` caches `csd-0/csd-1` and prepends them to every IDR |
| Lost signing key breaks updates | keep the keystore backed up outside the repo |

## Open items for the plan

- Exact Compose screens and copy (pt-BR first, English strings alongside).
- Whether Camera2 "constrained high speed" is ever needed (expected: no, normal 60 fps ranges are enough for 1080p).
- Order of work: `Wire` and tests, then `NativeServer` against a fake desktop, then camera and encoder, then UI, then update check, then CI and release script, then the tester kit.
