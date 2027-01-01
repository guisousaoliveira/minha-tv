#!/usr/bin/env python3
"""
Publica só o que mudou. Cada versão no GitHub continua com TODOS os arquivos (os links do site baixam sempre da mais
recente), mas o que não mudou é o mesmo arquivo da versão anterior, com a versão dele.

  publicar.py plano [--tudo]                 o que mudou desde a última versão publicada (vira saída do workflow)
  publicar.py juntar NUMERO NOVOS SAIDA      junta os arquivos novos aos da última versão e escreve SAIDA/notas.md
                                             (lê na variável PLANO o que o "plano" decidiu)

A versão de cada arquivo vai num comentário escondido das notas (<!-- versoes {...} -->): é por ele que cada app sabe
se saiu novidade para ele (UpdaterCore.kt e o Atualizador dos app.js). Sem isso, o app avisaria para sempre.
"""
import json, os, re, shutil, subprocess, sys

GRADLE = ["build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle/", "gradlew"]
ICONES = ["desktop/src/main/resources/icone.ico", "desktop/src/main/resources/logo_lobo_vazado.png"]
SO_LG = ["instalador/nucleo/FluxoLg.cs", "instalador/nucleo/Componente.cs"]
SO_PC = ["instalador/nucleo/FluxoWindows.cs"]

# parte: (nome para as notas, arquivos publicados, caminhos que mexem nela, exceções)
PARTES = {
    "tv": ("Android TV", ["MinhaTV.apk"], ["app/", "core/", "keystore/"] + GRADLE, []),
    "celular": ("Celular", ["Mobile-BadWolfTV.apk"], ["mobile/", "core/", "keystore/"] + GRADLE, ["mobile/src/beta/"]),
    "windows": ("Windows", ["BadWolfTV-Windows.exe"], ["desktop/", "core/", "instalador/"] + GRADLE, SO_LG),
    "lg": ("TV LG", ["BadWolfTV-LG.ipk"], ["webos/"], ["webos/samsung/"]),
    "samsung": ("TV Samsung", ["BadWolfTV-Samsung.wgt", "BadWolfTV-Samsung-Instalador.cmd"], ["webos/"], []),
    "esportes": ("LG só esportes", ["BadWolfEsportes-LG.ipk"], ["webos-esportes/"], []),
    # leva o app da LG dentro, então muda junto com ele
    "inst_lg": ("Instalador da LG", ["BadWolfTV-LG-Instalador.exe"], ["instalador/", "webos/"] + ICONES, SO_PC + ["webos/samsung/"]),
    "inst_samsung": ("Instalador da Samsung", ["BadWolfTV-Samsung-Instalador.exe"], ["instalador/"] + ICONES, SO_PC + SO_LG),
}
# testes e textos não mudam o que a pessoa recebe
NAO_CONTA = re.compile(r"(^|/)(teste|src/test)/|\.md$")
MARCA = re.compile(r"<!-- versoes (\{.*?\}) -->", re.S)


def mudou(arquivos):
    """As partes que precisam ser remontadas por causa destes arquivos."""
    conta = [a for a in arquivos if not NAO_CONTA.search(a)]
    return {p for p, (_, _, usa, menos) in PARTES.items()
            if any(a.startswith(tuple(usa)) and not a.startswith(tuple(menos) or ("\0",)) for a in conta)}


def versoes(notas, tag):
    """Versão de cada arquivo de uma publicação; nas antigas, sem a marca, vale a da publicação."""
    m = MARCA.search(notas or "")
    lidas = json.loads(m.group(1)) if m else {}
    return {a: lidas.get(a, tag.lstrip("v")) for _, nomes, _, _ in PARTES.values() for a in nomes}


def notas(todas, versao):
    novas = [n for n, arqs, _, _ in PARTES.values() if todas[arqs[0]] == versao]
    linhas = ["Mudou nesta versão: " + ", ".join(novas) + ".", ""]
    linhas += [f"- {n}: {todas[arqs[0]]}" for n, arqs, _, _ in PARTES.values()]
    return "\n".join(linhas) + "\n\n<!-- versoes " + json.dumps(todas, sort_keys=True) + " -->\n"


def rodar(*c):
    return subprocess.run(c, check=True, capture_output=True, text=True).stdout


def plano(tudo):
    base = json.loads(rodar("gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/releases/latest"))["tag_name"]
    arquivos = []
    if not tudo:
        try:
            arquivos = rodar("git", "diff", "--name-only", "--no-renames", base, "HEAD").splitlines()
        except subprocess.CalledProcessError as e:      # sem a etiqueta da última versão não dá para comparar
            print("não achei", base, e.stderr)
            tudo = True
    partes = set(PARTES) if tudo else mudou(arquivos)
    print(f"desde {base}: " + (", ".join(PARTES[p][0] for p in PARTES if p in partes) or "nada para remontar"))
    with open(os.environ.get("GITHUB_OUTPUT", os.devnull), "a") as f:
        for p in PARTES:
            print(f"{p}={'true' if p in partes else 'false'}", file=f)
        print(f"algo={'true' if partes else 'false'}\nbase={base}", file=f)


def juntar(numero, novos, saida):
    plano = json.loads(os.environ["PLANO"])
    base = plano["base"]
    versao = "1.0." + numero
    antiga = json.loads(rodar("gh", "api", f"repos/{os.environ['GITHUB_REPOSITORY']}/releases/tags/{base}"))
    todas = versoes(antiga["body"], base)
    os.makedirs(saida, exist_ok=True)
    achados = {f: os.path.join(raiz, f) for raiz, _, fs in os.walk(novos) for f in fs}
    for parte, (_, arqs, _, _) in PARTES.items():
        novo = plano[parte] == "true"
        for a in arqs:
            if novo:
                shutil.copy(achados[a], saida)      # faltou? para aqui, sem publicar pela metade
                todas[a] = versao
            else:
                subprocess.run(["gh", "release", "download", base, "-R", os.environ["GITHUB_REPOSITORY"], "-p", a, "-D", saida], check=True)
            print(f"{a}: {todas[a]}{'  (novo)' if novo else ''}")
    with open(os.path.join(saida, "notas.md"), "w", encoding="utf-8") as f:
        f.write(notas(todas, versao))


if __name__ == "__main__":
    if sys.argv[1] == "plano":
        plano("--tudo" in sys.argv)
    else:
        juntar(*sys.argv[2:5])
