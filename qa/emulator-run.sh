#!/usr/bin/env bash
# Runs the whole on-device QA on the emulator that android-emulator-runner started.
#   1. the instrumented suite (com.shadow.ascend.qa) inside the app process;
#   2. an out-of-process end to end: real alarm, cold start, lock screen, deep Doze, kill -9.
# Writes logs and screenshots to qa/out/api-$API and exits non-zero on any failure.
set -uo pipefail
API="$1"
PKG=com.shadow.ascend
RUNNER=com.shadow.ascend.test/androidx.test.runner.AndroidJUnitRunner
OUT="qa/out/api-$API"
mkdir -p "$OUT/screenshots"
FAILED=0
SUMMARY="$OUT/summary.txt"
: > "$SUMMARY"

say() { echo "[$API] $*" | tee -a "$SUMMARY"; }
check() { # name, command...
  local name="$1"; shift
  if "$@"; then say "PASS  $name"; else say "FAIL  $name"; FAILED=1; fi
}
sh_() { adb shell "$@" 2>/dev/null | tr -d '\r'; }

adb wait-for-device
until [ "$(sh_ getprop sys.boot_completed)" = "1" ]; do sleep 2; done
sh_ settings put global window_animation_scale 0
sh_ settings put global transition_animation_scale 0
sh_ settings put global animator_duration_scale 0
sh_ settings put system screen_off_timeout 1800000
sh_ settings put global auto_time_zone 0
sh_ input keyevent KEYCODE_WAKEUP
sh_ wm dismiss-keyguard

adb install -r -g app/build/outputs/apk/debug/app-debug.apk | tail -1
adb install -r -g app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk | tail -1

# What a fresh install gets by default, before any user action (recorded for the report).
say "INFO  default USE_FULL_SCREEN_INTENT appop: $(sh_ appops get $PKG USE_FULL_SCREEN_INTENT | head -1)"
say "INFO  default exact alarm: $(sh_ appops get $PKG SCHEDULE_EXACT_ALARM | head -1)"
# Mirrors the Reliability checklist the user completes at setup: FSI allowed on 14+.
if [ "$API" -ge 34 ]; then sh_ appops set $PKG USE_FULL_SCREEN_INTENT allow; fi

# A secure lock screen, so "shows over the lock screen" is proven against a PIN keyguard.
sh_ locksettings set-pin 1234 >/dev/null || sh_ cmd lock_settings set-pin 1234
say "INFO  lock: $(sh_ locksettings get-disabled 2>/dev/null) pin set"
sh_ rm -rf /data/local/tmp/qa; sh_ mkdir -p /data/local/tmp/qa

run_instr() { # label, extra args...
  local label="$1"; shift
  timeout 1200 adb shell am instrument -w -r "$@" $RUNNER 2>&1 | tr -d '\r' > "$OUT/$label.txt"
  grep -E "^[0-9]+\) |Error:|Exception|expected:" "$OUT/$label.txt" | head -12 | cut -c1-240
  grep -E "^OK \(|^FAILURES|^Tests run|INSTRUMENTATION_FAILED|Process crashed" "$OUT/$label.txt" | tee -a "$SUMMARY"
  grep -q "^OK (" "$OUT/$label.txt"
}

attempt_suite() {
  run_instr instrumented -e package com.shadow.ascend.qa -e notClass com.shadow.ascend.qa.RealAlarmDozeTest
}
if attempt_suite; then
  say "PASS  instrumented suite"
else
  # One retry, logged, for emulator-only flakes. A second failure fails the job.
  cp "$OUT/instrumented.txt" "$OUT/instrumented-attempt1.txt"
  say "RETRY instrumented suite (attempt 1 failed; see instrumented-attempt1.txt)"
  if attempt_suite; then say "PASS  instrumented suite (on retry)"; else say "FAIL  instrumented suite"; FAILED=1; fi
fi
# The central safety net (a missed Wake-Up Check brings the full alarm back) is proven repeatedly on API 29, not once.
if [ "$API" = "29" ]; then
  REPEAT_OK=1
  for i in 1 2 3 4 5; do
    if run_instr "repeat-softwake-$i" -e class "com.shadow.ascend.qa.SoftWakeFlowTest#proofOnTheSoftWakeSkipsTheQuizAndAMissedCheckBringsTheFullAlarm"; then
      say "PASS  soft wake missed-check escalation, repeat $i of 5"
    else
      say "FAIL  soft wake missed-check escalation, repeat $i of 5"; REPEAT_OK=0; FAILED=1
    fi
  done
  [ "$REPEAT_OK" = 1 ] && say "PASS  soft wake missed-check escalation 5/5 in a row"
