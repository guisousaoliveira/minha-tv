#!/usr/bin/env bash
# Título que não está no app: o aviso, o botão da web, o modal, a troca de fonte e o player. Confere também que a última
# fonte fica guardada e que o "Continuar assistindo" volta nela.
set -u
OUT=previews
mkdir -p "$OUT"
PKG=dev.guisousa.badwolf.mobile.beta
falhas=0
certo() { if eval "$2"; then echo "ok   $1"; else echo "ERRO $1"; falhas=$((falhas+1)); fi; }
naTela() { adb shell uiautomator dump /sdcard/tela.xml > /dev/null 2>&1; adb exec-out cat /sdcard/tela.xml | grep -qi "$1"; }
frente() { adb shell dumpsys activity activities | grep -m1 -E 'ResumedActivity' | grep -q "$1"; }
guardadas() { adb shell cat /data/data/$PKG/shared_prefs/fontes.xml | grep -oE 'name="ult:[^"]*"'; }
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

adb root > /dev/null; adb wait-for-device
adb install -r Mobile-BadWolfBeta.apk
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell am start -n $PKG/dev.guisousa.badwolf.mobile.ui.MainActivity > /dev/null
sleep 12; tap_text "Continuar sem conta"; sleep 20

# filme do catálogo: toca no app, o botão continua branco, e a fonte que tocou fica guardada
tap_text "Detalhes"; sleep 6; foto 01-no-app
certo "título do app não mostra o aviso" "! naTela 'Não disponível no app'"
tap_text "Assistir"; sleep 25; foto 02-no-app-tocando
adb shell input keyevent BACK; sleep 2; adb shell input keyevent BACK; sleep 2
guardadas; certo "a fonte do app ficou guardada" "guardadas | grep -q 'ult:v2:[fe]:'"
certo "sem o endereço da fonte" "! guardadas | grep -q http"
naTela 'Buscar' || { adb shell input keyevent BACK; sleep 2; }

# série que não está no catálogo
tap_text "Buscar"; sleep 3; tap_text "Buscar filmes"; sleep 1
adb shell input text "corner%sgas"; sleep 8; adb shell input keyevent BACK; sleep 1; tap_text "Corner Gas"; sleep 9; foto 03-fora-do-app
certo "aviso de que não está no app" "naTela 'Não disponível no app'"
certo "o botão diz que é pela web" "naTela 'pela web'"
tap_text "E1 pela web"; sleep 3; foto 04-modal
certo "o modal explica" "naTela 'Esta série não está no app'"
tap_text "Trocar"; sleep 3; foto 05-trocar
tap_text "Vidnest"; sleep 3; foto 06-modal-trocado
certo "a fonte escolhida voltou para o modal" "naTela 'Vidnest'"
tap_text "Não mostrar"; sleep 1; foto 07-marcado
tap_text "Continuar pela web"; sleep 1; foto 08-abrindo
sleep 29; foto 09-nao-esta-tocando
certo "abriu dentro do app" "frente WebPlayerActivity"
certo "oferece a próxima fonte" "naTela 'Não está tocando'"
tap_text "Fechar"; sleep 1; foto 10-fechou
certo "o recado fecha" "! naTela 'Não está tocando'"
# dá o play no player do site e deixa tocar mais de 1 minuto
read -r W H < <(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+' | tr x ' ')
for i in 1 2 3 4; do adb shell input tap $((H/2)) $((W/2)); sleep 3; adb logcat -d -s FontesWeb | grep -q 'tocando:' && break; done
sleep 75; foto 11-tocando; adb logcat -d -s FontesWeb | tail -5
adb shell input keyevent BACK; sleep 3; foto 12-voltou
guardadas; certo "a fonte da web ficou guardada" "guardadas | grep -q 'web:tv:.*vidnest'"
# de novo pelo botão: com o aviso dispensado, abre direto
tap_text "pela web"; sleep 6; certo "aviso dispensado: abre direto" "frente WebPlayerActivity"; foto 13-direto
adb shell input keyevent BACK; sleep 2; adb shell input keyevent BACK; sleep 2; adb shell input keyevent BACK; sleep 2
tap_text "Início"; sleep 4; adb shell input swipe 540 1700 540 900 400; sleep 3; foto 14-continuar
tap_text "Corner Gas"; sleep 4; adb shell input tap $((H/2)) $((W/2)); sleep 1; foto 15-continuou
certo "continuar assistindo abre o player" "frente WebPlayerActivity"
certo "na mesma fonte" "naTela 'Vidnest'"
adb logcat -d -b crash | tail -20
certo "o app não fechou sozinho" "! adb logcat -d -b crash | grep -q $PKG"
echo "falhas: $falhas"; [ $falhas = 0 ]
