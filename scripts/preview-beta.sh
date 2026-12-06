#!/usr/bin/env bash
# Abre o app Beta do celular num celular virtual e tira prints das telas no visual do W4LLE.
set -u
OUT=previews
mkdir -p "$OUT"
n=0
shot() { n=$((n+1)); sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/$(printf %02d $n)-$1.png"; echo "print $n: $1"; }
# toca no elemento cujo texto (ou descrição) contém $1
tap_text() {
  adb shell uiautomator dump /sdcard/tela.xml > /dev/null 2>&1
  adb exec-out cat /sdcard/tela.xml > /tmp/tela.xml
  local b
  b=$(python3 - "$1" <<'PY'
import re, sys
alvo = sys.argv[1].lower()
xml = open('/tmp/tela.xml', encoding='utf-8', errors='replace').read()
for m in re.finditer(r'<node [^>]*>', xml):
    n = m.group(0)
    t = (re.search(r' text="([^"]*)"', n) or [None, ''])[1] + ' ' + (re.search(r' content-desc="([^"]*)"', n) or [None, ''])[1]
    if alvo in t.lower():
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
)
  if [ -n "$b" ]; then adb shell input tap $b; echo "tocou em '$1' ($b)"; else echo "não achei '$1'"; fi
}
swipe_up() { adb shell input swipe 540 1700 540 ${1:-700} 400; }

adb install -r Mobile-BadWolfBeta.apk
adb shell am start -n dev.guisousa.badwolf.mobile.beta/dev.guisousa.badwolf.mobile.ui.MainActivity
shot abertura 12
tap_text "Depois"   # se aparecer algum aviso por cima
sleep 1
tap_text "Continuar sem conta"
shot inicio 25
shot inicio-banner-2 9
swipe_up 900; shot inicio-top10 3
swipe_up 700; shot inicio-fileiras 3
swipe_up 700; shot inicio-fileiras-2 3
swipe_up 700; shot inicio-fim 3
# volta ao topo e abre o destaque
for i in 1 2 3 4 5; do adb shell input swipe 540 600 540 1800 200; done
sleep 2
tap_text "Detalhes"
shot destaque-aberto 6
adb shell input keyevent KEYCODE_BACK
shot volta 2
tap_text "Filmes"
shot aba-filmes 4
