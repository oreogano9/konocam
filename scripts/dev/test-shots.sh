#!/bin/bash
# Mark and delete KONO CAM test shots over adb (release build; uses debug.* props only the shell can set).
#   test-shots.sh tag-on                 every shot from now on is tagged as a test shot; vibration off (steady comparisons)
#   test-shots.sh tag-off                stop tagging
#   test-shots.sh delete-tagged [dry]    delete every tagged shot (and its JPG/clean twins)
#   test-shots.sh delete-range "YYYY-MM-DD HH:MM" "YYYY-MM-DD HH:MM" [dry]   delete by capture time (phone time zone = Mac's)
# The app runs the delete natively in one pass when it next resumes; this script resumes it and waits for the log.
set -e
SERIAL="${KONO_SERIAL:-JELLYS0000060902}"
A=(adb -s "$SERIAL")
ms(){ echo $(( $(date -j -f "%Y-%m-%d %H:%M" "$1" +%s) * 1000 )); }
front(){ "${A[@]}" shell dumpsys activity activities | grep topResumedActivity | grep -q com.konocam.app; }
run_delete(){
  local value="$1"
  "${A[@]}" logcat -c
  "${A[@]}" shell setprop debug.kono.deleterange "$value"
  # Resume KONO CAM so it reads the property (HOME then launcher intent; never taps anything else).
  "${A[@]}" shell input keyevent KEYCODE_HOME
  perl -e 'select(undef,undef,undef,0.8)'
  "${A[@]}" shell monkey -p com.konocam.app -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
  local want="done|failed|dry run"
  for _ in $(seq 1 240); do
    out=$("${A[@]}" logcat -d -s 'KonoDebugDelete:*' | grep -v '^-' || true)
    if echo "$out" | grep -qE "$want"; then echo "$out"; "${A[@]}" shell setprop debug.kono.deleterange "''"; return 0; fi
    perl -e 'select(undef,undef,undef,0.5)'
  done
  echo "no answer from the app after 2 minutes"; return 1
}
case "$1" in
  tag-on)  "${A[@]}" shell setprop debug.kono.testshot 1; "${A[@]}" shell setprop debug.kono.nohaptics 1; echo "tagging test shots, vibration off" ;;
  tag-off) "${A[@]}" shell setprop debug.kono.testshot 0; "${A[@]}" shell setprop debug.kono.nohaptics 0; echo "tagging off, vibration back on" ;;
  delete-tagged) run_delete "tagged${2:+:dry}" ;;
  delete-range)  run_delete "$(ms "$2")-$(ms "$3")${4:+:dry}" ;;
  *) sed -n '2,7p' "$0"; exit 1 ;;
esac
