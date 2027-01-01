#!/bin/bash
# Roda teste/tv-antiga.cjs em navegadores da época das TVs: Chrome 53 (LG de 2018) e 68 (LG de 2020), os dois juntos.
#   webos/teste/navegador-antigo.sh [pasta dos prints]       (Ubuntu, com sudo)
set -euo pipefail
aqui=$(cd "$(dirname "$0")" && pwd); prints=$(realpath -m "${1:-prints-antiga}"); t=$(mktemp -d); mkdir -p "$prints"
deb=http://archive.ubuntu.com/ubuntu/pool; crome=https://commondatastorage.googleapis.com/chromium-browser-snapshots/Linux_x64
pega() { curl -sfL --retry 4 --retry-all-errors -m 120 -o "$t/$2" "$1" && echo "$3  $t/$2" | sha256sum -c --quiet; }
(sudo apt-get update -qq && sudo apt-get install -y -qq xvfb unzip libgtk2.0-0 libdbus-glib-1-2 libnss3 libxss1 libasound2t64) > "$t/apt.txt" 2>&1 &
esperar=($!)
pega $crome/403385/chrome-linux.zip c53.zip 540ba7522b994c01e69f61db0b3a63a8ed6182ddcb68741f4868de2109b73e90 & esperar+=($!)
pega $crome/561736/chrome-linux.zip c68.zip d02b17db407910b08cd57602017e03455e09c08c545757606d8ae10623cd17ca & esperar+=($!)
# o Chrome 53 cai com as bibliotecas de texto de hoje: usa as de 2016
pega $deb/main/p/pango1.0/libpango-1.0-0_1.38.1-1_amd64.deb a.deb 12ca57a7373322901a4de8ceb1df7ab37407c2deff753750bba10922eccefbd6 & esperar+=($!)
pega $deb/main/p/pango1.0/libpangocairo-1.0-0_1.38.1-1_amd64.deb b.deb 9911adbd5643345691a499335afe582a128c3e1959e555054c7d0feb07a8e29c & esperar+=($!)
pega $deb/main/p/pango1.0/libpangoft2-1.0-0_1.38.1-1_amd64.deb c.deb 1d506e57562ffbdbf1c96d20d9ae6074595024fb52165bb6b81242a313575f58 & esperar+=($!)
pega $deb/main/h/harfbuzz/libharfbuzz0b_1.0.1-1build2_amd64.deb d.deb 6fbcdbf2289a78a9f2901128383db5ea87c5cf160b2febbffac65c8e09c4f2f8 & esperar+=($!)
pega $deb/universe/g/gconf/libgconf-2-4_3.2.6-7ubuntu2_amd64.deb e.deb ad86a4ee82b2631dab97d16736580f03108524a8040a790a6ef8b20cbd358be4 & esperar+=($!)
for p in "${esperar[@]}"; do wait "$p" || { tail -5 "$t/apt.txt"; echo "não deu para baixar os navegadores antigos"; exit 1; }; done
for v in 53 68; do mkdir "$t/$v"; unzip -qo "$t/c$v.zip" -d "$t/$v"; done
for d in a b c d e; do dpkg-deb -x "$t/$d.deb" "$t/libs"; done

# cada navegador em paralelo; a segunda tentativa é para tropeço de rede, não esconde defeito do app (falharia de novo)
roda() {
  for vez in 1 2; do
    if env ${2:+LD_LIBRARY_PATH=$2} CHROME="$t/$1/chrome-linux/chrome" timeout 150 xvfb-run -a -s "-screen 0 1920x1080x24" node "$aqui/tv-antiga.cjs" "$prints/chrome$1" > "$t/$1.txt" 2>&1; then return 0; fi
  done
  return 1
}
roda 53 "$t/libs/usr/lib/x86_64-linux-gnu" & p53=$!
roda 68 "" & p68=$!
falhou=0; wait $p53 || falhou=1; wait $p68 || falhou=1
cat "$t/53.txt"; echo; cat "$t/68.txt"
exit $falhou
