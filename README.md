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

## Auto-update
The app checks this repo's **latest GitHub release** (on launch at most every 6 hours, and from Setup), downloads the
`.apk` attached to it and installs it. Android only accepts the update if it is signed with the same key, so keep
`chanukah-release.jks` + `keystore.properties` (they are not in the repo) safe and backed up.

Publishing an update:
1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. `./gradlew assembleRelease`
3. Create a GitHub release tagged like `v1.1.1` and attach `app/build/outputs/apk/release/app-release.apk`.

Updates are never offered while a session is running.

## Build
    export ANDROID_HOME=/path/to/android-sdk   # platform 34 + build-tools 34.0.0
    ./gradlew assembleRelease
