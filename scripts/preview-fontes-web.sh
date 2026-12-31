#!/usr/bin/env bash
# Abre cada fonte da web do app Beta num celular virtual, toca na tela (é o toque que faz o anúncio tentar abrir outra
# janela) e confere que o app continua na frente. Os prints mostram se o player abriu.
set -u
OUT=previews
mkdir -p "$OUT"
PKG=dev.guisousa.badwolf.mobile.beta
TELA=dev.guisousa.badwolf.mobile.player.WebPlayerActivity
foto() { adb exec-out screencap -p > "$OUT/$1.png"; }
tap_text() {
  adb shell uiautomator dump /sdcard/tela.xml > /dev/null 2>&1
  adb exec-out cat /sdcard/tela.xml > /tmp/tela.xml
  local b
  b=$(python3 -c '
import re, sys
xml = open("/tmp/tela.xml", encoding="utf-8", errors="replace").read()
for n in re.findall(r"<node [^>]*>", xml):
    t = " ".join(re.findall(r" (?:text|content-desc)=\"([^\"]*)\"", n)).lower()
    if sys.argv[1].lower() in t:
        a, b, c, d = map(int, re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", n).groups())
        print((a + c) // 2, (b + d) // 2); break
' "$1")
  if [ -n "$b" ]; then adb shell input tap $b; echo "tocou em '$1'"; else echo "não achei '$1'"; fi
}

adb root > /dev/null; adb wait-for-device # a tela das fontes não é aberta ao público; só o root a abre direto
adb install -r Mobile-BadWolfBeta.apk
adb shell dumpsys package com.google.android.webview | grep -m1 versionName

# a tela do filme, com o botão novo
adb shell am start -n $PKG/dev.guisousa.badwolf.mobile.ui.MainActivity > /dev/null
sleep 12; tap_text "Continuar sem conta"
sleep 20; tap_text "Detalhes"
sleep 6; foto 01-detalhes
tap_text "Fontes da web"; sleep 2; foto 02-lista

n=2
for f in superflix pomfy videasy vidfast vidcore; do
  n=$((n+1))
  adb logcat -c
  adb shell am start -S -n $PKG/$TELA --es fonte $f --el tmdb 27205 --ei temporada -1 --ei episodio -1 > /dev/null
  sleep 15; foto "$(printf %02d $n)-$f-a"
  read -r W H < <(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+' | tr x ' ')
  # tela deitada: a largura passa a ser o lado maior
  for i in 1 2 3; do adb shell input tap $((H/2)) $((W/2)); sleep 2; done
  sleep 10; foto "$(printf %02d $n)-$f-b"
  topo=$(adb shell dumpsys activity activities | grep -m1 -E 'ResumedActivity')
  if echo "$topo" | grep -q WebPlayerActivity; then r="continua no app"; else r="SAIU DO APP: $topo"; fi
  j=$(adb logcat -d -s FontesWeb | grep -c 'janela bloqueada'); s=$(adb logcat -d -s FontesWeb | grep -c 'saída bloqueada')
  p=$(adb logcat -d -s FontesWeb | grep -c 'página pronta')
  echo "$f: $r | página pronta: $p | janelas bloqueadas: $j | saídas bloqueadas: $s"
  adb logcat -d -s chromium | grep -iE 'refused|sandbox|ERR_' | cut -c1-160 | sort -u | head -4
done | tee "$OUT/resultado.txt"
adb logcat -d -b crash | tail -20
! grep -q "SAIU DO APP" "$OUT/resultado.txt"
