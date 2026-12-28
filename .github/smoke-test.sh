#!/usr/bin/env bash
set -euo pipefail
mkdir -p smoke-output
PKG=com.olgun.resimboyama
trap 'adb logcat -d -v threadtime > smoke-output/logcat.txt || true' EXIT
adb install -r apk/Resim-Boyama.apk
adb shell wm size 1080x2340
adb shell wm density 420
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell am force-stop "$PKG"
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" | tee smoke-output/start.txt
sleep 5
adb shell pidof "$PKG"
adb shell dumpsys activity activities > smoke-output/activities.txt
grep -E '(mResumedActivity|topResumedActivity).*com.olgun.resimboyama' smoke-output/activities.txt
adb shell uiautomator dump /sdcard/resim-layout.xml
adb pull /sdcard/resim-layout.xml smoke-output/layout.xml
adb exec-out screencap -p > smoke-output/start.png
python3 - <<'PY'
import xml.etree.ElementTree as ET, re
root=ET.parse('smoke-output/layout.xml').getroot()
texts={node.get('text'):node for node in root.iter('node') if node.get('text')}
for text in ['Resim Boyama','Orijinal Fotoğraf','Boyama Sayfası','Resim Seç','Boyama İndir','Muhammed Yusuf OLGUN']:
    assert text in texts, f'Missing visible label: {text}'
assert texts['Resim Seç'].get('enabled') == 'true'
assert texts['Boyama İndir'].get('enabled') == 'false'
def bounds(t):
    return list(map(int,re.findall(r'\d+',texts[t].get('bounds'))))
a,b=bounds('Resim Seç'),bounds('Boyama İndir')
assert a[1]==b[1] and a[3]==b[3], (a,b)
assert a[2]<b[0], (a,b)
print('Launch smoke: visible UI, buttons aligned and state correct.')
PY
adb logcat -d -b crash | tee smoke-output/crashes.txt
if grep -q 'Process: com.olgun.resimboyama' smoke-output/crashes.txt; then
  echo 'App crashed during first launch' >&2
  exit 1
fi
