# Ascend

Personal Android alarm app: a RISER-style Rise Plan that moves the alarm earlier only after clean wakes, with
missions, a soft wake with awake proof (scan a code, or typed codes if none can be scanned), Wake-Up Checks and a reliability-first alarm engine. One user, no backend, no network permission.

## Install

Every push to `main` builds on GitHub Actions and publishes a Release `v1.0.<run>` with
`Ascend-v1.0.<run>.apk` attached. Download it on the phone and install. Each build has a higher versionCode
and the same signing key, so it installs over the previous one and keeps all data.

After installing: open the app, set the plan, then go through **Reliability** until every required row is OK,
follow the tips for your phone brand, and run **Test alarm in 2 minutes** with the screen locked.

## Signing key (read this)

`app/ascend.jks` and its passwords in `gradle.properties` are committed on purpose. That is acceptable **only**
because this repository is private and the app is for one person: it guarantees every APK from CI is signed with
the same key so updates never require uninstalling (which would wipe the plan and history). If this repo is ever
made public or shared, rotate the key and move it to GitHub Actions secrets.

## Build

GitHub Actions is the build machine (`.github/workflows/build.yml`): unit tests, lint (errors fail the build,
warnings do not), release APK, Release + artifact. Locally: `./gradlew testDebugUnitTest assembleRelease`
(JDK 17+, Android SDK 36).

See [ARCHITECTURE.md](ARCHITECTURE.md) for how the alarm engine works.

Honest limits (power menu, phone off, force stop) are in [qa/HOLES.md](qa/HOLES.md).
