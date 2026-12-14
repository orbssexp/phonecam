# Desktop guide, protocol vectors and cable fallback: implementation plan (release 0.2.3)

> **For agentic workers:** REQUIRED: Use superpowers:subagent-driven-development (or superpowers:executing-plans). Steps use checkbox (`- [ ]`) syntax. This plan is **contracts only**: files, signatures, behavior, tests and commands. The worker writes the code. The orchestrator checks results by build and test output, not by reading every diff line.

**Goal:** Ship desktop 0.2.3 with (1) an in-app "How to connect" guide for iPhone and Android in pt-BR and English, (2) shared protocol test vectors so Android cannot drift from the desktop, (3) a fallback that finds a phone over USB tethering when mDNS finds nothing, (4) a hidden address override so the Android emulator can be tested against the real desktop.

**Architecture:** Guide text lives in one TypeScript file; the UI is a dialog with two tabs; a `guide_seen` flag is stored in the existing `%APPDATA%\PhoneCam\settings.json`. The transport gets a pure function that turns the PC's network adapters into candidate phone addresses, used only after mDNS discovery times out.

**Tech Stack:** Rust (`phonecam-core`, `phonecam-transport`, Tauri 2 app), React + Tailwind + Radix, Vitest (new, tiny).

**Spec:** `docs/superpowers/specs/2026-12-14-android-app-design.md`

**Rules for every task:** work on branch `fin/guide-fallback` (own worktree if run in parallel with Plan B). `git add` explicit paths only (untracked `docs/research/`, `spike/` exist). Commit after each task. Windows: Bash tool uses POSIX paths. Keep the existing code style and comment density. Never log the pairing secret.

---

## Chunk 1: protocol vectors and the cable fallback (Rust)

### Task 1: Shared protocol vectors

**Files:**
- Create: `docs/android/protocol-vectors.json`
- Modify: `crates/phonecam-transport/src/native.rs` (tests module only), or a new test in `crates/phonecam-transport/tests/` if the framing helpers are reachable there
- Reference: `crates/phonecam-core/src/native_auth.rs` (`fixed_vectors`, L71-76: `k = 0..32`, `PC = "000102030405060708090a0b0c0d0e0f"`, `PH = "f0e1d2c3b4a5968778695a4b3c2d1e0f"`), framing helpers at `native.rs` L65-72

**Contract:** the JSON file is the source of truth for the Android tests and is *checked by a Rust test*, so desktop and Android cannot diverge silently. Shape:

```
{
  "k_hex": "<64 hex>",
  "pc_nonce": "...", "phone_nonce": "...",
  "service_id": "<16 hex>",
  "phone_proof": "<64 hex>", "desktop_proof": "<64 hex>",
  "frames": [
    { "name": "hello",      "type": 1, "payload_utf8": "{\"t\":\"hello\",...}", "frame_hex": "..." },
    { "name": "auth",       "type": 1, "payload_utf8": "...", "frame_hex": "..." },
    { "name": "auth_ok",    "type": 1, "payload_utf8": "...", "frame_hex": "..." },
    { "name": "video_key",  "type": 3, "pts_us": 1234567, "keyframe": true,  "rot": 1, "annexb_hex": "0000000167...", "frame_hex": "..." },
    { "name": "video_delta","type": 3, "pts_us": 1267900, "keyframe": false, "rot": 0, "annexb_hex": "...", "frame_hex": "..." }
  ]
}
```

`frame_hex` is the full wire bytes: `u32 BE len` + `u8 type` + payload (video payload = `u64 BE pts_us`, `u8 flags` bit0 = keyframe, `u8 rot`, Annex-B).

- [ ] **Step 1: Write the failing test** `native_vectors_match_json`: load the JSON (`include_str!` with a relative path from the crate to `docs/android/`), recompute service id, both proofs and every `frame_hex` with the real Rust functions, assert equality. Also assert `phone_proof` verifies with `verify_phone_proof`. Run `cargo test -p phonecam-transport native_vectors` → FAIL (file missing).
- [ ] **Step 2:** Create the JSON with values produced by a one-off `cargo test -- --nocapture` print (do not hand-compute hex). Re-run → PASS.
- [ ] **Step 3: Commit** `test: shared native protocol vectors for the Android port`.