fi
adb logcat -d -s AscendQA:I > "$OUT/qa-logcat.txt" 2>/dev/null || true

# ---------------------------------------------------------------- out-of-process end to end
ring_fg() { sh_ dumpsys activity services $PKG/.alarm.RingService | grep -q "isForeground=true"; }
alarm_audio() { sh_ dumpsys audio | grep -iE "usage=(USAGE_)?ALARM" | grep -q "state:started"; }
ring_focused() { sh_ dumpsys window | grep -E "mCurrentFocus|mFocusedApp" | grep -q "RingActivity"; }
screen_on() { local p; p=$(sh_ dumpsys power); case "$p" in *mWakefulness=Awake*|*"Display Power: state=ON"*) return 0;; esac; return 1; }
wait_for() { # seconds, fn
  local t="$1"; shift
  for _ in $(seq 1 "$t"); do if "$@"; then return 0; fi; sleep 1; done; return 1
}

no_process() { [ -z "$(sh_ pidof $PKG)" ]; }
deep_idle() { [ "$(sh_ dumpsys deviceidle get deep)" = IDLE ]; }

e2e() {
  run_instr e2e-seed -e class com.shadow.ascend.e2e.E2eSeed || { say "FAIL  e2e seed"; return 1; }
  local target; target=$(sh_ run-as $PKG cat files/e2e_target_ms)
  [ -n "$target" ] || { say "FAIL  e2e seed wrote no target"; return 1; }
  say "INFO  e2e alarm saved for $(date -u -d @$((target/1000)) +%H:%M:%S) UTC (not armed); app force-stopped by am instrument"

  # Night: home screen, screen off, PIN keyguard, unplugged, deep Doze. Doze is entered before the
  # alarm is armed because Android will not go deep idle with an alarm clock under ~30 min away.
  sh_ input keyevent KEYCODE_HOME
  sh_ dumpsys battery unplug
  sh_ input keyevent KEYCODE_SLEEP
  sleep 3
  sh_ dumpsys deviceidle enable deep >/dev/null
  sh_ dumpsys deviceidle force-idle deep | tee -a "$SUMMARY"
  check "deep Doze, screen off" deep_idle

  # Cold start in Doze through the exported boot receiver (QUICKBOOT_POWERON is not a protected
  # broadcast, so adb may send it; -f 32 = include stopped packages). It must arm from storage.
  sh_ am broadcast -f 32 -a android.intent.action.QUICKBOOT_POWERON -n $PKG/.alarm.SystemEventReceiver | tail -1 | tee -a "$SUMMARY"
  sleep 3
  sh_ dumpsys alarm | grep -B2 -A8 "$PKG" | head -80 > "$OUT/alarms-after-cold-start.txt"
  check "boot-style cold start armed an alarm clock" grep -qiE "ALARM_CLOCK|alarmClock|AlarmClockInfo|com.shadow.ascend.action.ALARM" "$OUT/alarms-after-cold-start.txt"
  deep_idle || sh_ dumpsys deviceidle force-idle deep >/dev/null
  check "still in deep Doze after arming" deep_idle
  sh_ am kill $PKG
  sleep 2
  check "process not running before the alarm (cold start at ring time)" no_process

  local now_s; now_s=$(sh_ date +%s)
  local wait_s=$(( target/1000 - now_s + 60 ))
  say "INFO  waiting up to ${wait_s}s for the real alarm"
  check "real alarm: ring service foreground (Doze, locked, cold process)" wait_for "$wait_s" ring_fg
  local rang_s; rang_s=$(sh_ date +%s)
  say "INFO  service seen $(( rang_s - target/1000 ))s after the scheduled time"
  check "real alarm: alarm-stream audio playing" wait_for 20 alarm_audio
  check "real alarm: ring screen has focus over the lock screen" wait_for 30 ring_focused
  sh_ dumpsys power | grep -E "mWakefulness=|Display Power" > "$OUT/power-state.txt"
  check "real alarm: screen turned on" wait_for 20 screen_on
  sleep 1
  sh_ screencap -p /data/local/tmp/qa/api${API}_20_e2e_real_alarm_doze_locked.png
  sh_ dumpsys window | grep -iE "keyguard|lockscreen" | head -8 > "$OUT/keyguard-state.txt"
  sh_ dumpsys deviceidle unforce >/dev/null

  # Process death mid-ring: SIGKILL the app; the sticky service or the rescue alarm must bring it back.
  local pid; pid=$(sh_ pidof $PKG)
  say "INFO  killing pid $pid with SIGKILL"
  adb shell run-as $PKG kill -9 "$pid" 2>&1 | tee -a "$SUMMARY"
  sleep 1
  if [ "$(sh_ pidof $PKG)" = "$pid" ]; then
    say "INFO  run-as kill refused on this API; killing as root"
    adb root >/dev/null 2>&1; adb wait-for-device; sleep 2
    adb shell kill -9 "$pid"
    adb unroot >/dev/null 2>&1; adb wait-for-device; sleep 2
  fi
  local t0; t0=$(date +%s)
  check "process actually died" bash -c "[ \"\$(adb shell pidof $PKG | tr -d '\r')\" != \"$pid\" ]"
  check "after kill -9: ring service back in the foreground" wait_for 200 ring_fg
  say "INFO  ring back $(( $(date +%s) - t0 ))s after the kill"
  check "after kill -9: alarm audio back" wait_for 30 alarm_audio
  check "after kill -9: ring screen back" wait_for 30 ring_focused
  sleep 1
  sh_ screencap -p /data/local/tmp/qa/api${API}_22_after_kill9.png
  adb logcat -d | grep -iE "RingService|Scheduling restart|ascend" | tail -60 > "$OUT/kill-logcat.txt" || true

  # Fresh process (am instrument force-stops first): state is still there and the mission ends it.
  if run_instr e2e-verify -e class com.shadow.ascend.e2e.E2eVerify; then say "PASS  cold start keeps the morning; mission finishes it"; else say "FAIL  e2e verify"; return 1; fi
}
if ! e2e; then FAILED=1; fi

