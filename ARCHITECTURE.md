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
  `PRE_RINGING (soft wake) -> proof -> WAKE_CHECK_PENDING <-> WAKE_CHECK_ACTIVE -> outcome`, or
  `RINGING -> (SNOOZED -> RINGING)* -> quiz done -> WAKE_CHECK_PENDING <-> WAKE_CHECK_ACTIVE -> outcome`.
  - **Soft wake**: the pre-alarm creates a `PRE_RINGING` session (gentle tone, ring screen with "I'm up"). Proof (below) skips the
    quiz and plans the checks (`CheckSchedule`): first +5 min, then every 5 to 10 min, the last exactly at the MAIN time. The MAIN
    alarm stays armed (`mainFired = false` keeps the day unhandled) until the final check passes. If MAIN fires meanwhile, that
    moment is the final check. Unanswered, the soft tone ends with no record and MAIN rings with the quiz as always.
  - **Awake proof** (`domain/Proof.kt`): scan the registered code, or 30 plausible steps (`StepPlausibility`: 1 to 3 steps a second,
    shaking rejected) then a random 6 character code; typing only if neither is possible. Rotates scan, steps, scan. Missing camera or
    permission falls back to the next type and is flagged in Reliability. Engine minimum times per type, no time bypass for checks.
  - A missed check (window over, killed, restart) goes back to `RINGING` (full alarm + quiz) and the morning is a fail; after the quiz
    the sequence restarts. Finishing writes a `WakeRecord` (wake time = first proof) and applies `PacingEngine`.
  - `reconcile()` repairs kills, lost alarms, restarts and missed alarms. An unfinished morning is rung again for up to 4 h
    (`RecoveryPolicy.BOOT_WINDOW_MS`), after a reboot or app update at once, recorded as a fail but never discarded for a long gap.
    A MAIN time that passed with nothing ringing is kept (`pendingMissed`) and rung within 4 h, else recorded as missed.
- **RingService** (foreground, `systemExempted` on 14+ when exact alarms are allowed, else `mediaPlayback`)
  follows the persisted session: full ring (USAGE_ALARM audio with ramp, `STREAM_ALARM` forced to maximum with a volume observer,
  built-in speaker, escalating vibration, wake lock, 30 min auto-stop), the check (loud, ramps to full in about 15 s), the soft tone,
  or a silent WATCH mode while a snooze or check is pending. While a morning is active it registers a runtime receiver for
  SHUTDOWN/REBOOT and commits a "shut down mid-morning" flag synchronously. A watchdog re-launches `RingActivity`, restarts a silent
  player, and re-posts the notification. **Volume while working** is `TaskVolumeGovernor`: loud until Start, quiet (player gain, not the
  system stream) only while real progress is made, full again on a stall, the time limit, leaving the screen or wrong answers.
- **RingActivity** shows over the lock screen (also before first unlock), turns the screen on, swallows Back and volume keys.
- **Receivers**: `AlarmReceiver` (all Ascend alarms, "I'm awake"); `SystemEventReceiver` (boot, locked boot,
  package replaced, time set, time zone, exact-alarm permission; boot and package replaced ring an unfinished morning at once). **SelfHealWorker** runs daily.
- **BackupClockAlarm** (optional) sets a one-off alarm in the system Clock app 10 min after each Ascend alarm.

## Build and release

GitHub Actions (`.github/workflows/build.yml`): unit tests, lint, release APK signed with the committed key
(`app/ascend.jks`), GitHub Release `v1.0.<run>` with `Ascend-v1.0.<run>.apk`. versionCode = run number.
compileSdk 37.1 (required by the current AndroidX libraries), targetSdk 36, minSdk 26. R8 is off on purpose.

## What cannot be closed

See `qa/HOLES.md` for the full audit. On stock Android an app cannot block the power menu, cannot run while the phone is off, and cannot
survive a force stop until something launches it again. Ascend notes a shutdown, rings immediately on the next boot or launch (within 4 h),
and keeps an optional Clock backup alarm that survives a force stop.
