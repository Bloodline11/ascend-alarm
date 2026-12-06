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
  adb shell am instrument -w -r "$@" $RUNNER 2>&1 | tr -d '\r' > "$OUT/$label.txt"
  grep -E "^OK \(|^FAILURES|^Tests run|INSTRUMENTATION_FAILED|Process crashed" "$OUT/$label.txt" | tee -a "$SUMMARY"
  grep -q "^OK (" "$OUT/$label.txt"
}

attempt_suite() {
  run_instr instrumented -e package com.shadow.ascend.qa
}
if attempt_suite; then
  say "PASS  instrumented suite"
else
  # One retry, logged, for emulator-only flakes. A second failure fails the job.
  cp "$OUT/instrumented.txt" "$OUT/instrumented-attempt1.txt"
  say "RETRY instrumented suite (attempt 1 failed; see instrumented-attempt1.txt)"
  if attempt_suite; then say "PASS  instrumented suite (on retry)"; else say "FAIL  instrumented suite"; FAILED=1; fi
fi
adb logcat -d -s AscendQA:I > "$OUT/qa-logcat.txt" 2>/dev/null || true

# ---------------------------------------------------------------- out-of-process end to end
ring_fg() { sh_ dumpsys activity services $PKG/.alarm.RingService | grep -q "isForeground=true"; }
alarm_audio() { sh_ dumpsys audio | grep -iE "usage=(USAGE_)?ALARM" | grep -q "state:started"; }
ring_focused() { sh_ dumpsys window | grep -E "mCurrentFocus|mFocusedApp" | grep -q "RingActivity"; }
screen_on() { sh_ dumpsys power | grep -qE "mWakefulness=Awake"; }
wait_for() { # seconds, fn
  local t="$1"; shift
  for _ in $(seq 1 "$t"); do if "$@"; then return 0; fi; sleep 1; done; return 1
}

e2e() {
  run_instr e2e-seed -e class com.shadow.ascend.e2e.E2eSeed || { say "FAIL  e2e seed"; return 1; }
  local target; target=$(sh_ cat /data/local/tmp/qa/e2e_target_ms)
  say "INFO  e2e alarm at $(date -u -d @$((target/1000)) +%H:%M:%S) UTC; instrumentation finished (app force-stopped, alarms dropped)"
  # Cold start: opening the app must re-arm from device storage.
  sh_ am start -W -n $PKG/.ui.MainActivity >/dev/null
  sleep 4
  # Proof of the re-arm is the alarm ringing below (force stop dropped the old one); keep the dump for the report.
  sh_ dumpsys alarm | grep -B2 -A8 "$PKG" | head -60 > "$OUT/alarms-after-cold-start.txt"
  sh_ input keyevent KEYCODE_HOME
  sleep 2
  sh_ am kill $PKG   # process gone: the alarm has to cold-start it
  sh_ dumpsys battery unplug
  sh_ input keyevent KEYCODE_SLEEP
  sleep 3
  sh_ dumpsys deviceidle enable deep >/dev/null
  sh_ dumpsys deviceidle force-idle deep | tee -a "$SUMMARY"
  check "deep Doze before the alarm" bash -c "[ \"\$(adb shell dumpsys deviceidle get deep | tr -d '\r')\" = IDLE ]"
  check "process not running before the alarm" bash -c "! adb shell pidof $PKG >/dev/null"
  local now_s; now_s=$(sh_ date +%s)
  local wait_s=$(( target/1000 - now_s + 60 ))
  say "INFO  waiting up to ${wait_s}s for the real alarm"
  check "real alarm: ring service foreground (Doze, locked, cold process)" wait_for "$wait_s" ring_fg
  local rang_s; rang_s=$(sh_ date +%s)
  say "INFO  service seen $(( rang_s - target/1000 ))s after the scheduled time"
  check "real alarm: alarm-stream audio playing" wait_for 20 alarm_audio
  check "real alarm: screen turned on" wait_for 20 screen_on
  check "real alarm: ring screen has focus over the lock screen" wait_for 20 ring_focused
  sh_ screencap -p /data/local/tmp/qa/api${API}_20_e2e_real_alarm_doze_locked.png
  sh_ dumpsys window | grep -iE "keyguard|lockscreen" | head -8 > "$OUT/keyguard-state.txt"
  sh_ dumpsys deviceidle unforce >/dev/null

  # Process death mid-ring: kill -9 the app; the sticky service or the rescue alarm must bring it back.
  local pid; pid=$(sh_ pidof $PKG)
  say "INFO  killing pid $pid with SIGKILL"
  adb shell run-as $PKG kill -9 "$pid" 2>&1 | tee -a "$SUMMARY"
  sleep 2
  check "process actually died" bash -c "[ \"\$(adb shell pidof $PKG | tr -d '\r')\" != \"$pid\" ]"
  check "after kill -9: ring service back in the foreground" wait_for 200 ring_fg
  check "after kill -9: alarm audio back" wait_for 30 alarm_audio
  check "after kill -9: ring screen back" wait_for 30 ring_focused
  sh_ screencap -p /data/local/tmp/qa/api${API}_22_after_kill9.png
  adb logcat -d | grep -iE "RingService|Scheduling restart|ascend" | tail -40 > "$OUT/kill-logcat.txt" || true

  # Fresh process (am instrument force-stops first): state is still there and the mission ends it.
  if run_instr e2e-verify -e class com.shadow.ascend.e2e.E2eVerify; then say "PASS  cold start keeps the morning; mission finishes it"; else say "FAIL  e2e verify"; return 1; fi
}
if ! e2e; then FAILED=1; fi

sh_ dumpsys battery reset
sh_ locksettings clear --old 1234 >/dev/null || true
adb pull /data/local/tmp/qa/. "$OUT/screenshots/" >/dev/null 2>&1 || true
rm -f "$OUT/screenshots/e2e_target_ms"
ls "$OUT/screenshots" | tee -a "$SUMMARY"
say "RESULT $([ $FAILED = 0 ] && echo GREEN || echo RED)"
exit $FAILED
