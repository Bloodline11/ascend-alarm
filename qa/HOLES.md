# Hole audit: ways to fall back asleep or defeat Ascend

Status: **closed** (the system prevents it), **mitigated** (made hard or detected, a residual risk remains, stated),
**cannot be closed** (software on stock Android cannot prevent it; what we do instead is stated).
Tests: `U` = unit test (JVM), `I` = instrumented test on the emulator, `E` = out-of-process emulator script (`qa/emulator-run.sh`).

## A. Passing checks half asleep

| # | Scenario | Status | How | Test |
|---|----------|--------|-----|------|
| 1 | Two maths sums passed in 10 s while groggy | closed | Maths no longer passes a check or the soft wake. Proof is a scan of the registered code, or 30 plausible steps then a random 6 character code. | U `ProofPolicyTest`, `SoftWakeEngineTest` |
| 2 | Proof finished faster than a human could | closed | Engine minimums: scan 6 s, steps 12 s, typing only 20 s, a typed code not before 2 s. Counted from the screen showing, and again from Start in the UI. | U `aCheckNeedsTheHumanMinimum...`, I `RingFlowTest` |
| 3 | Shaking the phone to fake steps | mitigated | `StepPlausibility`: gaps under 285 ms are rejected, three in a run reset it, a pause over 2.5 s restarts it, and the whole run must average 1 to 3 steps a second. A determined hand swinging the phone at walking cadence for 12 s is not stopped (no on-body sensor). | U `StepPlausibilityTest` |
| 4 | Scanning a code that sits next to the bed | mitigated | Only guidance: register a code in another room. The 6 s minimum and the alternating steps proof limit it. The phone cannot tell where the code is. | U `ProofPolicyTest` |
| 5 | Typing the code half asleep (typing only fallback) | mitigated | Only used when there is no camera and no step sensor. Three fresh random codes, 20 s minimum, flagged red in Reliability. | U `ProofRules` tests |
| 6 | Proof type becoming muscle memory | closed | Auto mode alternates scan, steps, scan. Codes are random every time. | U `autoRotatesScanStepsScan` |
| 7 | A failed or incomplete challenge passing silently | closed | `passWakeCheck` and `passPreAlarm` need a proof type, the right minimum time and an active check. No no-argument path exists. An expired window escalates. | U `SoftWakeEngineTest` |
| 8 | Time based bypass of a check | closed | None exists. A check only falls back to another proof type when the sensor or permission is genuinely unavailable. | U `ProofPolicyTest` |
| 9 | The 3 minute maths escape of the main quiz | mitigated | Kept on purpose (lost code, injury). It only applies to the quiz, never to checks. Checks follow every quiz. | I `RingFlowTest` |
| 10 | Passing the check, then falling asleep again before the next one | closed | Three checks by default (up to four), the last exactly at the alarm time. Each needs proof. A miss brings the full alarm and quiz, then the sequence restarts. | U `SoftWakeEngineTest`, I `SoftWakeFlowTest` |
| 11 | Passing from a notification | closed | The notifications only open the app. No action can pass or snooze. | I `ringingNotificationIsAFullScreenAlarm` |

## B. The soft wake and the main alarm

| # | Scenario | Status | How | Test |
|---|----------|--------|-----|------|
| 12 | Acknowledging the soft wake cancels the main alarm | closed | The MAIN alarm stays armed until the final check passes. A soft-wake day is not "handled" until MAIN has fired. | U `proofOnThePreAlarm...`, I `SoftWakeFlowTest` |
| 13 | Soft wake ignored | closed | Nothing is recorded, the main alarm and quiz ring at their time exactly as before. | U, I `anUnansweredSoftWake...` |
| 14 | "Stop soft tone" on the notification | closed | It only silences the soft tone. It does not pass anything and MAIN stays armed. | U `anUnansweredSoftWakeEnds...` |
| 15 | Main alarm lost while the soft wake or the checks are running | closed | The backup alarm 45 s later also handles it: it takes over a soft wake, or becomes the final check. | U `theFinalCheckIsTheMainAlarmTime...` |
| 16 | Snooze abuse | closed | One snooze by default (two at most), each needs maths, none after a missed check, a kill, or a soft wake proof. 30 minute auto-stop remains the last valve. | U `AlarmEngineTest`, `aMissedCheckEscalates...` |
| 17 | A stale session from an earlier day blocking today's alarm | closed | `startMain` finishes any older session first, and `handledDays` only counts days whose MAIN has fired. | U `aStaleSoftSessionNeverBlocks...` |

## C. Sound

