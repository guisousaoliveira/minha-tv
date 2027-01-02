#!/usr/bin/env bash
# Os canais ao vivo nos players da web: o botão na aba Ao vivo e cada player, com toques no meio da tela (é o toque que
# faz o anúncio abrir outra janela). O app tem que continuar na frente; qual player tem imagem depende dos sites.
set -u
source "$(dirname "$0")/celular-virtual.sh"
TELA=dev.guisousa.badwolf.mobile.player.WebPlayerActivity

adb root > /dev/null; adb wait-for-device
adb install -r Mobile-BadWolfBeta.apk
adb shell settings put secure immersive_mode_confirmations confirmed
abrir 12; tap_text "Continuar sem conta"; sleep 20
tap_text "Ao vivo"; sleep 12; foto 01-aovivo
for c in SporTV ESPN "Globo SP" Premiere; do naTela 'Assistir pela web' && break; tap_text "$c"; sleep 6; done
foto 02-canal
certo "a aba Ao vivo mostra o botão" "naTela 'Assistir pela web'"
tap_text "Assistir pela web"; sleep 25; foto 03-abriu
certo "abriu o player da web" "frente WebPlayerActivity"
tap_text "Pela web"; sleep 3; foto 04-fontes
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 5; foto 05-voltou
certo "voltar cai no Ao vivo" "naTela 'Assistir pela web'"

read -r W H < <(adb shell wm size | tail -1 | grep -oE '[0-9]+x[0-9]+' | tr x ' ')
n=5; imagem=0
for c in "ESPN" "SporTV" "Premiere Clubes" "Globo SP"; do
  for f in embedtv redeflix reidosembeds nossoplayer cdnembed; do
    n=$((n+1)); vivo; adb logcat -c
    adb shell "am start -S -n $PKG/$TELA --es canal '$c' --es fonte canal-$f" > /dev/null
    sleep 10
    for i in 1 2; do adb shell input tap $((H/2)) $((W/2)); sleep 2; done
    for i in $(seq 1 8); do adb logcat -d | grep -q "canal com imagem" && break; sleep 2; done
    foto "$(printf %02d $n)-${c// /}-$f"
    if adb logcat -d | grep -q "canal com imagem: canal-$f"; then echo "IMAGEM   $c / $f"; imagem=$((imagem+1)); else echo "sem imagem   $c / $f"; fi
    certo "$c / $f: o app continua na frente" "frente WebPlayerActivity"
  done
done
echo "com imagem: $imagem"
certo "algum player tem imagem" "[ $imagem -gt 0 ]"

# canal que não tem player não pode fechar o app
adb shell "am start -S -n $PKG/$TELA --es canal 'Canal que nao existe'" > /dev/null; sleep 4
adb logcat -d -b crash | tail -20
certo "o app não fechou sozinho" "! adb logcat -d -b crash | grep -q $PKG"
echo "falhas: $falhas"; [ $falhas = 0 ]