### Task 2: USB-tethering fallback in discovery

**Files:**
- Modify: `crates/phonecam-transport/src/native.rs` (`Worker::discover` L669-711, `order_addrs` L374-389 as a reference, constants near L25-50, `NativeConfig` L154-161)
- Dependency already present: `if-addrs = "0.13"`

**Contract:**

```rust
/// Candidate phone addresses on adapters that look like a USB-tethering / hotspot link.
/// Pure: takes the adapter list so it is testable. IPv4 only.
pub(crate) fn tether_candidates(adapters: &[(Ipv4Addr, Ipv4Addr /*netmask*/)], port: u16) -> Vec<SocketAddr>;
```

Behavior of `tether_candidates`: skip loopback, link-local (169.254/16) and non-private addresses; for each remaining adapter take its /24 network and emit `<net>.1:port` and `<net>.129:port` (Android tethering uses `.129` on USB, `.1` on hotspot) unless that address is the adapter's own; dedupe; stable order. Android's USB tethering default is `192.168.42.129`.

Behavior in `Worker::discover`: unchanged while mDNS finds the paired phone. If the `DISCOVER_FOR` window (4 s) ends with no match, return `tether_candidates(if_addrs::get_if_addrs()...)` instead of an empty list, using `self.phone_port.unwrap_or(47810)`. Connection attempts already use `CONNECT_TIMEOUT` 1500 ms per address and the HMAC handshake authenticates the peer, so a wrong host simply fails. Log once per discovery round: `[native] mDNS found nothing, probing N tethering address(es)` (no secret).

Add an optional `NativeConfig.probe_addrs: Option<Vec<SocketAddr>>` that, when set, replaces the adapter-derived list (test hook only; default `None`; do not expose in the UI).

- [ ] **Step 1: Failing tests** (names fixed): `tether_candidates_emits_dot1_and_dot129`, `tether_candidates_skips_loopback_linklocal_public_and_own_address`, `tether_candidates_dedupes`, and an integration test `discover_falls_back_to_probe_addrs_when_mdns_is_silent` using the existing fake-phone helpers (`phone_handshake`, `phone_accept_and_key`, `closed_addr`): a fake phone listens on `127.0.0.1:<port>`, `probe_addrs = Some([that])`, no mDNS → the worker reaches `live`. Run `cargo test -p phonecam-transport tether` and `... discover_falls_back` → FAIL.
- [ ] **Step 2: Implement** until green. Run `cargo test --workspace` and `cargo clippy --workspace --all-targets -- -D warnings` → both clean.
- [ ] **Step 3: Commit** `transport: probe USB-tethering addresses when mDNS finds nothing`.

### Task 3: Hidden address override for emulator testing

**Files:** Modify `apps/desktop/src-tauri/src/lib.rs` (where `NativeReceiver::start(inner.pairing.secret())` is called, around L138), `crates/phonecam-transport/src/native.rs` (`NativeReceiver::start_with`, `start_at`).

**Contract:** if env var `PHONECAM_PHONE_ADDR` is set to a valid `ip:port`, the desktop calls `NativeReceiver::start_at(addr, secret)` instead of `start(secret)` (skips mDNS and USB). Invalid value: log a warning once and ignore it. Document it in `docs/RELEASING.md`? No: document it in `docs/android/TESTING.md` later (Plan B). Used to test the Android emulator via `adb forward tcp:47810 tcp:47810` and `PHONECAM_PHONE_ADDR=127.0.0.1:47810`.

- [ ] **Step 1:** add a small pure function `parse_phone_addr(&str) -> Option<SocketAddr>` with unit tests (`valid_ipv4_port`, `rejects_missing_port`, `rejects_garbage`).
- [ ] **Step 2:** wire it into the start path; `cargo build -p phonecam-desktop` clean.
- [ ] **Step 3: Commit** `desktop: PHONECAM_PHONE_ADDR override for emulator testing`.

---

## Chunk 2: the in-app guide

### Task 4: `guide_seen` setting

