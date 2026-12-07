# 30 Minutes of Chanukah

A phone-free timer for lighting the candles. Press START, the phone locks to the app for 30 minutes
(menorah, burning candles, countdown), then unlocks by itself. English + Hebrew.

## Install on your phone

1. Copy `Chanukah30-1.0.0.apk` to the phone and open it (allow "install unknown apps" for your file manager/browser once).
2. Turn on **App pinning** once: Settings -> search "pin" -> *App pinning / Pin windows / Screen pinning* -> ON.
   (Samsung: Settings -> Biometrics and security -> Other security settings -> Pin windows.)
3. Open the app and press **START 30 MINUTES**.

### How locked is "locked"?

| Mode | Setup | Can the person leave? |
|---|---|---|
| **Screen pinning** (default) | step 2 above | Home/Recents/notifications are blocked, Back is disabled. A determined person can still unpin by holding Back + Recents together; the app re-pins itself a few seconds later and Android asks again. Good for self-discipline, not for a locked-down kid's phone. |
| **Strict mode** (optional) | one adb command, below | No gestures work, no pin prompt. Only the power button (screen off / power off) and the emergency dialer. |

**Strict mode** needs a computer with `adb`, USB debugging on, and (Android's rule) no Google/other accounts
signed in on the phone while you run it:

    adb shell dpm set-device-owner com.chanukah.light30/.AdminReceiver

To undo it later: Settings -> Apps -> 30 Minutes of Chanukah -> uninstall (or `adb shell dpm remove-active-admin com.chanukah.light30/.AdminReceiver`).

### Emergency calls
During a session the **Emergency call** button offers 100 / 101 / 102 / 112 in Israel (911 in US/Canada, 112 elsewhere)
and opens the dialer with the number filled in. In plain screen-pinning mode the pin is lifted for the call and
re-applied when you return to the app. The timer keeps running either way.

## Auto-update

The app checks a **public GitHub repo's latest release** (on launch, at most every 6 hours, and from the settings screen),
downloads the `.apk` attached to it, and installs it through Android's installer. Android only accepts the update if
it is signed with the same key, which is why `chanukah-release.jks` matters (see below).

One-time setup:
1. Create a public GitHub repo, e.g. `chanukah-30`.
2. In `gradle.properties` set `updateUrl=https://api.github.com/repos/<you>/<repo>/releases/latest`.
3. Build and install that version once (`./gradlew assembleRelease`).

Publishing an update:
1. In `app/build.gradle.kts` raise `versionCode` (2, 3, ...) and `versionName` (e.g. "1.0.1").
2. `./gradlew assembleRelease`
3. Create a GitHub release tagged `v1.0.1` and attach `app/build/outputs/apk/release/app-release.apk`
   (with the CLI: `gh release create v1.0.1 app/build/outputs/apk/release/app-release.apk --notes "What changed"`).
4. Phones see it next time the app opens. The first time, Android asks you to allow this app to install updates.

Updates are never offered while the 30 minutes are running.

## Daily reminder
On the 8 nights of Chanukah (worked out from the Hebrew calendar built into Android) a notification is posted at the time
set in Settings (default 16:30; change it to your local candle-lighting time). Android may deliver it a few minutes late.

## KEEP THIS SAFE
`chanukah-release.jks` and `keystore.properties` are the signing key. If you lose them you can never publish an update
that installs over the existing app (you'd have to uninstall and reinstall). Back them up, and do **not** commit them
to a public repo (`.gitignore` already excludes them).

## Build
    export ANDROID_HOME=/path/to/android-sdk   # platform 34 + build-tools 34.0.0
    ./gradlew assembleRelease
Output: `app/build/outputs/apk/release/app-release.apk`
