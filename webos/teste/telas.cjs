/*
 * Abre o app no navegador como se fosse a TV, anda com as setas e guarda uma foto de cada tela.
 *   node teste/telas.cjs [pasta dos prints]              dados de mentira (teste/falso.cjs)
 *   TMDB_REAL=1 node teste/telas.cjs [pasta]             capas e fichas de verdade, catálogo de mentira
 *   REAL=1 node teste/telas.cjs [pasta]                  catálogo e TMDB de verdade (as chaves vêm do build)
 * Sai com erro se o app der algum erro de JavaScript.
 */
let chromium;
try { chromium = require("playwright").chromium; } catch (e) { chromium = require("playwright-core").chromium; }
const path = require("path"), fs = require("fs"), http = require("http");
const saida = path.resolve(process.argv[2] || "prints");
const DIST = path.join(__dirname, "..", process.env.SAMSUNG ? "dist-samsung" : "dist");
const REAL = !!process.env.REAL;
const cfg = JSON.parse(/\{.*\}/.exec(fs.readFileSync(path.join(DIST, "config.js"), "utf8"))[0]);
const TIPO = { html: "text/html", js: "text/javascript", css: "text/css", png: "image/png", woff2: "font/woff2", json: "application/json" };
(async () => {
  fs.mkdirSync(saida, { recursive: true });
  const srv = http.createServer((q, r) => {
    const f = path.join(DIST, path.normalize(q.url.split("?")[0] === "/" ? "/index.html" : q.url.split("?")[0]));
    if (!fs.existsSync(f)) { r.writeHead(404); r.end(); return; }
    r.writeHead(200, { "content-type": TIPO[f.split(".").pop()] || "application/octet-stream" });
    r.end(fs.readFileSync(f));
  }).listen(0);
  // como na TV: o app instalado fala com qualquer servidor e o vídeo toca sem clique
  const nav = await chromium.launch(Object.assign({ args: ["--disable-web-security", "--autoplay-policy=no-user-gesture-required"] }, process.env.CANAL ? { channel: process.env.CANAL } : {}));
  // Sem a chave no build, o teste lê o catálogo de verdade se identificando como o app Android (mesma linha do :core)
  const UA_APP = (/UA = "([^"]+)"/.exec(fs.readFileSync(path.join(__dirname, "../../core/src/main/kotlin/dev/guisousa/minhatv/core/CatalogoCore.kt"), "utf8")) || [])[1];
  const semChave = REAL && !cfg.token;
  const erros = [];
  const T = { C: "ArrowUp", B: "ArrowDown", E: "ArrowLeft", D: "ArrowRight", OK: "Enter", V: "Escape" };
  /** Cada roteiro roda na sua página, todos ao mesmo tempo. */
  const roteiro = async (letra, f) => {
    if (process.env.SO && process.env.SO.indexOf(letra) < 0) return;
    const page = await (await nav.newContext({ viewport: { width: 1920, height: 1080 } })).newPage();
    page.on("pageerror", (e) => erros.push(letra + ": " + e.message + "\n" + (e.stack || "").split("\n").slice(1, 4).join("\n")));
    if (semChave) await page.route(/^https:\/\/badwolf\.pages\.dev\/teste\/app\/v2\//, (r) =>
      r.continue({ url: r.request().url().replace("/teste/app/", "/app/"), headers: Object.assign({}, r.request().headers(), { "user-agent": UA_APP }) }));
    if (!REAL) await require("./falso.cjs").preparar(page, { semTmdb: !!process.env.SEM_TMDB, chaveTmdb: cfg.tmdb }); else await require("./falso.cjs").jogos(page);
    let n = 0;
    const ir = async (s) => { for (const k of s.split(" ")) { await page.keyboard.press(T[k] || k); await page.waitForTimeout(140); } };
    const foto = async (nome, ms, real) => {
      await page.waitForTimeout((REAL && real) || (process.env.TMDB_REAL && real && Math.min(real, 5000)) || ms || 800);
      await page.screenshot({ path: path.join(saida, letra + String(++n).padStart(2, "0") + "-" + nome + ".jpg"), type: "jpeg", quality: 82 });
      console.log(letra + " " + nome + " | foco: " + await page.evaluate(() => { const f = window.BadWolf.Foco.atual; return f ? f.className + " “" + (f.getAttribute("aria-label") || f.textContent).slice(0, 40) + "”" : "-"; }));
    };
    const aba = async (id) => { await page.evaluate((i) => { const b = window.BadWolf; while (b.Telas.pilha.length > 1) b.Telas.voltar(); b.Foco.definir(b.Nav.item(i)); }, id); await page.waitForTimeout(700); };
    // Samsung: o mínimo do sistema dela para o app achar que está na TV
    if (process.env.SAMSUNG) await page.addInitScript(() => { window.teclasPedidas = []; window.tizen = { tvinputdevice: { registerKey: (k) => window.teclasPedidas.push(k) }, application: { getCurrentApplication: () => ({ exit: () => { window.saiu = true; } }) } }; });
    await page.addInitScript((o) => { if (o.t) localStorage.setItem("bw.token", JSON.stringify(o.t)); if (o.v) localStorage.setItem("bw.viu_conta", "1"); }, { t: REAL && !semChave ? "" : "teste", v: letra !== "a" });
    await page.goto("http://localhost:" + srv.address().port + "/");
    try {
      await page.waitForFunction(() => window.BadWolf && window.BadWolf.Nav.el, null, { timeout: 70000 }).catch(async () => {
        const tela = await page.evaluate(() => document.body.innerText.trim().slice(0, 200));
        await foto("nao-abriu", 100);
        throw new Error("o app não abriu; na tela: " + tela);
      });
      await f({ page, ir, foto, aba }); } catch (e) { erros.push(letra + ": " + e.message); await page.screenshot({ path: path.join(saida, letra + "-ERRO.jpg"), type: "jpeg" }).catch(() => {}); }
  };
  await Promise.all([
    roteiro("a", async ({ page, ir, foto, aba }) => {
      await foto("boas-vindas", 1500);
      await ir("OK"); await foto("inicio", 1800, 6000);
      await ir("B"); await foto("inicio-top10");
      await ir("D D B B"); await foto("inicio-fileira", 900, 3000);
      await aba("filmes"); await foto("filmes", 1200, 5000);
      await page.evaluate(() => window.BadWolf.Nav.entrar()); await ir("B D D OK"); await foto("filmes-genero", 1200, 4000);
      await ir("B B B B D"); await foto("filmes-grade", 900, 3000);
      await aba("series"); await ir("B B B B"); await foto("series-fileira", 900, 4000);
    }),
    roteiro("b", async ({ page, ir, foto }) => {
      const abrir = (t) => page.evaluate((tipo) => { const C = window.BadWolf.Cat, m = tipo === "s" ? C.seriePorId : C.filmePorId; window.BadWolf.abrirItem(window.BadWolf.itemDoCard(((tipo === "s" ? Object.values(m).filter((x) => x.nt === 3 && C.serieTmdb[x.id]) : Object.values(m).filter((x) => x.a >= 2024 && C.filmeTmdb[x.id]))[0]) || Object.values(m)[0])); }, t);
      await page.waitForTimeout(REAL ? 5000 : 800);
      await abrir("f"); await foto("filme", 1200, 5000);
      if (REAL) console.log("b nomes fora do alfabeto latino: " + await page.evaluate(() => JSON.stringify(Array.from(document.querySelectorAll(".pes")).map((e) => e.textContent).filter((x) => /[^\u0000-\u024f]/.test(x)))));
      await ir("B"); await foto("filme-elenco"); await ir("B"); await foto("filme-parecidos"); await ir("V");
      await abrir("s"); await foto("serie", 1200, 5000);
      await ir("B"); await foto("serie-temporadas"); await ir("B D"); await foto("serie-episodios", 800, 2500);
      await ir("OK"); await foto("player", 1200, 12000);
      await ir("V"); await foto("player-fechado", 400); await ir("OK"); await ir("D OK OK"); await foto("player-mais-10", 300);
      await page.waitForTimeout(900); await ir("B D D D"); await foto("player-barra", 250);
      await ir("B"); await foto("player-pilulas", 900); await ir("OK"); await foto("player-episodios", 500); await ir("V");
      const pilula = (t) => page.evaluate((x) => { const b = window.BadWolf, e = Array.from(document.querySelectorAll(".bp")).filter((n) => n.textContent === x)[0]; if (!e) throw new Error("sem a pílula " + x); b.Foco.definir(e); }, t);
      for (const t of ["Fonte", "Tela", "Velocidade", "Dublado"]) { if (REAL && t === "Dublado" && !(await page.evaluate(() => { window.BadWolf.Telas.topo().ponteiro(); return Array.from(document.querySelectorAll(".bp")).some((n) => n.textContent === "Dublado"); }))) continue; // título com uma versão só
        await ir("OK"); await pilula(t); await ir("OK"); await foto("player-" + t.toLowerCase(), 400); if (t === "Velocidade") await ir("B OK"); else if (t === "Dublado") await ir("B OK"); else await ir("V"); }
      await foto("player-legendado", 1500, 9000); await ir("E"); await foto("player-pulo", 250); await ir("V V");
      if (!REAL) {
        const vel = await page.evaluate(() => document.querySelector("video").playbackRate);
        if (vel !== 1.25) throw new Error("a velocidade não mudou: " + vel);
        await page.waitForTimeout(800);
        await page.evaluate(() => { const v = document.querySelector("video"); v.currentTime = v.duration - 0.4; });
        await foto("player-proximo", 1500); await ir("OK"); await foto("player-proximo-abriu", 1500);
        const ep = await page.evaluate(() => window.BadWolf.Player.item.ep); if (ep !== "T1 E3") throw new Error("devia estar no T1 E3, está no " + ep);
      }
      await page.evaluate(() => { const b = window.BadWolf; for (let i = 0; i < 6 && b.Telas.topo().tecla; i++) b.Telas.voltar(); });
      await foto("serie-voltou", 900, 2500);
      await ir("V");
      await page.evaluate(() => window.BadWolf.abrirItem({ id: 1400, tipo: "tv", titulo: "Título de fora", generos: [18], nota: 7, data: "2020-01-01", ano: "2020", sinopse: "Sinopse do título que não está no catálogo.", poster: null, fundo: null }));
      await foto("fora-do-catalogo", 1200, 4000);
    }),
    roteiro("c", async ({ page, ir, foto, aba }) => {
      await aba("aovivo"); await foto("aovivo", 900, 3000);
      await ir("B D B"); await foto("canal");
      await ir("OK"); await foto("previa", 1500, 12000);
      await ir("OK"); await foto("cheia", 1000, 3000);
      await ir("B"); await foto("zap", 300); await foto("zapou", 2000, 9000);
      await ir("OK"); await foto("cheia-botoes", 400); await ir("B"); await foto("cheia-pilulas", 300); await ir("OK"); await foto("cheia-canais", 500); await ir("V");
      if (!REAL) {
        await page.evaluate(() => { const P = window.BadWolf.Player; P.canalAtual.f = [{ u: "https://exemplo.invalid/quebrado.webm", q: "HD" }]; P.comecar(P.canalAtual.f, true); });
        await foto("erro", 1500); await ir("D OK"); await foto("erro-canais", 400); await ir("V"); await foto("erro-voltou", 400); await ir("OK"); await page.waitForTimeout(1200); await ir("D OK B OK"); await foto("erro-outro-canal", 1500);
      }
      await ir("V"); await ir("V"); await foto("volta", 900);
      await ir("V"); await foto("sem-previa", 500);
      await ir("V B B"); await foto("grupo", 900); await ir("V"); await foto("menu", 500);
    }),
    roteiro("d", async ({ page, ir, foto, aba }) => {
      await aba("eventos"); await foto("eventos", 7000, 12000);
      await ir("B"); await foto("jogo", 500); await ir("OK"); await foto("canais", 700);
      await page.evaluate(() => { const b = window.BadWolf; b.Foco.definir(document.querySelectorAll(".cabv .pil")[1]); });
      await foto("proximos", 7000, 12000); await ir("B B OK"); await foto("proximos-jogo", 600);
    }),
    roteiro("e", async ({ page, ir, foto, aba }) => {
      await aba("busca"); await foto("busca", 900, 3000);
      await ir("B OK"); if (REAL) for (const c of "vatar") await page.keyboard.press(c); else await ir("D D D OK");
      await foto("resultado", 1500, 4000); await ir("D D D D D D B"); await foto("resultado-foco", 700);
      await page.evaluate(() => { const U = window.BadWolf.Usuario, C = window.BadWolf.Cat; Object.keys(C.filmePorId).slice(0, 9).forEach((i) => U.trocarFav("f:" + i)); Object.keys(C.seriePorId).slice(0, 5).forEach((i) => U.trocarFav("s:" + i)); C.canais.slice(0, 5).forEach((c) => U.trocarFav("c:" + c.id)); U.salvarProgresso("f:" + Object.keys(C.filmePorId)[2], { pos: 1800, dur: 6000, em: Date.now() }); });
      await aba("lista"); await foto("lista"); await ir("B B B B"); await foto("lista-grade");
      await aba("ajustes"); await foto("ajustes"); await ir("B D B"); await foto("ajustes-linha");
      await page.evaluate(() => window.BadWolf.Nav.esquecer()); await aba("inicio"); await page.waitForTimeout(1500); await ir("B B B"); await foto("continuar", 1200, 3000);
    }),
    // conta: o que está no site aparece aqui, o que muda aqui vai para o site e o que foi tirado lá sai daqui
    REAL ? null : roteiro("f", async ({ page, ir, foto, aba }) => {
      const { conta } = require("./falso.cjs"), h = (min) => new Date(Date.now() - min * 60000).toISOString();
      const certo = (x, t) => { if (!x) throw new Error("conta: " + t); console.log("f ok: " + t); };
      const T = (i, tipo) => page.evaluate((o) => { const C = window.BadWolf.Cat; return String(o[1] === "tv" ? C.serieTmdb[101 + o[0]] : C.filmeTmdb[1 + o[0]]); }, [i, tipo]);
      const [f0, f1, f2, f3, s0] = [await T(0), await T(1), await T(2), await T(3), await T(0, "tv")];
      const wp = (id, tipo, pos, min, t, e) => ({ id: "w" + id, user_id: "u-teste", media_id: id, media_type: tipo, season: t || null, episode: e || null, playback_time: pos, duration: 6000, percentage: pos / 60, updated_at: h(min) });
      conta.watch_progress.push(wp(f0, "movie", 1500, 5), wp(s0, "tv", 600, 3, 1, 4), wp(f1, "movie", 6000, 9));
      conta.user_lists.push({ id: "l1", user_id: "u-teste", media_id: f2, media_type: "movie", list_type: "watchlist", created_at: h(50) });
      const U = (f, a) => page.evaluate(f, a);
      await U(() => { const b = window.BadWolf; localStorage.setItem("bw_conta", JSON.stringify({ access: "a", refresh: "r", expira: Date.now() + 1000, user_id: "u-teste", nome: "Teste" }));
        b.Usuario.trocarFav("f:4"); b.Usuario.salvarProgresso("f:5", { pos: 900, dur: 5000, em: Date.now() }); return b.Nuvem.sincronizar(true); });
      let r = await U(() => ({ p: window.BadWolf.Usuario.progresso(), v: window.BadWolf.Usuario.vistos(), f: window.BadWolf.Usuario.favs() }));
      certo(r.p["f:1"] && r.p["f:1"].pos === 1500 && r.p["e:101:1:4"], "onde parou veio do site");
      certo(r.v["f:2"] && !r.p["f:2"], "filme terminado no site conta como visto");
      certo(r.f.indexOf("f:3") >= 0 && conta.user_lists.some((l) => l.media_id === f3), "Minha lista juntou os dois lados");
      certo(conta.watch_progress.some((l) => +l.playback_time === 900), "onde parou daqui subiu");
      // começado no site: sem o minuto, fora do catálogo e já marcado como visto (o site não soube do fim)
      const [f6, f7, f8, f9] = [await T(6), await T(7), await T(8), await T(9)];
      conta.watch_progress.push(Object.assign(wp(f6, "movie", 0, 2), { duration: 100 }), Object.assign(wp("999001", "movie", 3120, 1), { title: "Só no site", poster_path: "/p1.jpg" }), wp(f7, "movie", 3120, 4), Object.assign(wp(f8, "movie", 0, 2), { duration: 100, updated_at: null }), Object.assign(wp(f9, "movie", 0, 2), { duration: 100 }));
      conta.user_lists.push({ id: "v1", user_id: "u-teste", media_id: f7, media_type: "movie", list_type: "watched", created_at: h(1) }, { id: "v2", user_id: "u-teste", media_id: f9, media_type: "movie", list_type: "watched", created_at: h(600) });
      await U(() => window.BadWolf.Nuvem.sincronizar(true)); await U(() => window.BadWolf.Nuvem.sincronizar(true));
      r = await U(() => ({ p: window.BadWolf.Usuario.progresso(), v: window.BadWolf.Usuario.vistos() }));
      certo(r.p["f:7"] && r.p["f:7"].pos === 0, "começado no site sem dizer o minuto aparece aqui");
      certo(r.p["f:9"], "o que o site gravou sem data também");
      certo(r.p["f:10"] && r.p["f:10"].em, "e o que foi aberto de novo depois de marcado como visto");
      certo(r.p["wf:999001"] && r.p["wf:999001"].titulo === "Só no site", "fora do catálogo também");
      certo(!r.p["f:8"] && r.v["f:8"], "marcado como visto no site não volta para o Continuar");
      certo(+conta.watch_progress.find((l) => l.media_id === f6).duration === 100, "e o que não andou aqui não sobe");
      await page.waitForTimeout(600); await foto("continuar-da-conta");
      await aba("ajustes"); await foto("ajustes-conta"); await ir("B"); await foto("ajustes-conta-foco"); await ir("D D B"); await foto("ajustes-interruptor"); await ir("OK"); await foto("ajustes-interruptor-ligado");
      await U(() => window.BadWolf.Usuario.trocarFav("f:4")); await page.waitForTimeout(500);
      certo(!conta.user_lists.some((l) => l.media_id === f3), "tirou da lista aqui, saiu do site");
      conta.watch_progress.splice(conta.watch_progress.findIndex((l) => l.media_id === f0), 1); conta.user_lists.splice(conta.user_lists.findIndex((l) => l.id === "l1"), 1);
      await U(() => window.BadWolf.Nuvem.sincronizar(true));
      r = await U(() => ({ p: window.BadWolf.Usuario.progresso(), f: window.BadWolf.Usuario.favs() }));
      certo(!r.p["f:1"] && r.p["f:5"] && r.f.indexOf("f:3") < 0, "tirado no site, saiu daqui (o resto ficou)");
      // última fonte: o resumo é o mesmo do :core, o que veio de outro aparelho vale aqui e o que tocou aqui sobe
      certo(await U(() => window.BadWolf.Ultimas.resumo("foobar")) === "bf9cf968", "o resumo da fonte é igual ao dos apps");
      await U(() => window.BadWolf.Nuvem.enviarFontes()); conta.user_sources.length = 0;
      const res = (x) => U((t) => window.BadWolf.Ultimas.resumo(t), x), src = (k, v, min) => ({ user_id: "u-teste", chave: k, fonte: v, updated_at: h(min) });
      conta.user_sources.push(src("v2:c:1", (await res("https://b.invalid/1.m3u8")) + "|||", 1), src("v2:e:101", "|" + (await res("dois.invalid")) + "|leg|leg", 1), src("web:movie:1", "vidcore", 1));
      await U(() => window.BadWolf.Nuvem.sincronizar(true));
      const canal = () => U(() => { const P = window.BadWolf.Player; P.canalAtual = { id: 1 }; const r = P.montarTentativas([{ u: "https://a.invalid/1.m3u8" }, { u: "https://b.invalid/1.m3u8" }, { u: "https://c.invalid/1.m3u8" }], true).map((t) => t.orig[8]).filter((x, i, l) => l.indexOf(x) === i).join(""); P.canalAtual = null; return r; });
      certo((await canal()) === "bac", "o canal abre na fonte que tocou no outro aparelho");
      await U(() => { const b = window.BadWolf; b.Ultimas.tocou("v2:c:1", { u: "https://c.invalid/1.m3u8" }); }); certo((await canal()) === "cba" || (await canal()) === "cab", "a última que tocou passa na frente");
      const serie = () => U(() => { const P = window.BadWolf.Player; P.item = { chave: "e:101:2:3" }; const r = P.montarTentativas([{ u: "https://um.invalid/d", v: "dub" }, { u: "https://dois.invalid/d", v: "dub" }, { u: "https://um.invalid/l", v: "leg" }, { u: "https://dois.invalid/l", v: "leg" }], false).map((t) => t.orig.slice(8)).join(" "); P.item = null; return r; });
      certo((await serie()) === "dois.invalid/l um.invalid/l um.invalid/d dois.invalid/d", "outro episódio: mesmo servidor e mesma versão");
      await U(() => window.BadWolf.Nuvem.enviarFontes()); await page.waitForTimeout(500);
      certo(conta.user_sources.filter((l) => l.chave === "v2:c:1")[0].fonte.indexOf(await res("https://c.invalid/1.m3u8")) === 0, "a fonte que tocou aqui subiu para a conta");
      certo(!conta.user_sources.some((l) => /invalid|http/.test(l.fonte)), "o endereço da fonte nunca sobe");
      await U(() => { ["progresso", "vistos"].forEach((k) => localStorage.removeItem("bw." + k)); window.BadWolf.Nuvem.historicoLimpo(); }); await page.waitForTimeout(600);
      certo(!conta.watch_progress.length, "limpar o histórico limpa a conta");
      certo(conta.user_sources.map((l) => l.chave).join() === "v2:c:1", "e as fontes dos títulos; a dos canais fica");
      await U(() => window.BadWolf.Nuvem.sincronizar(true)); r = await U(() => Object.keys(window.BadWolf.Usuario.progresso()).length); certo(!r, "e nada volta");
      // conta sem a tabela das fontes: o resto sincroniza igual
      const guardada = conta.user_sources; delete conta.user_sources;
      certo(await U(() => window.BadWolf.Nuvem.sincronizar(true)), "sem a tabela das fontes o resto sincroniza"); conta.user_sources = guardada;
      await U(() => { window.BadWolf.Conta.sair(); }); await page.waitForTimeout(300);
      certo(await U(() => !localStorage.getItem("bw.nuvem_uid")), "sair da conta esquece as anotações");
    }),
    // controle com ponteiro, trailer, teclado da TV, segurar OK e abrir direto no último canal
    REAL ? null : roteiro("g", async ({ page, ir, foto, aba }) => {
      const certo = (x, t) => { if (!x) throw new Error("ponteiro: " + t); console.log("g ok: " + t); };
      const F = (f, a) => page.evaluate(f, a);
      const centro = (sel, i) => F(([q, n]) => { const r = document.querySelectorAll(q)[n || 0].getBoundingClientRect(); return [r.left + r.width / 2, r.top + r.height / 2]; }, [sel, i]);
      const por = async (sel, i) => { const [x, y] = await centro(sel, i); await page.mouse.move(x - 4, y); await page.mouse.move(x, y, { steps: 3 }); await page.waitForTimeout(150); return [x, y]; };
      const topo = () => F(() => window.BadWolf.Telas.pilha.length);
      await por("[data-aba='filmes']"); certo(await F(() => window.BadWolf.Foco.atual.getAttribute("data-aba") === "filmes"), "passar por cima põe o foco");
      const p = await por("[data-aba='filmes']"); await page.mouse.click(p[0], p[1]); await page.waitForTimeout(900);
      await page.mouse.move(900, 900); await page.mouse.wheel(0, 200); await page.waitForTimeout(300); await page.mouse.wheel(0, 200); await page.waitForTimeout(400); await foto("roda");
      const favs = () => F(() => window.BadWolf.Usuario.favs().length), n0 = await favs();
      await aba("inicio"); await ir("B B"); await F(() => window.BadWolf.Foco.definir(Array.from(document.querySelectorAll(".capa.foc"))[0]));
      await page.keyboard.down("Enter"); await page.waitForTimeout(150); for (let i = 0; i < 8; i++) { await page.keyboard.down("Enter"); await page.waitForTimeout(100); } await page.keyboard.up("Enter"); await page.waitForTimeout(300);
      const n1 = await favs(); await foto("segurar-ok", 100); certo(n1 !== n0 && (await topo()) === 1, "segurar OK guarda na lista sem abrir (" + n0 + " → " + n1 + ")");
      await F(() => { const b = window.BadWolf; b.abrirItem(b.itemDoCard(b.Cat.card("f", 1), "f")); }); await page.waitForTimeout(1500);
      await F(() => window.BadWolf.Foco.definir(Array.from(document.querySelectorAll(".btn")).filter((x) => /Trailer/.test(x.textContent))[0])); await ir("OK"); await foto("trailer-qr", 500);
      certo(await F(() => !!document.querySelector("#overlay .trl")), "trailer sem YouTube mostra o QR Code"); await ir("V"); certo((await topo()) === 2, "voltar fecha só o QR Code");
      await aba("busca"); await F(() => { const e = document.querySelector(".tecla.larga"); window.BadWolf.Foco.definir(e); }); await ir("OK"); await page.keyboard.type("rota"); await foto("teclado-tv", 900);
      await ir("V"); await foto("teclado-fechou", 700); certo((await topo()) === 1 && await F(() => !document.querySelector(".campo input") && /rota/i.test(document.querySelector(".campo").textContent)), "teclado da TV escreve e fecha sem sair da busca");
      await F(() => { const b = window.BadWolf; b.Player.abrirCanal(b.Cat.canaisDe("todos") && b.Cat.canaisDe("todos").length ? b.Cat.canaisDe("todos") : b.Cat.canais, 0, null); }); await page.waitForTimeout(6500);
      await page.mouse.move(700, 500); await page.mouse.move(760, 540, { steps: 4 }); await foto("ponteiro-player", 300);
      certo(await F(() => !!document.querySelector("#overlay .bp")), "mexer o ponteiro mostra os botões");
      const b = await por("#overlay .bp", 0); await page.mouse.click(b[0], b[1]); await foto("ponteiro-canais", 500); certo(await F(() => !!document.querySelector("#overlay .lado")), "clicar abre a lista de canais");
      const l = await por("#overlay .op", 2); await page.mouse.click(l[0], l[1]); await page.waitForTimeout(900); certo(await F(() => window.BadWolf.Player.idx === 2), "clicar num canal troca");
      await F(() => localStorage.setItem("bw.abre_canal", "1")); await page.reload(); await page.waitForTimeout(3000); await foto("abriu-no-canal", 200);
      certo(await F(() => window.BadWolf.Player.ativo && !!window.BadWolf.Player.canalAtual), "abrir no último canal");
      await ir("V"); await ir("V"); await page.waitForTimeout(500); certo(await F(() => !window.BadWolf.Player.ativo && !!window.BadWolf.Foco.atual), "voltar sai do canal e o foco volta");
    }),
  ]);
  console.log(erros.length ? "ERROS:\n" + erros.join("\n") : "sem erros de JavaScript");
  await nav.close(); srv.close();
  process.exit(erros.length ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