**Files:** Modify `apps/desktop/src-tauri/src/settings.rs` (`Settings`, `SettingsPatch`, `load_settings`, `save_settings`, L29-66 and L178-194), `apps/desktop/src/ipc.ts` (types near L147-154).

**Contract:** new field `guide_seen: bool`, default `false`, `#[serde(default)]` so an existing `settings.json` without it still loads. Patchable through the existing `set_settings` command and visible in the settings returned to the frontend.

- [ ] **Step 1: Failing tests** in `settings.rs`: `guide_seen_defaults_to_false`, `old_settings_file_without_guide_seen_still_loads`, `guide_seen_round_trips_through_save_and_load`. Run `cargo test -p phonecam-desktop settings` → FAIL.
- [ ] **Step 2: Implement**, update the TypeScript types. `cargo test --workspace` and `npm run build` (in `apps/desktop`) → clean.
- [ ] **Step 3: Commit** `desktop: guide_seen setting`.

### Task 5: Guide content and language picker (with tests)

**Files:**
- Modify: `apps/desktop/package.json` (devDependency `vitest`, script `"test": "vitest run"`), `apps/desktop/vite.config.ts` only if vitest needs config
- Create: `apps/desktop/src/guide.ts`, `apps/desktop/src/guide.test.ts`

**Contract (`guide.ts`):**

```ts
export type Lang = "pt" | "en";
export type PhoneKind = "iphone" | "android";
export interface GuideBlock { title: string; steps: string[] }   // one sentence per step
export interface PhoneGuide {
  requirements: GuideBlock; install: GuideBlock; connect: GuideBlock; permissions: GuideBlock;
}
export interface Guide { title: string; pcNote: string; iphone: PhoneGuide; android: PhoneGuide; comingSoon: string; dontShowAgain: string; close: string; open: string /* button label */ }
export const ANDROID_AVAILABLE = false;          // flipped to true by Plan B when the first .apk exists
export function pickLang(navigatorLanguage: string | undefined): Lang;  // "pt", "pt-BR", "PT-br" → "pt"; anything else/empty → "en"
export const GUIDE: Record<Lang, Guide>;
```

Content comes from the spec's table (`docs/superpowers/specs/2026-12-14-android-app-design.md`, section "In-app guide on the desktop"): requirements (Windows 10/11 64-bit; iOS 16+/Android 8.0+; same Wi-Fi or cable), install paths, cable notes, and the permission lists. Plain words, one sentence per step, no jargon. Portuguese must read like the README (`README.md`), English equivalent in tone.

- [ ] **Step 1: Failing tests** (`guide.test.ts`): `pickLang` cases above; `both languages define every block with at least one step` (iterate keys of both phones in both languages); `pt and en have the same number of steps per block` (parity, so no language falls behind); `permission blocks mention camera in both phones and local network for iphone` (loose substring check on lowercase, per language keyword lists); `no step is empty or longer than 160 chars`. Run `npm test` → FAIL.
- [ ] **Step 2: Implement** `guide.ts` until green.
- [ ] **Step 3: Commit** `desktop: guide content (pt/en) with tests`.

### Task 6: Dialog UI, button and auto-open

**Files:**
- Modify: `apps/desktop/package.json` (`@radix-ui/react-dialog`, `@radix-ui/react-tabs`, matching the existing Radix versions), `apps/desktop/src/App.tsx` (button at L240, next to `<NewPairingButton />`; auto-open effect), `apps/desktop/src/ipc.ts` if a helper is needed
- Create: `apps/desktop/src/components/ui/dialog.tsx`, `apps/desktop/src/components/ui/tabs.tsx` (same shadcn-style conventions as `badge.tsx`, `button.tsx`), `apps/desktop/src/GuideDialog.tsx`

**Contract:**

```tsx
export function GuideDialog(props: { open: boolean; onOpenChange(open: boolean): void; autoOpened: boolean }): JSX.Element
```

