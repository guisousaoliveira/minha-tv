#!/usr/bin/env bash
# Abre o app numa TV Android virtual e tira prints das telas principais.
# Usa só canais abertos e gratuitos (iptv-org) para ter conteúdo na tela.
set -u
OUT=previews
mkdir -p "$OUT"
n=0
shot() { n=$((n+1)); sleep "${2:-2}"; adb exec-out screencap -p > "$OUT/$(printf %02d $n)-$1.png"; echo "print $n: $1"; }
key() { for k in "$@"; do adb shell input keyevent "$k"; sleep 0.6; done; }

adb install -r MinhaTV.apk
adb shell am start -n dev.guisousa.minhatv/.ui.MainActivity
shot boas-vindas 10

# coloca uma lista de teste pelo mesmo formulário que o celular usa
adb forward tcp:8765 tcp:8765
for u in https://iptv-org.github.io/iptv/countries/br.m3u https://iptv-org.github.io/iptv/languages/por.m3u https://iptv-org.github.io/iptv/countries/pt.m3u; do
  curl -s -m 20 --data-urlencode "url=$u" http://127.0.0.1:8765/ > /dev/null || echo "falhou ao enviar $u"
  sleep 3
done
shot importando 15
shot inicio 60

# Início: desce para o primeiro cartão e testa o fim da fileira
key KEYCODE_DPAD_DOWN
shot inicio-cartao
key KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT
shot inicio-fim-da-fileira

# Player: abre o canal, mostra a barra, anda nos botões
key KEYCODE_DPAD_CENTER
shot player-carregando 3
shot player 15
key KEYCODE_DPAD_CENTER
shot player-barra 1
adb shell input keyevent KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT
shot player-barra-botoes 1
adb shell input keyevent KEYCODE_DPAD_CENTER
shot player-painel-canais 2
key KEYCODE_BACK
key KEYCODE_DPAD_CENTER
key KEYCODE_BACK
shot player-sem-barra 1
key KEYCODE_DPAD_RIGHT
shot player-info 1
key KEYCODE_BACK KEYCODE_BACK
shot volta-inicio 3

# Ao vivo
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done
key KEYCODE_DPAD_LEFT KEYCODE_DPAD_LEFT KEYCODE_DPAD_LEFT KEYCODE_DPAD_RIGHT
shot ao-vivo 4
key KEYCODE_DPAD_DOWN
shot ao-vivo-categoria
key KEYCODE_DPAD_RIGHT
shot ao-vivo-canal

# Eventos (jogos de futebol): hoje e próximos
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done
key KEYCODE_DPAD_RIGHT
shot eventos 12
# com jogo hoje o ▼ cai no jogo e o ▲ volta ao filtro; sem jogo ele já cai no filtro (o ▲ subiria para o menu)
adb exec-out uiautomator dump /dev/tty 2>/dev/null | grep -q "Nenhum jogo importante hoje" && sem_jogo=1 || sem_jogo=0
echo "sem jogo hoje: $sem_jogo"
key KEYCODE_DPAD_DOWN
[ "$sem_jogo" = 1 ] || key KEYCODE_DPAD_UP
key KEYCODE_DPAD_RIGHT KEYCODE_DPAD_CENTER
shot eventos-proximos 8
key KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN
shot eventos-jogo 4

# Ajustes
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done
key KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT
shot ajustes 3

# Conta que saiu sozinha: guarda uma sessão inventada, o servidor recusa e o app tem que avisar
adb root > /dev/null 2>&1; adb wait-for-device
adb shell am force-stop dev.guisousa.minhatv
dados=/data/data/dev.guisousa.minhatv
adb shell "dono=\$(stat -c %u $dados); mkdir -p $dados/shared_prefs; echo '<map><string name=\"user_id\">teste</string><string name=\"refresh\">sessao-inventada</string><string name=\"nome\">visitante</string><boolean name=\"boas_vindas_vistas\" value=\"true\" /></map>' > $dados/shared_prefs/conta.xml; chown -R \$dono:\$dono $dados/shared_prefs; restorecon -R $dados/shared_prefs" || echo "sem root: não deu para testar o aviso da conta"
adb shell am start -n dev.guisousa.minhatv/.ui.MainActivity
shot conta-saiu 25
key KEYCODE_DPAD_CENTER
shot conta-entrar-de-novo 5
adb logcat -d -t 400 '*:E' > "$OUT/erros.txt" || true
adb logcat -d -s MinhaTV:I > "$OUT/minhatv-log.txt" || true
