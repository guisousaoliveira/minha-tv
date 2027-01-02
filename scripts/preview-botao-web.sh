#!/usr/bin/env bash
# O botão "Fontes da web" em todo título: no que só toca pelo Fenix, no que o catálogo não sabe o código do TMDB, e no
# aviso do player quando nenhuma fonte do app abre.
set -u
source "$(dirname "$0")/celular-virtual.sh"

adb root > /dev/null; adb wait-for-device
adb install -r Mobile-BadWolfBeta.apk
adb shell settings put secure immersive_mode_confirmations confirmed
abrir 12; foto 00-abriu; tap_text "Continuar sem conta"; sleep 20; foto 00-inicio

# fora do catálogo, com fonte do Fenix: antes só aparecia o Assistir
n=1
for f in "duna%sparte%str|Duna: Parte Três" "vingadores%sdouto|Vingadores: Doutor Destino"; do
  buscar "${f%%|*}" "${f##*|}"; foto "0$n-${f%%%*}"
  certo "${f##*|}: tem o botão" "naTela 'Fontes da web' || naTela 'Assistir pela web'"
  naTela 'text="Assistir"' && echo "     (com fonte do app também)"
  tap_text "web"; sleep 4; foto "0$n-${f%%%*}-tocou"
  certo "${f##*|}: abre a escolha da fonte ou o aviso" "naTela 'Vidnest' || naTela 'Continuar pela web'"
  abrir 15; n=$((n+1))
done

# do catálogo, com o código do TMDB: continua como era
buscar "interestela" "Interestelar"; foto 03-interestelar
certo "Interestelar: tem o botão" "naTela 'Fontes da web'"
certo "Interestelar: não pergunta qual é" "! naTela 'Na web:'"

# sem internet nenhuma fonte abre: o player tem que oferecer a web
adb shell svc wifi disable; adb shell svc data disable; sleep 3
tap_text "Assistir"
for i in $(seq 1 14); do naTela 'Não abriu' && break; sleep 8; done
foto 04-nao-abriu
certo "o player avisa que não abriu" "naTela 'Não abriu'"
certo "e oferece a web" "naTela 'Assistir pela web'"
adb shell svc wifi enable; adb shell svc data enable; sleep 12
tap_text "Assistir pela web"; sleep 15; foto 05-abriu-pela-web
certo "abriu o player da web" "frente WebPlayerActivity"

# do catálogo, sem o código do TMDB
abrir 15
tap_text "Buscar"; sleep 3; tap_text "Buscar filmes"; sleep 1
adb shell input text "a%scasa%sda%sarvor"; sleep 10; adb shell input keyevent BACK; sleep 1; foto 06-busca-sem-codigo
tap_text "A Casa da Árvore"; sleep 10; foto 07-sem-codigo
certo "sem código: tem o botão" "naTela 'Fontes da web' || naTela 'pela web'"
tap_text "web"; sleep 5; foto 08-sem-codigo-tocou

adb logcat -d -b crash | tail -20
certo "o app não fechou sozinho" "! adb logcat -d -b crash | grep -q $PKG"
echo "falhas: $falhas"; [ $falhas = 0 ]
