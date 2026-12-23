#!/usr/bin/env bash
# Conta que saiu sozinha: guarda uma sessão inventada, o servidor recusa e o app tem que avisar.
# Separado do preview.sh porque a imagem de Android TV não deixa escrever nos dados do app (não tem root).
set -u
OUT=previews
mkdir -p "$OUT"
APP=dev.guisousa.minhatv
shot() { sleep "$2"; adb exec-out screencap -p > "$OUT/$1.png"; echo "print: $1"; }

adb root; sleep 3; adb wait-for-device
for i in $(seq 1 30); do adb shell ping -c1 -W1 badwolf.pages.dev 2>&1 | grep -q '^PING' && break; sleep 2; done
adb install -r MinhaTV.apk
dados=/data/data/$APP
adb shell "dono=\$(stat -c %u $dados); mkdir -p $dados/shared_prefs; echo '<map><string name=\"user_id\">teste</string><string name=\"refresh\">sessao-inventada</string><string name=\"nome\">visitante</string><boolean name=\"boas_vindas_vistas\" value=\"true\" /></map>' > $dados/shared_prefs/conta.xml; chown -R \$dono:\$dono $dados/shared_prefs; restorecon -R $dados/shared_prefs"
adb shell am start -n $APP/.ui.MainActivity
shot conta-saiu 40
# sem isto a foto podia sair sem o aviso e ninguém notava
adb exec-out uiautomator dump /dev/tty 2>/dev/null | grep -q "Conta desconectada" && echo "aviso: apareceu" || { echo "::error::o aviso de conta desconectada não apareceu"; falhou=1; }
adb shell input keyevent KEYCODE_DPAD_CENTER
shot conta-entrar-de-novo 5
adb logcat -d -s MinhaTV:I AndroidRuntime:E > "$OUT/log.txt" || true
exit "${falhou:-0}"
