P=com.elena.caller
shot(){ adb exec-out screencap -p > out/$1.png; }
ui(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb exec-out cat /sdcard/u.xml > out/$1.xml; }
adb install -r app/build/outputs/apk/release/app-release.apk
adb logcat -c
adb shell am start -n $P/.MainActivity; sleep 8; shot 01-first-run
for p in READ_CONTACTS READ_CALL_LOG READ_PHONE_STATE POST_NOTIFICATIONS; do adb shell pm grant $P android.permission.$p; done
adb shell appops set $P SYSTEM_ALERT_WINDOW allow
adb shell cmd role add-role-holder android.app.role.CALL_SCREENING $P
adb shell input keyevent HOME; sleep 2
adb shell am force-stop $P   # the app must work when it is not running
call(){ adb emu gsm call $1; sleep 7; shot $2; ui $2; adb emu gsm cancel $1; sleep 4; shot $2-after; }
call 0358914744 02-known
call 0123456789 03-unknown
call 0123456789 04-unknown-again
call +2348031234567 05-overseas
adb shell am start -n $P/.MainActivity --es number 0123456789; sleep 4; shot 06-detail; ui 06-detail
tap(){ ui t; b=$(python3 -c "
import re,sys
m=re.search(r'text=\"'+re.escape(sys.argv[1])+r'\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]',open('out/t.xml').read())
print((int(m[1])+int(m[3]))//2,(int(m[2])+int(m[4]))//2) if m else print('')" "$1"); echo "tap $1 $b"; [ -n "$b" ] && adb shell input tap $b; sleep 2; }
adb shell input swipe 500 1800 500 700; sleep 1
tap "Mark as spam"; shot 07-spam
tap Calls; shot 08-calls
tap Settings; shot 09-settings
adb shell input keyevent HOME; sleep 1
call 0123456789 10-blocked
adb shell cmd statusbar expand-notifications; sleep 2; shot 11-notifications; adb shell cmd statusbar collapse
adb shell input keyevent KEYCODE_SLEEP; sleep 2
call 0377223344 12-locked
adb shell content query --uri content://call_log/calls --projection number:type > out/calllog.txt
adb logcat -d > out/logcat.txt; grep -E "AndroidRuntime|FATAL" out/logcat.txt > out/crash.txt
adb shell dumpsys package $P | grep -E "version|granted" > out/pkg.txt
exit 0
