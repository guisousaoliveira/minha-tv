#!/usr/bin/env python3
"""Confere a regra do que remontar (publicar.py)."""
import publicar as p


def igual(nome, tem, esperado):
    assert tem == esperado, f"{nome}: {tem} (esperava {esperado})"
    print("ok  ", nome)


igual("só o app da LG/Samsung", p.mudou(["webos/src/app.js"]), {"lg", "samsung", "inst_lg"})
igual("só a Samsung", p.mudou(["webos/samsung/config.xml"]), {"samsung"})
igual("só o instalador da LG", p.mudou(["instalador/nucleo/FluxoLg.cs"]), {"inst_lg"})
igual("telas dos instaladores", p.mudou(["instalador/visual/Janela.cs"]), {"inst_lg", "inst_samsung", "windows"})
igual("só o celular", p.mudou(["mobile/src/main/AndroidManifest.xml"]), {"celular"})
igual("parte comum dos três", p.mudou(["core/src/main/kotlin/X.kt"]), {"tv", "celular", "windows"})
igual("lista de esportes", p.mudou(["webos-esportes/src/app.js"]), {"esportes"})
igual("testes, textos e automação não contam", p.mudou(["README.md", "webos/teste/a.cjs", "core/src/test/X.kt",
      "instalador/teste/testar.ps1", ".github/workflows/build.yml", "scripts/preview.sh"]), set())
antes = p.versoes(None, "v1.0.194")
igual("publicação antiga: todos na versão dela", set(antes.values()), {"1.0.194"})
n = p.notas({**antes, "BadWolfTV-LG.ipk": "1.0.200"}, "1.0.200")
igual("notas dizem o que mudou", n.splitlines()[0], "Mudou nesta versão: TV LG.")
depois = p.versoes(n, "v1.0.200")
igual("ida e volta", (depois["BadWolfTV-LG.ipk"], depois["MinhaTV.apk"]), ("1.0.200", "1.0.194"))
