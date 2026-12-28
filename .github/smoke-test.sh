#!/usr/bin/env bash
set -euo pipefail
mkdir -p smoke-output
PKG=com.olgun.resimboyama
trap 'adb logcat -d -v threadtime > smoke-output/logcat.txt || true' EXIT
adb install -r apk/Resim-Boyama.apk
adb install -r test-apk/app-debug-androidTest.apk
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
for text in ['Resim Boyama','Orijinal Fotoğraf','Boyama Sayfası','Kamera','Foto','Boyama İndir','Muhammed Yusuf OLGUN']:
    assert text in texts, f'Missing visible label: {text}'
assert texts['Foto'].get('enabled') == 'true'
assert texts['Boyama İndir'].get('enabled') == 'false'
def bounds(t):
    return list(map(int,re.findall(r'\d+',texts[t].get('bounds'))))
a,b,c=bounds('Kamera'),bounds('Foto'),bounds('Boyama İndir')
assert a[1]==b[1]==c[1] and a[3]==b[3]==c[3], (a,b,c)
# 26 dp at the test density of 420 dpi (2.625 pixels/dp).
assert 65 <= a[3]-a[1] <= 71, (a,b,c)
assert abs((a[2]-a[0])-(b[2]-b[0])) <= 1, (a,b)
assert a[2]<b[0] and b[2]<c[0], (a,b,c)
images={node.get('content-desc'):node for node in root.iter('node') if node.get('content-desc')}
def image_bounds(t):
    return list(map(int,re.findall(r'\d+',images[t].get('bounds'))))
left=image_bounds('Seçilen orijinal fotoğraf')
right=image_bounds('Oluşturulan boyama sayfası')
# Square frame adds a 1 dp border around each image content.
assert abs(a[0]-left[0])<=5 and abs(b[2]-left[2])<=5, (a,b,left)
assert abs(c[0]-right[0])<=5 and abs(c[2]-right[2])<=5, (c,right)
assert abs((b[2]-a[0])-(left[2]-left[0]+6))<=2, (a,b,left)
assert abs((c[2]-c[0])-(right[2]-right[0]+6))<=2, (c,right)
assert 10 <= b[0]-a[2] <= 21, (a,b)
assert texts['Kamera'].get('enabled') == 'true'

print('Launch smoke: visible UI, buttons aligned and state correct.')
PY
adb shell am instrument -w -r com.olgun.resimboyama.test/androidx.test.runner.AndroidJUnitRunner | tee smoke-output/instrumentation.txt
grep -E 'OK \([0-9]+ tests?\)' smoke-output/instrumentation.txt
adb logcat -d -b crash | tee smoke-output/crashes.txt
if grep -q 'Process: com.olgun.resimboyama' smoke-output/crashes.txt; then
  echo 'App crashed during first launch' >&2
  exit 1
fi
