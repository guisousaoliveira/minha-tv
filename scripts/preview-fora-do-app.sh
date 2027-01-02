#!/usr/bin/env bash
# Título que não está no app: o aviso, o botão da web, o modal, a troca de fonte e o player. Confere também que a última
# fonte fica guardada e que o "Continuar assistindo" volta nela.
set -u
source "$(dirname "$0")/celular-virtual.sh"

adb root > /dev/null; adb wait-for-device
adb install -r Mobile-BadWolfBeta.apk
adb shell settings put secure immersive_mode_confirmations confirmed
abrir 12; tap_text "Continuar sem conta"; sleep 20

# filme do catálogo: toca no app, o botão continua branco, e a fonte que tocou fica guardada
buscar "interestela" "Interestelar"; foto 01-no-app
certo "título do app não mostra o aviso" "! naTela 'Não disponível no app'"
tap_text "Assistir"; sleep 25; foto 02-no-app-tocando
guardadas; certo "a fonte do app ficou guardada" "guardadas | grep -q 'ult:v2:[fe]:'"
certo "sem o endereço da fonte" "! guardadas | grep -q http"
abrir 15

# série que não está no catálogo
buscar "corner%sga" "Corner Gas"; foto 03-fora-do-app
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
certo "oferece a próxima fonte" "adb logcat -d -s FontesWeb | grep -q 'não começou'"
tap_text "Fechar"; sleep 1; foto 10-fechou
certo "o recado fecha" "! naTela 'Não está tocando'"
adb shell input keyevent BACK; sleep 3; foto 11-voltou
# de novo pelo botão: com o aviso dispensado, abre direto
tap_text "pela web"; sleep 6; certo "aviso dispensado: abre direto" "frente WebPlayerActivity"

# A última fonte. Só o 1Embed toca vídeo no celular virtual: toca nele, abre outro título em outra fonte (que vira a
# última escolhida) e confere que o "Continuar assistindo" volta no 1Embed.
certo "sem tocar, nada fica guardado" "! guardadas | grep -q 'web:'"
abrir 15; buscar "interestela" "Interestelar"
tap_text "Fontes da web"; sleep 3; tap_text "1Embed"; sleep 15
for i in 1 2 3; do adb logcat -d -s FontesWeb | grep -q 'tocando: 1embed' && break; adb shell input tap 1170 540; sleep 12; done
sleep 75; vivo; foto 12-tocando; adb logcat -d -s FontesWeb | grep 'tocando:' | tail -3
adb shell input keyevent BACK; sleep 3
guardadas; certo "a fonte da web ficou guardada" "guardadas | grep -q 'web:movie:157336|1embed\|web:movie:157336.*1embed'"
abrir 15; buscar "corner%sga" "Corner Gas"
adb logcat -c; tap_text "pela web"; sleep 12
adb shell input tap 1800 600; sleep 1; adb shell input tap 524 93; sleep 3; foto 13-folha-no-player
tap_text "Vidnest"; sleep 10
certo "trocou a fonte dentro do player" "adb logcat -d -s FontesWeb | grep -q 'página pronta: vidnest'"
abrir 15; foto 14-inicio
for i in 1 2 3; do naTela 'Continuar assistindo' && break; adb shell input swipe 540 1700 540 1100 400; sleep 2; done
foto 15-continuar; adb logcat -c; tap_text "Interestelar"; sleep 15; foto 16-continuou
certo "continuar assistindo abre o player da web" "frente WebPlayerActivity"
certo "na mesma fonte" "adb logcat -d -s FontesWeb | grep -q 'página pronta: 1embed'"
adb logcat -d -b crash | tail -20
certo "o app não fechou sozinho" "! adb logcat -d -b crash | grep -q $PKG"
echo "falhas: $falhas"; [ $falhas = 0 ]
