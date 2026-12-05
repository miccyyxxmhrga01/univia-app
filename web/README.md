# Univia download site

A static page (Vercel) with the Android download, plus the Univia web app at `/app` for iPhone and iPad
(students sign in and add it to their Home Screen). A Home Screen icon saved from the download page opens `/app`.

## Build the web app

The sources are in `webapp/` (React + TypeScript). `cd webapp && npm install && npm run build` writes the app to
`web/app/` (git-ignored). Build it before every deploy.

## Publish a new app version

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Build the signed release: `./gradlew assembleRelease`
3. Stage it on the site: `python web/tools/prepare_release.py`
   (copies the APK to `web/downloads/univia-<version>.apk` locally, points `/download` in `web/vercel.json` and `web/release.json` at GitHub Releases `v<version>`, keeping the multi-megabyte APK off Vercel bandwidth via `web/.vercelignore`).
4. Upload `web/downloads/univia-<version>.apk` as the release asset on GitHub (`v<version>`).
5. Build the web app (above), then deploy from `web/`: `vercel deploy --scope univia` (preview), then
   `vercel promote <deployment id> --scope univia` to make it live.

`/download` always serves the newest APK, so shared links keep working.

## Release signing key

Release builds are signed with `C:/Users/caybi/.android/univia-release.jks`; its passwords are in
`C:/Users/caybi/.gradle/gradle.properties` (`UNIVIA_RELEASE_*`). Back both up somewhere safe. Every update must be
signed with this same key, or installed copies can't update without being uninstalled first.

Google sign-in needs the release key's SHA-1 registered once in Google Cloud (Credentials → OAuth client ID →
Android, package `com.example.kayara`):

    SHA-1   0B:09:90:A8:B8:BB:46:C0:88:D0:48:B9:92:AF:66:C8:88:92:8D:36
