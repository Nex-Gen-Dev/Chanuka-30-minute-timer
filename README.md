# 30 Minutes of Chanukah

A phone-free timer for lighting the candles. English + Hebrew. Works on normal phones (no device admin,
no computer, no accounts removed).

## What happens during the 30 minutes

1. **START** lights the menorah (tonight's candles, worked out from the Hebrew calendar).
2. **Screen sleep (default on, needs the Phone-free helper):** after ~12 seconds the screen goes to sleep so you
   enjoy the real candles. If the phone is woken and unlocked, it is put straight back to sleep.
   For the **last 5 minutes** the screen wakes, shows the candles and countdown, and holds the phone on that screen.
   If screen sleep is off, the candles stay on screen the whole time.
3. **Do Not Disturb** is on the whole time (notifications silenced and hidden; calls from starred contacts still ring).
   Your own DND settings are saved first and put back at the end (or on next launch if the app was killed).
4. At 30:00 everything unlocks by itself, with a chime.

Emergencies always come first: the in-app **Emergency call** button lists 100, 101, 102, 112 and 911 (always, in any
language); the lock screen's own emergency dialer is never blocked; phone calls, the dialer and the alarm clock are
never interrupted by the helper.

## Install and set up
On the first START the app asks for what it needs one step at a time (Android's own popups where Android has one, otherwise it jumps
straight to the right setting). Screen pinning needs no permission: Android shows its own pin popup. In the last 5 minutes
Hanukkah/Hasidic music streams from Chabad.org Music (backup: Jewish Music Stream); see `Music.kt` to change the streams.

(older notes follow)
Open the app; the first launch shows **Setup**, which explains each permission in plain words and sends you to the
right Android screen. Everything is optional, but the more you turn on, the harder it is to wander off:

| Permission | What it's for | Notes |
|---|---|---|
| Phone-free helper (Accessibility) | Puts the screen to sleep, brings the app back to the front | Sees only *which app is open*, never screen content. On Android 13+ you may need App info -> menu -> **Allow restricted settings** first (the app shows these steps). |
| Screen pinning | Holds the app on screen | Settings -> search "pin". Android shows its own pin notice. |
| Do Not Disturb access | Mutes notifications for the session | Restores your settings afterwards. |
| Notifications | Daily candle-lighting reminder | Android 13+. |
| Install unknown apps | Lets the app update itself | Only asked when you update. |

**Honest limits:** without device-owner mode no Android app can make leaving truly impossible. Power-off,
a determined unpinning gesture, or switching off the helper in Accessibility settings are always possible; this app is
built for self-discipline and family time, not for locking someone else out. It also shows an "next alarm" icon while a
session runs (the alarms that wake the screen at 5 minutes left and at the end).

## Auto-update (Google Drive)
The app reads a shared Google Drive folder, finds files named `Chanukah30-<version>.apk`, and if the highest
version is newer than the installed one it offers the update (on launch at most every 6 hours, and from Setup).
It downloads that file and installs it through Android's installer. Android only accepts the update if it is signed
with the same key, so keep `chanukah-release.jks` + `keystore.properties` (not in the repo) safe and backed up.

Folder id is set in `gradle.properties` (`updateFolder=`). The folder must be shared as "anyone with the link: viewer".

Publishing an update:
1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. `./gradlew assembleRelease`
3. Upload `app/build/outputs/apk/release/app-release.apk` to the Drive folder, named `Chanukah30-<versionName>.apk`.

Updates are never offered while a session is running. The folder listing uses a Google page
(`drive.google.com/embeddedfolderview`) that is not an official API; if Google ever changes it, updates will
quietly stop appearing until the app's `Updater.kt` is adjusted (the app itself keeps working).

## Build
    export ANDROID_HOME=/path/to/android-sdk   # platform 34 + build-tools 34.0.0
    ./gradlew assembleRelease

## Diagnostic reports

Settings → "Send log to developer" (also offered after a crash) uploads a diagnostic report (device model,
Android version, app diary, this app's system log) plus the sender's name to the `worker/` Cloudflare Worker,
which stores it in D1 (`logs` table). Set the endpoint at build time with `-PlogUrl=https://<worker>.workers.dev`
(in `gradle.properties`). Without it, the button falls back to the Android share sheet.

Deploy: Cloudflare → Workers → Create → Connect to Git → this repo, root directory `worker`.

## Admin dashboard

`https://<worker>/admin` (password `admin` unless the Worker has an `ADMIN_PASSWORD` variable). Tabs: Overview
(devices, phones, Android versions, opens, sessions, lock-outs, songs played), Devices, Reports (diagnostic logs
with status/notes), Music (playlist for the last 5 minutes) and Themes (sky/menorah colours). The app reads the
playlist/theme from `/api/config` when it opens and sends anonymous usage counts to `/api/event` (switchable in Settings).
