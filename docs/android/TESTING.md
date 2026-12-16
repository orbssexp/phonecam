# PhoneCam for Android: tester guide

Thanks for testing. This guide is for you and for your Claude: paste it to Claude if you want help
running the checklist or writing the report. Quality, 60 fps, USB tethering and battery behavior
can only be judged on a real phone, so your notes are the important part.

## What you need

- A Windows 10 or 11 PC with **PhoneCam** installed (latest release: https://github.com/orbssexp/phonecam/releases/latest, the `setup.exe`).
- An Android phone, Android 8.0 or newer.
- The phone and the PC on the **same Wi-Fi** (not a guest or corporate network that isolates devices).

## Install

1. On the phone, open the release page above in the browser and download **`PhoneCam.apk`**.
2. Open the downloaded file. Android asks to allow installs from this source (the browser): allow it, go back, tap **Install**. If Play Protect warns about an unknown app, choose to install anyway.
3. Open **PhoneCam**. Allow **Camera** and (Android 13+) **Notifications**.
4. On the PC, click the PhoneCam tray icon (near the clock; use the `^` arrow if hidden). A QR code appears.
5. In the app, tap **Scan QR code** and scan it. The app moves to the status screen.

Write down the app version (the release number) and the PC app version before you start.

## Checklist

Do the items in order. For each one, note **pass / fail** and, on fail, what you saw. In the PC window, the lens, zoom, torch and quality profile controls live next to the preview.

1. **Pair over Wi-Fi.** Scan the QR code. Expected: the app shows *Connected over Wi-Fi*, the PC shows live video within a few seconds, and "PhoneCam" appears as a camera in Zoom/Meet/OBS.
2. **Pair again after reboot.** Reboot the phone, open PhoneCam, tap **Start**. Expected: it reconnects to the PC without scanning again. Then reboot the PC and repeat. Expected: same, no new pairing.
3. **Lens switch.** Change the lens in the PC window (wide, ultra-wide, tele, if your phone has them). Expected: the picture switches within about a second, stays upright, and does not freeze. Note which lenses are offered.
4. **Zoom.** Drag the zoom slider across its range. Expected: smooth zoom, no black frames, no stutter. Note the min and max.
5. **Torch.** Turn the torch on and off. Expected: the phone flash follows the switch. If your phone has no flash, the control should be disabled.
6. **Profiles.** Try each and watch the PC preview for about 30 seconds:
   - **Economy** (720p, 30 fps): smooth, low heat, lowest quality.
   - **Balanced** (1080p, 30 fps): should be the default look; sharp and smooth.
   - **Quality** (4K, 30 fps): sharpest. Watch for dropped frames, lag growing over time, and phone heat. If the phone cannot do 4K it should fall back, not crash. Note the resolution shown in the app.
   - **Smooth / fps60** (1080p, 60 fps): motion should look clearly smoother (wave a hand). Check the app's *Resolution* line says 60 fps. Note if it is stuck at 30.
7. **Lock the screen for 1 minute.** Start streaming, lock the phone, wait 1 minute, unlock. Expected: video kept running (or resumes at once) and the notification stayed.
8. **App in background.** Switch to another app (or the home screen) for 2 minutes. Expected: streaming continues. Some brands (Xiaomi, Huawei, Samsung, Oppo) kill background apps: if it stops, note the brand and whether *Open battery settings* in the app helps.
9. **Call interruption.** While streaming, call the phone (or place a call) and hang up. Expected: video may pause during the call and returns on its own afterwards. Note if you must tap Start again.
10. **USB tethering on and reconnect.** Connect the phone to the PC with a cable. On the phone, turn on **Settings > Network > Hotspot & tethering > USB tethering**. Expected: the PC reconnects by cable and shows USB. Turn tethering off: it should return to Wi-Fi. Unplug and replug: it should reconnect on its own.
11. **Update banner.** When a newer release exists than the one you installed, the app shows **New version available** with an **Update** button. Tap it. Expected: Android asks to allow PhoneCam to install apps (allow, go back), the download runs, the installer opens, and after installing you still are paired. If no newer release exists, mark this item "not testable yet".

## Logs

Always attach **both** logs to a report.

- **Phone log:** on the PhoneCam status screen tap **Share log** and send it to yourself (email, Drive, Telegram). **View log** shows it on screen first. Secrets are redacted.
- **PC log:** `%APPDATA%\PhoneCam\phonecam.log` (paste that path into the Windows Explorer address bar). Attach the file.

Export the logs right after the problem, before reopening the apps, so the relevant lines are still in them.

## Report format

Open an issue with the **Android bug** template (https://github.com/orbssexp/phonecam/issues/new/choose) or send these fields in a message:

1. Phone model (for example Samsung Galaxy S23)
2. Android version
3. PhoneCam app version (Android)
4. PhoneCam PC app version
5. What happened
6. Steps to reproduce (use the checklist numbers)
7. Expected result vs actual result
8. Both logs attached (phone and PC)

One problem per report.

## Developers only: emulator testing

The PC app skips discovery and connects straight to a fixed address when `PHONECAM_PHONE_ADDR=ip:port` is set. With the Android emulator:

```
adb forward tcp:47810 tcp:47810
set PHONECAM_PHONE_ADDR=127.0.0.1:47810
```

Then start the PC app from the same console and paste the pairing link (the `k` hotkey on the desktop QR) into the app's *Paste link instead* field. The emulator proves the protocol only, not the camera. Testers do not need this.
