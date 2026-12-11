#!/usr/bin/env bash
set -euo pipefail

mkdir -p screenshots
adb shell wm size 1600x900
adb shell wm density 160
adb install tv-apk/GeckoViewTV-x86_64.apk
adb shell am start -W -n kr.javajoa.geckoviewtv/.BrowserActivity

wait_for_ui() {
  local label=$1
  local hierarchy
  for attempt in {1..8}; do
    hierarchy=$(adb shell uiautomator dump /sdcard/browser-test.xml >/dev/null && adb shell cat /sdcard/browser-test.xml)
    if [[ "$hierarchy" == *"$label"* ]]; then return; fi
    # A fresh emulator can show Android's one-time immersive mode tutorial.
    if [[ "$hierarchy" == *'text="Viewing full screen"'* && "$hierarchy" == *'text="GOT IT"'* ]]; then
      tap_label 'GOT IT' android
    fi
  done
  printf 'Expected UI: %s\n' "$label" >&2
  adb exec-out screencap -p > screenshots/failure.png || true
  adb shell cat /sdcard/browser-test.xml > screenshots/failure.xml || true
  adb logcat -b crash -d | tee screenshots/crash-log.txt
  adb shell dumpsys activity activities | awk '/mResumedActivity|topResumedActivity/' || true
  python3 - <<'UI'
import xml.etree.ElementTree as ET
try:
    for node in ET.parse("screenshots/failure.xml").iter("node"):
        if node.get("text") or node.get("content-desc"):
            print(node.get("package"), node.get("text"), node.get("content-desc"), node.get("bounds"))
except (OSError, ET.ParseError):
    pass
UI
  return 1
}

