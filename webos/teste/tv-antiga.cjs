/*
 * Abre o app num navegador da época da TV e passa por todas as telas. As TVs não atualizam o navegador: LG de 2018 é
 * um Chrome 53, 2020 é 68, 2021 é 79, e o que funciona no Chrome de hoje pode travar nelas.
 *   CHROME=/caminho/do/chrome node teste/tv-antiga.cjs [pasta dos prints] [pasta do app]
 * O navegador vem de teste/navegador-antigo.sh. Com a chave no build usa o catálogo de verdade; sem ela, o de mentira.
 * Sai com erro se o app não abrir, se uma tela não montar ou se der erro de JavaScript.
 */
const { spawn } = require("child_process"), http = require("http"), fs = require("fs"), path = require("path"), os = require("os");
const saida = path.resolve(process.argv[2] || "prints-antiga"), DIST = path.resolve(process.argv[3] || path.join(__dirname, "..", "dist"));
const TIPO = { html: "text/html", js: "text/javascript", css: "text/css", png: "image/png", woff2: "font/woff2" };
const cfg = JSON.parse(/\{.*\}/.exec(fs.readFileSync(path.join(DIST, "config.js"), "utf8"))[0]), REAL = !!cfg.token;
const semChave = (s) => [cfg.token, cfg.tmdb].filter(Boolean).reduce((t, c) => t.split(c).join("***"), String(s));
const espera = (ms) => new Promise((r) => setTimeout(r, ms));
const TECLA = { C: ["ArrowUp", 38], B: ["ArrowDown", 40], E: ["ArrowLeft", 37], D: ["ArrowRight", 39], OK: ["Enter", 13], V: ["GoBack", 461] };

