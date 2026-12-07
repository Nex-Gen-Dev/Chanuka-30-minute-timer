---
description: Publish the newest APK waiting on the release-inbox branch as a GitHub release
---

Publish the app update that is waiting in this repo's `release-inbox` branch as a GitHub release. Do it end to end without asking me anything, unless a check fails.

1. Run `gh auth status`. If I'm not logged in, stop and tell me to run `gh auth login`.
2. `git fetch origin release-inbox`, then read `inbox/release.json` from that branch with `git show origin/release-inbox:inbox/release.json`. It has: `version`, `tag`, `apk` (file name), `notes`, `cert_sha256`.
3. If `gh release view <tag>` already succeeds, say "Nothing to publish, <tag> is already released" and stop.
4. Save the APK to a temp folder with `git show origin/release-inbox:inbox/<apk> > <tmp>/<apk>`. Do not add it to the working tree or commit it.
5. Check the signing certificate with `apksigner verify --print-certs` (or `keytool -printcert -jarfile`). Its SHA-256 must equal `cert_sha256` from release.json. If it does not match, stop and tell me. Do not publish.
6. Create a normal release (not draft, not pre-release): `gh release create <tag> <tmp>/<apk> --title "<version>" --notes "<notes>"`.
7. Verify with `curl -s https://api.github.com/repos/Nex-Gen-Dev/Chanuka-30-minute-timer/releases/latest`: `tag_name` must equal the new tag and `assets` must contain the .apk with a `browser_download_url`.
8. Reply with only the release URL and one line saying the phones will now see the update.

Never rebuild or re-sign the APK. Never commit an APK, .jks or keystore.properties to `main`. Do not change source files.