| # | Scenario | Status | How | Test |
|---|----------|--------|-----|------|
| 18 | Tap spamming to keep the alarm quiet | closed | Only real progress (a correct answer, a counted plausible step, a scan) earns or keeps quiet. Touches are not signals. | U `tappingWithoutProgress...` |
| 19 | Pressing Start then going back to sleep | closed | Quiet needs progress every 30 s and ends at the time limit (90 s maths and typing, 3 min scan and steps, extended 20 s per progress). Then full, latched. | U `TaskVolumeGovernorTest` |
| 20 | Leaving the screen, screen off, shade down, another app | closed | The alarm goes to full at once and stays full until Start and fresh progress. The service also watches. | U `leavingTheScreen...` |
| 21 | Guessing answers over and over to stay quiet | closed | Three wrong answers in a row put it back to full. | U |
| 22 | Volume keys | closed | Keys are swallowed on the ring screen. A content observer and a 250 ms check force `STREAM_ALARM` back to maximum from any other source, and the old volume is restored afterwards. | I `assertRinging` (stream at max) |
| 23 | Do Not Disturb, silent mode | mitigated | Alarm usage and stream bypass them, the alarm channel bypasses DND. "Total silence" can still mute alarms on some versions: Reliability shows it red. | I (Reliability row) |
| 24 | Bluetooth earbuds or a headset left connected | mitigated | Output is pinned to the built-in speaker (a preference, not a guarantee on every device), and Reliability warns before bed. | Reliability row |
| 25 | Another app taking audio focus | closed | Focus loss is ignored unless a call is active. | I |
| 26 | A phone call | mitigated | The alarm pauses for the call and resumes after it. The call itself needs him awake. | Code review |
| 27 | Audio decoder fails or the player goes silent mid-ring | closed | A watchdog restarts the sound after 2 silent checks, a beeper is the last resort and a system backup notification plays the alarm tone. | I `assertRinging` |
| 28 | "Ring restarted, then nothing logged until the restart" (8 Dec) | mitigated | Root cause not reproduced. Now: every refresh and restart is logged, a silent player is restarted, a stale heartbeat triggers the rescue alarm, and the boot path rings straight away. | U, E kill -9 |

## D. Phone off, killed, dead

| # | Scenario | Status | How | Test |
|---|----------|--------|-----|------|
| 29 | Phone switched off and on during the morning | closed | The service notes the shutdown synchronously. On boot (direct boot too) an unfinished morning rings at once, full volume, quiz, over the lock screen, and every check follows. | U `aRingInterruptedByARestart...`, E reboot |
| 30 | Phone off before the alarm window, on after the alarm time (up to 4 h) | closed | The passed MAIN time is kept (`pendingMissed`) and rings on boot. Recorded as a fail. | U `mainTimePassedWhilePoweredOff...` |
| 31 | Phone off for more than 4 h | mitigated | Recorded as a missed fail and not rung (he is awake by then). The record is never discarded for a shorter gap. | U |
| 32 | Phone stays off | cannot be closed | No software runs. Bedtime reminder tells him to charge. | n/a |
| 33 | Power menu while ringing | cannot be closed | Stock Android cannot block it. We note it and ring on the next boot. | U, E |
| 34 | Battery dying overnight | cannot be closed | Same as above if it recovers inside 4 h. Bedtime reminder and Reliability. | U |
| 35 | App killed, swiped away, or OEM task killer | closed | Sticky service, a rescue alarm pushed back by every heartbeat, and reconcile. A ring is resumed for up to 4 h (not 30 min). | U, E kill -9 |
| 36 | Force stop mid-morning | mitigated | Android removes our alarms. The optional Clock backup (set at the pre-alarm and kept) survives, and the next launch or boot rings. Nothing runs between force stop and then. | U, E |
| 37 | App update mid-morning | closed | The update restarts everything like a boot: the unfinished morning rings at once. | U |
| 38 | Self-heal and app open | closed | Reconcile runs daily, on open and on every system event. A passed alarm is remembered even if something re-armed first. | U `anAlarmReplacedWhileMissed...` |
| 39 | Airplane mode | closed | The alarm needs no radio and no network (the app has no INTERNET permission). | n/a |
| 40 | Time, time zone or DST change mid-morning | mitigated | Plans are wall clock and re-armed on every change. Check times are absolute. An overdue pending check over 35 min rings the full alarm. A clock set far back could delay a check until its alarm. | U `timeZoneChange...`, I |

## E. UI and system features

| # | Scenario | Status | How | Test |
|---|----------|--------|-----|------|
| 41 | Home, recents, Back, screen off while ringing | closed | The sound belongs to the service. The ring screen is relaunched every 6 s and Back is swallowed. | I `RingFlowTest` |
| 42 | Screen pinning, split screen, picture in picture | closed | None silences the service. Leaving focus brings the alarm to full. | Code review |
| 43 | Alarm clock quick settings tile, "dismiss" in Clock | closed | Our alarms are our own AlarmManager entries. Another app cannot cancel them. The Clock backup can be dismissed on purpose. | n/a |
| 44 | Switching the plan, soft wake or checks off the night before | cannot be closed | His settings. The app is for him alone. | n/a |
| 45 | Uninstalling or disabling the app | cannot be closed | Same. | n/a |
| 46 | Foreground service refused from the background | mitigated | Exact alarm exemption, then a system notification with the alarm tone as a fallback, and a check 8 s after start. | I |

## F. Permissions revoked

| # | Scenario | Status | How | Test |
|---|----------|--------|-----|------|
| 47 | Notifications | mitigated | Required row in Reliability. The service and sound still run, the ring screen is started directly, but the full-screen path may not show. | Reliability row |
| 48 | Camera | closed | Scan is skipped for steps and typing. Flagged in Reliability, never a lockout. | U `cameraPermissionMissing...` |
| 49 | Activity recognition | closed | The motion sensor is used instead (still plausibility filtered). Flagged. | U |
| 50 | Exact alarms | mitigated | `USE_EXACT_ALARM` cannot be revoked on 13+. On Android 12 an inexact alarm is used and flagged. | I `exactAlarmsAreAllowed` |
| 51 | Full-screen intent | mitigated | The service starts the ring screen itself and the sound plays regardless. Flagged on 14+. | I |

Counts are in the bottom line of the release notes. Run `grep -c "| closed |" qa/HOLES.md` to recount.