- Two tabs, **iPhone** and **Android**, each rendering the four blocks (`requirements`, `install`, `connect`, `permissions`) as titled numbered lists. While `ANDROID_AVAILABLE` is false the Android tab shows `comingSoon` text and the requirements/permissions only.
- Language: `pickLang(navigator.language)`.
- Footer: when `autoOpened`, a "Don't show again" checkbox, **checked by default**; closing with it checked sets `guide_seen = true` through `set_settings`. Opening from the button never changes the flag.
- App: a small "How to connect" button (icon `HelpCircle` from lucide, already used in the file) in the bottom bar of the QR section next to `NewPairingButton`. On first render, if the loaded settings have `guide_seen === false`, open the dialog with `autoOpened = true`.
- Keyboard: Esc closes, focus is trapped (Radix default). Respect the existing dark theme tokens in `index.css`; IBM Plex Mono is already the font variable.
- Visual check: run the app (`npm run tauri dev`) and screenshot the dialog in both languages using headless Edge with a **temporary profile** (never the user's browser profile); the check is the orchestrator's, not the worker's.

- [ ] **Step 1:** add deps, the two UI primitives, `GuideDialog`, the button and the auto-open effect. `npm run build` → clean (`tsc --noEmit && vite build`).
- [ ] **Step 2:** `npm test` still green. Manual check list for the orchestrator: first launch with no `guide_seen` shows the dialog; closing with the box checked prevents it on next launch; the button reopens it; Android tab shows "coming soon"; pt and en both render without overflow at the 900×640 minimum window size.
- [ ] **Step 3: Commit** `desktop: in-app "How to connect" guide`.

---

## Chunk 3: docs and release 0.2.3

### Task 7: README touch-up

**Files:** Modify `README.md` (pt-BR): one sentence in "Passo 2" telling people the app also shows a "Como conectar" guide with the same steps (button next to the QR code). Do not restate the guide text.

- [ ] Commit `docs: README mentions the in-app guide`.

### Task 8: Release 0.2.3 (desktop + existing iPhone app)

The README's "Jeito 2" sends people to the latest release for `PhoneCam.ipa`, so **every release must carry the .ipa**. The iPhone app has not changed, so reuse a current CI build.

- [ ] **Step 1:** bump `0.2.2` → `0.2.3` in `apps/desktop/src-tauri/tauri.conf.json`, `apps/desktop/src-tauri/Cargo.toml`, `apps/desktop/package.json` (+ lockfiles via `npm version 0.2.3 --no-git-tag-version` and `cargo update -p phonecam-desktop --offline`) and `MARKETING_VERSION` in `apps/ios/project.yml` (keeps the lockstep rule; this also triggers the iOS CI build on push).
- [ ] **Step 2:** merge `fin/guide-fallback` into `main` (no fast-forward needed), run the grouped check in one background command: `cargo test --workspace`, `cargo clippy --workspace --all-targets -- -D warnings`, `npm test` and `npm run build` in `apps/desktop`, filtered with `grep`/`tail`. All must pass before pushing.
- [ ] **Step 3:** push `main`. Wait for the iOS run on that commit (`gh run watch`; macOS runners sometimes sit queued ~15 min and auto-cancel with zero steps: re-run with `gh workflow run ios.yml --ref main`). Download artifact `PhoneCam-ipa` to `target/ios/PhoneCam.ipa`.
- [ ] **Step 4:** `scripts/release.ps1 -Version 0.2.3 -Ipa target/ios/PhoneCam.ipa -Notes "In-app How to connect guide (pt/en), USB-tethering discovery, internal test hooks."` in the background (timeout 600000). Before it, make sure no orphan `node`/`tauri` processes from earlier builds are alive (they lock `node_modules`).
- [ ] **Step 5:** verify: `gh release view v0.2.3` lists the setup exe, `.sig`, `latest.json`, `PhoneCam.ipa`; `curl -sL .../releases/latest/download/latest.json` reports `0.2.3`; the installed 0.2.2 shows "Install update v0.2.3" in the tray.
- [ ] **Step 6:** append a section to `docs/HANDOFF-2026-11-10.md` and commit.

---

## Done when

`cargo test --workspace`, `cargo clippy ... -D warnings` and `npm test && npm run build` pass; release 0.2.3 is published with all four assets; the guide opens on a fresh settings file and does not reopen after "don't show again"; the vectors file exists and its Rust test is green.
