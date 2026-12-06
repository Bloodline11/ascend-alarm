# Ascend architecture

Package `com.shadow.ascend`. Manual DI through `AppContainer` (in `AscendApp.kt`).

```
domain/        Pure Kotlin, no Android. Unit tested.
  RisePlanner      plan maths: wake time for a date, next alarm, DST, overrides, weekends, projection
  PacingEngine     adaptive pacing: clean / soft fail / fail, hold, rollback, speed-up, maintenance
  BedtimePlanner   bedtime = wake - sleep need (real elapsed time), reminder times
  OutcomeClassifier, Stats (streaks, 30 days, CSV), OemDetector, VolumeRamp, VibrationPatterns
  mission/         maths, typing, code match, shake + step detectors, chains, fallback policy
data/          SettingsStore + EngineStateStore (device-protected SharedPreferences, JSON),
               Room (wake_records, events) for history, only opened once unlocked
alarm/         The engine (no UI)
reliability/   Permission/status rows, OEM battery deep links with fallbacks
ui/            Compose screens + ViewModels (plain; restyle freely, keep the VM contracts)
```

## Alarm engine

- **Single source of truth**: settings and engine state live in device-protected storage, so scheduling after
  `LOCKED_BOOT_COMPLETED` and ringing before first unlock both work. Room only holds history; records and log
  events are queued in device-protected storage and flushed into Room on app open / self-heal.
- **AlarmScheduler.scheduleNext()** is idempotent: recompute the next alarm from wall-clock plan + current zone,
  `setAlarmClock` it (show intent opens the app), arm the pre-alarm and bedtime reminders
  (`setExactAndAllowWhileIdle`). Called from every receiver, app open, after each morning and by the self-heal job.
- **WakeFlow** is the morning state machine, persisted as a `RingSession`:
  `RINGING -> (SNOOZED -> RINGING)* -> mission done -> WAKE_CHECK_PENDING <-> WAKE_CHECK_ACTIVE -> outcome`.
  A missed Wake-Up Check goes back to `RINGING` (mission again) and makes the morning a fail. Finishing writes a
  `WakeRecord`, applies `PacingEngine`, and re-arms. `reconcile()` repairs kills, lost alarms and missed alarms
  (rings late if under 15 min, else records a missed fail).
- **RingService** (foreground, `systemExempted` on 14+ when exact alarms are allowed, else `mediaPlayback`)
  just follows the persisted session: full ring (USAGE_ALARM audio with ramp, stream boost, built-in speaker,
  escalating vibration, wake lock, 30 min auto-stop), gentle Wake-Up Check with a deadline, or pre-alarm.
  A watchdog re-launches `RingActivity` and re-posts the full-screen notification if he leaves the screen, and
  ducks the volume while he is actively doing the mission. Swiping the notification re-posts it.
- **RingActivity** shows over the lock screen, turns the screen on, full brightness, swallows Back, runs the
  mission chain, then the morning checklist. Missions that need a missing camera/sensor are swapped for hard
  maths up front; failures mid-mission and a 3-minute escape hatch do the same.
- **Receivers**: `AlarmReceiver` (all Ascend alarms, "I'm awake"); `SystemEventReceiver` (boot, locked boot,
  package replaced, time set, time zone, exact-alarm permission). **SelfHealWorker** runs daily.
- **BackupClockAlarm** (optional) sets a one-off alarm in the system Clock app 10 min after each Ascend alarm.

## Build and release

GitHub Actions (`.github/workflows/build.yml`): unit tests, lint, release APK signed with the committed key
(`app/ascend.jks`), GitHub Release `v1.0.<run>` with `Ascend-v1.0.<run>.apk`. versionCode = run number.
compileSdk 37.1 (required by the current AndroidX libraries), targetSdk 36, minSdk 26. R8 is off on purpose.
