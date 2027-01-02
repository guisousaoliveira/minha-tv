#!/usr/bin/env bash
# O que os roteiros do celular virtual usam: tocar pelo texto, tirar foto, conferir. Entra com "source".
OUT=previews
mkdir -p "$OUT"
PKG=dev.guisousa.badwolf.mobile.beta
falhas=0
# se o celular virtual cair, o adb espera por ele para sempre: desiste e termina com erro
adb() { timeout 90 env adb "$@"; }
vivo() { adb get-state > /dev/null 2>&1 || { echo "o celular virtual caiu"; exit 1; }; }
certo() { if eval "$2"; then echo "ok   $1"; else echo "ERRO $1"; falhas=$((falhas+1)); fi; }
naTela() { adb shell 'rm -f /sdcard/tela.xml; uiautomator dump /sdcard/tela.xml' > /dev/null 2>&1; adb exec-out cat /sdcard/tela.xml | grep -qi "$1"; }
frente() { adb shell dumpsys activity activities | grep -m1 -E 'ResumedActivity' | grep -q "$1"; }
guardadas() { adb shell cat /data/data/$PKG/shared_prefs/fontes.xml | grep -oE 'name="ult:[^"]*"'; }
foto() { adb exec-out screencap -p > "$OUT/$1.png"; }
# toca no elemento com esse texto (primeiro o que é igual, depois o que contém)
tap_text() {
  local b
  for vez in 1 2 3; do
    adb shell 'rm -f /sdcard/tela.xml; uiautomator dump /sdcard/tela.xml' > /dev/null 2>&1
    adb exec-out cat /sdcard/tela.xml > /tmp/tela.xml
    b=$(python3 -c '
import html, re, sys
xml = open("/tmp/tela.xml", encoding="utf-8", errors="replace").read()
alvo, nos = sys.argv[1].lower(), []
for n in re.findall(r"<node [^>]*>", xml):
    t = [html.unescape(x).lower() for x in re.findall(r" (?:text|content-desc)=\"([^\"]*)\"", n)]
    c = re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", n)
    if c and any(alvo in x for x in t): nos.append((alvo not in t, list(map(int, c.groups()))))
if nos:
    a, b, c, d = min(nos, key=lambda x: x[0])[1]
    print((a + c) // 2, (b + d) // 2)
' "$1")
    [ -n "$b" ] && { adb shell input tap $b; echo "tocou em '$1'"; return; }
    sleep 2
  done
  echo "não achei '$1'"
  # a primeira vez diz o que havia na tela: a leitura pode ter falhado, e não o app
  [ -n "${contei:-}" ] && return; contei=1; foto nao-achei
  echo "leitura: $(adb shell uiautomator dump /sdcard/tela.xml 2>&1 | tail -1)"; cp /tmp/tela.xml "$OUT/nao-achei.xml"
  echo "textos: $(grep -oE ' text="[^"]+"' /tmp/tela.xml | head -20 | tr '\n' ' ')"
  adb shell dumpsys activity activities | grep -m2 -E 'ResumedActivity'
  adb logcat -d | grep -E "AndroidRuntime|ANR in|FATAL|not responding" | tail -20
}
# às vezes o celular virtual recém-ligado ignora o pedido de abrir: tenta de novo e, se não for, mostra o motivo
abrir() {
  local saida
  for vez in 1 2 3; do
    vivo; saida=$(adb shell am start -W -S -n $PKG/dev.guisousa.badwolf.mobile.ui.MainActivity 2>&1); sleep "$1"
    frente "$PKG" && return
    echo "o app não está na frente (vez $vez): $saida"
    adb shell dumpsys activity activities | grep -m2 -E 'ResumedActivity'; echo "processo: $(adb shell pidof $PKG)"
  done
  adb logcat -d | grep -E "AndroidRuntime|ActivityTaskManager|ActivityManager|$PKG" | tail -40
  foto nao-abriu-o-app; echo "o app não abriu"; exit 1
}
# $1 = o que digitar (incompleto, para o campo não ser confundido com o resultado), $2 = o resultado
buscar() {
  tap_text "Buscar"; sleep 3; tap_text "Buscar filmes"; sleep 1
  adb shell input text "$1"; sleep 9; adb shell input keyevent BACK; sleep 1; tap_text "$2"; sleep 9
}
