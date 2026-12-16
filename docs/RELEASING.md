# Releasing PhoneCam (desktop)

Installed copies check `https://github.com/orbssexp/phonecam/releases/latest/download/latest.json`
at start and every 6 h, and show an "[ UPDATE ] vX.Y.Z available" banner plus a tray entry.

## Cut a release

1. Bump the version to X.Y.Z in all three places (the script refuses otherwise):
   `apps/desktop/src-tauri/tauri.conf.json`, `apps/desktop/src-tauri/Cargo.toml`,
   `apps/desktop/package.json`. Also bump `apps/android/version.properties` (`version=X.Y.Z`;
   the script does not check it, but the Android app uses it for its versionName and update check).
   Commit and push to `main`; the tree must be clean.
2. Wait for the iOS and Android workflows on `main`, then download the artifacts `PhoneCam-ipa`
   and `PhoneCam-apk` from the Actions run (unzip to get `PhoneCam.ipa` and `PhoneCam.apk`).
3. Rehearse (builds and signs, writes `dist-release\`, publishes nothing):
   `pwsh scripts/release.ps1 -Version X.Y.Z -DryRun`
4. Publish. Attach both the `.apk` and the `.ipa` to every release:
   `pwsh scripts/release.ps1 -Version X.Y.Z -Ipa path\to\PhoneCam.ipa -Apk path\to\PhoneCam.apk [-Notes "text"]`

Assets of release `vX.Y.Z`: `PhoneCam_X.Y.Z_x64-setup.exe`, `PhoneCam_X.Y.Z_x64-setup.exe.sig`,
`latest.json` (fixed name, this is what `latest/download` resolves), `PhoneCam.ipa`, `PhoneCam.apk`.
Do not mark the release as a pre-release: `latest` ignores those.

## Signing key

`%USERPROFILE%\.phonecam\updater.key` (no password), outside the repo; never commit or paste it.
The public half is in `tauri.conf.json` (`plugins.updater.pubkey`). Back the private key up
somewhere safe (password manager).

**Losing the key means installed apps can never verify another update: every user must download
and install the new build by hand, and the new build must ship a new public key.** Do not
regenerate the key casually for the same reason.

## Android signing key

`%USERPROFILE%\.phonecam\android-release.jks` (alias `phonecam`), outside the repo; never commit or
paste it or its passwords. Back it up (with the passwords) in a password manager.

**Android only installs an update over an app signed with the same key. Losing the key means every
tester must uninstall PhoneCam and install the new build from scratch (pairing is lost).**

CI (`.github/workflows/android.yml`) signs the release APK from four GitHub Actions secrets:
`ANDROID_KEYSTORE_B64` (the `.jks`, base64), `ANDROID_KEY_ALIAS`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_PASSWORD`. Without `ANDROID_KEYSTORE_B64` (forks, PRs) the workflow builds a debug APK,
which must not be released. The workflow decodes the keystore to `$RUNNER_TEMP` and passes its path
to Gradle as `ANDROID_KEYSTORE_FILE`.

## What happens on the user's PC

The updater downloads the signed installer, verifies the signature, starts it (Windows shows the
UAC prompt because the installer is per-machine; the install itself is passive, only a progress
bar) and the app exits. The installer re-registers the camera DLL, refreshes the firewall rule
(`windows/hooks.nsh`) and relaunches PhoneCam. Declining UAC leaves the running app untouched.