const srv = http.createServer(async (q, r) => {
  const u = q.url.split("?")[0];
  const manda = (st, tipo, b) => { r.writeHead(st, { "content-type": tipo }); r.end(b); };
  if (u === "/config.js") return manda(200, TIPO.js, "window.BW_CONFIG = " + JSON.stringify(Object.assign({}, cfg, { token: cfg.token || "teste", servidor: "http://localhost:" + srv.address().port + "/srv" })) + ";");
  if (u.indexOf("/srv/") === 0) {
    if (!REAL) { const d = require("./falso.cjs").catalogo(decodeURIComponent(u).replace(/^.*\/app\/v2\//, "").replace(".json", "")); return manda(d ? 200 : 404, "application/json", JSON.stringify(d || {})); }
    try { const x = await fetch(cfg.servidor + u.slice(4)); return manda(x.status, "application/json", Buffer.from(await x.arrayBuffer())); } catch (e) { return manda(502, "text/plain", ""); }
  }
  const f = path.join(DIST, path.normalize(u === "/" ? "/index.html" : u));
  if (!fs.existsSync(f)) return manda(404, "text/plain", "");
  manda(200, TIPO[f.split(".").pop()] || "application/octet-stream", fs.readFileSync(f));
});

(async () => {
  fs.mkdirSync(saida, { recursive: true });
  await new Promise((r) => srv.listen(0, r));
  const porta = 20000 + Math.floor(Math.random() * 20000), perfil = fs.mkdtempSync(path.join(os.tmpdir(), "tv-antiga-"));
  const nav = spawn(process.env.CHROME, ["--no-sandbox", "--disable-gpu", "--no-first-run", "--disable-web-security", "--ignore-certificate-errors", "--autoplay-policy=no-user-gesture-required",
    "--user-data-dir=" + perfil, "--remote-debugging-port=" + porta, "--window-size=1920,1080", "about:blank"], { stdio: ["ignore", "ignore", "pipe"] });
  let saidaNav = ""; nav.stderr.on("data", (d) => { saidaNav += d; });
  const fim = (cod) => { nav.kill("SIGKILL"); process.exit(cod); };
  let alvo;
  for (let i = 0; i < 50 && !alvo; i++) { await espera(300); try { alvo = (await (await fetch("http://127.0.0.1:" + porta + "/json")).json()).filter((t) => t.type === "page")[0]; } catch (e) { /* abrindo */ } }
  if (!alvo) { console.log("o navegador antigo não abriu: " + saidaNav.slice(-400)); return fim(2); }

  const ws = new WebSocket(alvo.webSocketDebuggerUrl), pedidos = {}, erros = [];
  let id = 0, n = 0;
  await new Promise((r) => { ws.onopen = r; });
  ws.onmessage = (m) => {
    const d = JSON.parse(m.data);
    if (d.id && pedidos[d.id]) { pedidos[d.id](d.result || {}); delete pedidos[d.id]; return; }
    if (d.method === "Runtime.exceptionThrown") { const e = d.params.exceptionDetails; const s = semChave((e.exception && e.exception.description) || e.text).slice(0, 600); if (!/hls\.light/.test(s.split("\n")[1] || "")) erros.push(s); } // o Chromium de teste não tem H.264: o hls.js desiste no meio, na TV não
    if (d.method === "Inspector.targetCrashed") erros.push("a página caiu");
  };
  const cmd = (method, params) => Promise.race([new Promise((r) => { const i = ++id; pedidos[i] = r; ws.send(JSON.stringify({ id: i, method, params })); }), espera(15000).then(() => { throw new Error("travou em " + method); })]);
  const js = async (e) => {
    const r = await cmd("Runtime.evaluate", { expression: "(function(){" + e + "})()", returnByValue: true });
    if (r.exceptionDetails) throw new Error(semChave((r.exceptionDetails.exception && r.exceptionDetails.exception.description) || r.exceptionDetails.text).slice(0, 400));
    return r.result && r.result.value;
  };
  const ir = async (s) => { for (const k of s.split(" ")) { const [key, c] = TECLA[k]; for (const type of ["rawKeyDown", "keyUp"]) await cmd("Input.dispatchKeyEvent", { type, key, windowsVirtualKeyCode: c, nativeVirtualKeyCode: c }); await espera(160); } };
  /** Foto e conferência da tela: tem de ter conteúdo, foco e, quando dito, o que se espera achar nela. */
  const tela = async (nome, ms, seletor, minimo, semFoco) => {
    await espera(ms || 1200);
    const f = await cmd("Page.captureScreenshot", { format: "png" });
    if (f.data) fs.writeFileSync(path.join(saida, String(++n).padStart(2, "0") + "-" + nome + ".png"), Buffer.from(f.data, "base64"));
    const r = await js("var a=window.BadWolf.Foco.atual;return {foco:a&&document.body.contains(a)?a.className+' “'+(a.getAttribute('aria-label')||a.textContent).slice(0,30)+'”':'',n:" + (seletor ? "document.querySelectorAll(" + JSON.stringify(seletor) + ").length" : "1") + "}");
    const mal = [!r.foco && !semFoco && "sem foco", r.n < (minimo || 1) && "só " + r.n + " de " + seletor].filter(Boolean);
    console.log((mal.length ? "FALHOU " : "ok     ") + nome + " | " + r.foco + (seletor ? " | " + r.n + " " + seletor : "") + (mal.length ? " | " + mal.join(", ") : ""));
    if (mal.length) erros.push(nome + ": " + mal.join(", "));
  };
  const aba = (a) => js("var b=window.BadWolf;while(b.Telas.pilha.length>1)b.Telas.voltar();b.Foco.definir(b.Nav.item('" + a + "'))");
  const abrir = (t) => js("var b=window.BadWolf,C=b.Cat,m=C." + (t === "s" ? "seriePorId" : "filmePorId") + ",k=Object.keys(m).filter(function(x){return m[x].b})[0]||Object.keys(m)[0];b.abrirItem(b.itemDoCard(m[k],'" + t + "'))");
  try {
    for (const m of ["Runtime.enable", "Inspector.enable", "Page.enable"]) await cmd(m);
    await cmd("Page.navigate", { url: "http://localhost:" + srv.address().port + "/" });
    let abriu = false;
    for (let i = 0; i < 80 && !abriu; i++) { await espera(500); abriu = await js("return !!(window.BadWolf&&window.BadWolf.Nav.el&&!document.querySelector('.splash'))"); }
    console.log("navegador: " + await js("return navigator.userAgent.match(/Chrome.[0-9]+/)[0]") + (REAL ? ", catálogo de verdade" : ", catálogo de mentira"));
    if (!abriu) throw new Error("o app não abriu; na tela: " + await js("return document.body.innerText.trim().slice(0,200)"));
    await tela("conta", 800, "#overlay .foc"); await ir("OK");
    await tela("inicio", 2500, ".capa", 5); await ir("B B B"); await tela("inicio-fileira");
    for (const a of ["filmes", "series"]) { await aba(a); await tela(a, 2500, ".capa", 5); await ir("B B B B D"); await tela(a + "-baixo"); }
    await abrir("f"); await tela("filme", 2000, ".btn"); await ir("B B"); await tela("filme-baixo"); await ir("V");
    await abrir("s"); await tela("serie", 2000, ".btn"); await ir("B B D"); await tela("serie-episodios"); await ir("V");
    await abrir("s"); await espera(2000); await ir("OK"); await tela("player", 2500, "#video", 1, true);
    if (!(await js("return window.BadWolf.Player.ativo"))) erros.push("o player não abriu"); await js("var b=window.BadWolf;for(var i=0;i<6&&b.Telas.pilha.length>1;i++)b.Telas.voltar()");
    await aba("aovivo"); await tela("aovivo", 1500, ".foc", 8); await ir("B D B"); await ir("OK"); await tela("canal-previa", 2000); await ir("OK"); await tela("canal-cheia", 2000, "#video", 1, true); await ir("B OK"); await tela("canal-botoes", 700, "#overlay", 1, true);
    await js("var b=window.BadWolf;for(var i=0;i<6&&b.Telas.pilha.length>1;i++)b.Telas.voltar()");
    await aba("eventos"); await tela("eventos", 5000);
    await aba("busca"); await tela("busca", 1200, ".tecla", 20); await ir("B OK D OK"); await tela("busca-resultado", 2000);
    await js("var b=window.BadWolf;Object.keys(b.Cat.filmePorId).slice(0,8).forEach(function(i){b.Usuario.trocarFav('f:'+i)})"); await aba("lista"); await tela("lista", 1200, ".capa", 5);
    await aba("ajustes"); await tela("ajustes", 1000); await ir("B D B"); await tela("ajustes-linha");
  } catch (e) { erros.push(e.message); }
  console.log(erros.length ? "ERROS:\n" + Array.from(new Set(erros)).join("\n") : "sem erros na TV antiga");
  fim(erros.length ? 1 : 0);
})().catch((e) => { console.error(e); process.exit(1); });