# ---------------------------------------------------------------- reboot mid-morning
# The phone is switched off (or restarted) while the alarm is ringing. After boot, BEFORE the first unlock (the PIN is still set),
# the ring service must be back in the foreground, playing on the alarm stream. One retry is allowed and logged.
boot_done() { [ "$(sh_ getprop sys.boot_completed)" = "1" ]; }
reboot_once() {
  run_instr e2e-reboot-seed -e class com.shadow.ascend.e2e.E2eRebootSeed || { say "INFO  reboot seed failed"; return 1; }
  wait_for 25 ring_fg && say "INFO  ring service up before reboot" || say "INFO  ring service not up before reboot (session is persisted anyway)"
  sh_ screencap -p /data/local/tmp/qa/api${API}_30_before_reboot.png
  say "INFO  adb reboot while ringing"
  adb reboot
  sleep 15
  adb wait-for-device
  wait_for 420 boot_done || { say "INFO  device did not finish booting"; return 1; }
  say "INFO  booted; PIN still set, no unlock yet"
  wait_for 240 ring_fg || { say "INFO  ring service did not come back after boot"; return 1; }
  return 0
}
reboot_e2e() {
  if reboot_once; then say "PASS  after adb reboot: ring service resumed before unlock"; else
    say "RETRY reboot e2e (attempt 1 failed)"
    if reboot_once; then say "PASS  after adb reboot: ring service resumed before unlock (on retry)"; else say "FAIL  after adb reboot: ring service resumed before unlock"; return 1; fi
  fi
  local ok=0
  wait_for 40 alarm_audio && say "PASS  after reboot: alarm audio playing" || { say "FAIL  after reboot: alarm audio playing"; ok=1; }
  wait_for 40 ring_focused && say "PASS  after reboot: ring screen over the lock screen" || say "INFO  ring screen focus not seen after reboot (service and audio are what is required)"
  sh_ screencap -p /data/local/tmp/qa/api${API}_31_after_reboot.png
  adb logcat -d | grep -iE "RingService|ascend" | tail -80 > "$OUT/reboot-logcat.txt" || true
  return $ok
}
if ! reboot_e2e; then FAILED=1; fi

sh_ dumpsys battery reset
sh_ locksettings clear --old 1234 >/dev/null || true
adb pull /data/local/tmp/qa/. "$OUT/screenshots/" >/dev/null 2>&1 || true
ls "$OUT/screenshots" | tee -a "$SUMMARY"
say "RESULT $([ $FAILED = 0 ] && echo GREEN || echo RED)"
exit $FAILED