tap_label() {
  adb shell uiautomator dump /sdcard/browser-test.xml >/dev/null
  local point x y
  point=$(adb shell cat /sdcard/browser-test.xml | python3 -c '
import re, sys
import xml.etree.ElementTree as ET
for node in ET.parse(sys.stdin).iter("node"):
    if len(sys.argv) > 2 and node.get("package") != sys.argv[2]:
        continue
    if node.get("clickable") != "true" or node.get("enabled") != "true":
        continue
    if sys.argv[1] in (node.get("text"), node.get("content-desc")):
        left, top, right, bottom = map(int, re.findall(r"[0-9]+", node.attrib["bounds"]))
        print((left + right) // 2, (top + bottom) // 2)
        break
else:
    raise SystemExit("No enabled control: " + sys.argv[1])
' "$@")
  read -r x y <<< "$point"
  adb shell input tap "$x" "$y"
}

capture() {
  adb exec-out screencap -p > "screenshots/$1.png"
  test -s "screenshots/$1.png"
}

wait_for_ui "GeckoViewTV"
wait_for_ui "새 탭 추가"
wait_for_ui "바로가기"
wait_for_ui "YouTube"
capture home

fixture=$(mktemp -d)
cat > "$fixture/index.html" <<'HTML'
<!doctype html>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Picture and Sound</title>
<style>
html {color-scheme:dark} body {font:20px system-ui;background:#111;color:#f1f1f1;margin:0}
main {margin:auto;max-width:1000px;padding:68px 40px} h1{font-size:64px;margin:0 0 18px}
h2 {font-size:30px} p{color:#bbb} section{padding:36px 0;border-top:1px solid #424242;min-height:450px}
a{color:inherit}
</style>
<main>
<h1>Picture and Sound</h1>
<p>Screen and audio settings for watching on a television.</p>
<section><h2>Picture</h2><p>Adjust the screen to your room and viewing distance.</p><a href="#sound">Jump to Sound</a></section>
<section id="sound"><h2>Sound</h2><p>Choose the audio output and check the listening level.</p></section>
<section><h2>Playback</h2><p>Review your video and caption preferences.</p></section>
</main>
<script>addEventListener('scroll', () => fetch('/position?y=' + Math.round(scrollY)));</script>
HTML
printf 'Synthetic download used by the browser UI test.\n' > "$fixture/listening-notes.txt"
python3 - "$fixture" > "$fixture/server.log" 2>&1 <<'PY_SERVER' &
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import sys

class TestFiles(SimpleHTTPRequestHandler):
    def end_headers(self):
        if self.path == "/listening-notes.txt":
            self.send_header("Content-Disposition", "attachment; filename=listening-notes.txt")
        super().end_headers()

ThreadingHTTPServer(("127.0.0.1", 8876), partial(TestFiles, directory=sys.argv[1])).serve_forever()
PY_SERVER
server=$!
trap 'kill "$server" 2>/dev/null || true; rm -rf "$fixture"' EXIT
adb reverse tcp:8876 tcp:8876
adb shell input keyevent KEYCODE_DPAD_CENTER
wait_for_ui "android.widget.EditText"
adb shell input text 'http://127.0.0.1:8876/'
wait_for_ui '127.0.0.1:8876'
tap_label '열기'
for attempt in {1..25}; do
  if grep -q '"GET / HTTP/1.1" 200' "$fixture/server.log"; then break; fi
  sleep 1
done
if ! grep '"GET / HTTP/1.1" 200' "$fixture/server.log"; then
  cat "$fixture/server.log"
  capture failure
  exit 1
fi
sleep 2
adb shell input keyevent KEYCODE_DPAD_RIGHT
sleep 1
capture cursor
adb shell input keyevent KEYCODE_CHANNEL_DOWN
for attempt in {1..10}; do
  if grep -Eq '/position[?]y=[1-9]' "$fixture/server.log"; then break; fi
  sleep 1
done
grep -E '/position[?]y=[1-9]' "$fixture/server.log"
adb shell input keyevent KEYCODE_BACK
wait_for_ui "탭 · 1"
wait_for_ui "뒤로"
wait_for_ui "앞으로"
capture chrome
adb shell input keyevent KEYCODE_MENU
wait_for_ui '브라우저 메뉴'
wait_for_ui '페이지 도구'
capture menu
tap_label '페이지에서 찾기'
wait_for_ui '찾을 단어'
adb shell input text Sound
tap_label '다음 일치'
wait_for_ui ' / '
capture find
tap_label '닫기'
tap_label '사이트 정보'
wait_for_ui '보안 연결이 아니에요'
adb shell input keyevent KEYCODE_BACK
adb shell input keyevent KEYCODE_MENU
wait_for_ui '설정'
tap_label '설정'
wait_for_ui 'TV 화면 여백 꺼짐'
capture settings
adb logcat -d -s ContentBlocker:W GeckoConsole:W > screenshots/browser-log.txt
wait_for_ui 'uBO Lite 켜짐'
adb shell input keyevent KEYCODE_BACK
wait_for_ui '탭 · 1'
tap_label '탭 · 1'
wait_for_ui '열린 탭'
wait_for_ui '탭 관리'
adb shell cat /sdcard/browser-test.xml | python3 -c '
import sys
import xml.etree.ElementTree as ET
assert any(
    node.get("text", "").startswith("현재 탭 ·") and node.get("focused") == "true"
    for node in ET.parse(sys.stdin).iter("node")
), "The selected tab did not receive focus"
'
capture tabs
adb shell input keyevent KEYCODE_BACK
tap_label '즐겨찾기 추가'
wait_for_ui '즐겨찾기 삭제'
tap_label '홈'
wait_for_ui '열린 탭 이어보기'
wait_for_ui '즐겨찾기'
capture start-page

visits_before=$(grep -c '"GET / HTTP/1.1" 200' "$fixture/server.log")
# The first action after the address is the open tab. It can be resumed with the D-pad.
adb shell input keyevent KEYCODE_DPAD_DOWN
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 1
adb shell input keyevent KEYCODE_BACK
wait_for_ui 'http://127.0.0.1:8876/'
test "$(grep -c '"GET / HTTP/1.1" 200' "$fixture/server.log")" = "$visits_before"

tap_label 'http://127.0.0.1:8876/'
wait_for_ui "android.widget.EditText"
adb shell input text 'http://127.0.0.1:8876/listening-notes.txt'
wait_for_ui 'listening-notes.txt'
tap_label '열기'
wait_for_ui '파일 다운로드'
tap_label '저장'
wait_for_ui '다운로드 완료'
adb shell input keyevent KEYCODE_MENU
wait_for_ui '브라우저 메뉴'
tap_label '다운로드'
wait_for_ui 'listening-notes.txt'
capture downloads

adb shell input keyevent KEYCODE_BACK
adb shell wm size 480x900
wait_for_ui '브라우저 메뉴'
adb shell cat /sdcard/browser-test.xml | python3 -c '
import sys
import xml.etree.ElementTree as ET
nodes = list(ET.parse(sys.stdin).iter("node"))
assert any(node.get("content-desc", "").startswith("탭 ·") for node in nodes), "Missing compact tab switcher"
assert not any(node.get("content-desc") == "새 탭 추가" for node in nodes), "Desktop tab strip is visible on a narrow screen"
'
capture compact
