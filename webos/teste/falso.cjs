/*
 * Servidor de mentira para ver as telas sem chave nenhuma: catálogo e TMDB inventados (capas desenhadas na hora).
 * Com TMDB_REAL=1 as fichas, capas e logos vêm do TMDB de verdade (chave do build) e só o catálogo é inventado.
 * Uso: preparar(page) antes de abrir a página. O vídeo é um padrão de cores.
 */
const { execFileSync, execFile } = require("child_process"), fs = require("fs"), os = require("os"), path = require("path");
/** Vídeo de teste de 2 min (só para ver a barra do player andando). */
let video = null;
const fazerVideo = () => { if (video) return video; const f = path.join(os.tmpdir(), "bw-teste.webm"); if (!fs.existsSync(f)) try { execFileSync("ffmpeg", ["-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc2=s=640x360:r=10:d=120", "-c:v", "libvpx", "-b:v", "200k", "-deadline", "realtime", f]); } catch (e) { return (video = Buffer.alloc(1)); } return (video = fs.readFileSync(f)); };
const cor = (n) => "hsl(" + ((n * 67) % 360) + ",45%,32%)";
const svg = (w, h, n, t) => `<svg xmlns="http://www.w3.org/2000/svg" width="${w}" height="${h}"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${cor(n)}"/><stop offset="1" stop-color="${cor(n + 3)}"/></linearGradient></defs><rect width="100%" height="100%" fill="url(#g)"/><text x="50%" y="52%" fill="#fff" font-family="Arial" font-weight="700" font-size="${w / 9}" text-anchor="middle">${t}</text></svg>`;
const REAL = !!process.env.TMDB_REAL;
/** Títulos de verdade (id do TMDB) para o modo TMDB_REAL. */
const IDS = {
  f: [693134, 157336, 872585, 155, 27205, 603, 19995, 354912, 550, 13, 346698, 597],
  s: [1396, 66732, 100088, 1399, 70523, 119051, 94605, 60574, 87108, 1668, 2316, 60625],
};
const NOMES = ["A Casa do Lago", "Fronteira Final", "O Último Trem", "Noite de Verão", "Cidade Submersa", "Os Vizinhos", "Rota 27", "Coração de Papel", "O Código Perdido", "Inverno Longo", "Duas Irmãs", "Sombra e Luz"];
const SIN = "Depois de receber uma carta sem remetente, uma família volta para a cidade onde tudo começou e descobre que ninguém ali contou a verdade sobre o que aconteceu naquele verão. Agora eles têm uma noite para ir embora.";
const titulo = (i, tipo) => ({ id: 1000 + i, media_type: tipo, [tipo === "tv" ? "name" : "title"]: NOMES[i % 12] + (i >= 12 ? " " + Math.floor(i / 12 + 1) : ""), poster_path: "/p" + i + ".jpg", backdrop_path: "/b" + i + ".jpg", vote_average: 6 + (i % 35) / 10, [tipo === "tv" ? "first_air_date" : "release_date"]: (2026 - (i % 9)) + "-03-10", genre_ids: [[28, 12], [35], [18, 53], [16, 10751]][i % 4], overview: SIN });
function tmdb(u) {
  const p = u.pathname.replace("/3", ""), tv = p.indexOf("/tv") >= 0;
  let m;
  if ((m = /^\/(movie|tv)\/(\d+)\/images/.exec(p))) return { logos: +m[2] % 3 ? [] : [{ iso_639_1: "pt", file_path: "/logo" + m[2] + ".png" }] };
  if ((m = /^\/tv\/(\d+)\/season\/(\d+)/.exec(p))) return { episodes: Array.from({ length: 10 }, (_, i) => ({ episode_number: i + 1, name: "O começo do fim, parte " + (i + 1), overview: SIN, still_path: "/s" + (i + 1) + ".jpg", runtime: 48 })) };
  if ((m = /^\/(movie|tv)\/(\d+)$/.exec(p))) {
    const i = +m[2] - 1000, e = [0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11].map((n) => ({ name: ["Ana Prado", "Caio Reis", "Lia Moura", "Téo Lins"][n % 4], character: "Personagem " + n, roles: [{ character: "Personagem " + n }], profile_path: n % 5 === 4 ? null : "/a" + n + ".jpg" }));
    return Object.assign(titulo(i, m[1]), { runtime: 131, number_of_seasons: 3, videos: { results: [{ site: "YouTube", type: "Trailer", official: true, key: "abc123" }] }, genres: [{ name: "Drama" }, { name: "Suspense" }], credits: { cast: e }, aggregate_credits: { cast: e }, images: { logos: [{ iso_639_1: "pt", file_path: "/logo" + m[2] + ".png" }], backdrops: [] },
      release_dates: { results: [{ iso_3166_1: "BR", release_dates: [{ type: 3, certification: "14" }] }] }, content_ratings: { results: [{ iso_3166_1: "BR", rating: "16" }] }, networks: [{ name: "Rede Um" }], recommendations: { results: Array.from({ length: 12 }, (_, x) => titulo(x + 20, m[1])) } });
  }
  const pag = +(u.searchParams.get("page") || 1), base = (pag - 1) * 20 + (p.length % 7);
  const l = Array.from({ length: 20 }, (_, i) => titulo(base + i, p.indexOf("/all/") >= 0 || p.indexOf("multi") >= 0 ? (i % 2 ? "tv" : "movie") : tv ? "tv" : "movie"));
  return { results: l, total_pages: 9, total_results: 180 };
}
const agora = Math.floor(Date.now() / 1000);
const canais = ["ESPN", "ESPN 2", "SporTV", "Premiere", "Globo SP", "TNT", "HBO", "Cartoon Network", "Discovery", "Canal com um nome bem comprido mesmo"].reduce((l, n, i) => l.concat(["FHD", "HD"].map((q, j) => ({ id: i * 2 + j + 1, n: n + " " + q, b: n, c: i < 4 ? "esportes" : "geral", l: i % 5 === 4 ? null : "https://image.tmdb.org/t/p/w300/c" + i + ".png", f: [{ u: "https://exemplo.invalid/live" + i + ".webm", q }] }))), []);
const guia = {}; canais.forEach((c) => { if (c.id % 7) guia[c.id] = [0, 1, 2, 3, 4].map((k) => [agora - 1800 + k * 3600, agora + 1800 + k * 3600, k === 0 && c.b === "ESPN" ? "Futebol: Santos x Palmeiras" : "Programa das " + (k + 1), SIN]); });
const filmes = NOMES.map((n, i) => ({ id: 1 + i, t: n, a: 2026 - (i % 9), g: ["Drama", "Ação"], k: "4K", p: "https://image.tmdb.org/t/p/w342/p" + i + ".jpg", b: "b" + i + ".jpg" }));
const series = NOMES.map((n, i) => ({ id: 101 + i, t: n, a: 2024, g: ["Comédia"], nt: 3, ne: 30, p: "https://image.tmdb.org/t/p/w342/p" + i + ".jpg", b: "b" + i + ".jpg" }));
const fonte = (x) => [{ u: "https://exemplo.invalid/" + x + ".webm", q: "FHD" }, { u: "https://exemplo.invalid/" + x + "b.webm", q: "HD" }];
const mapa = (ini) => { const o = {}; NOMES.forEach((_, i) => { o[REAL ? IDS[ini > 100 ? "s" : "f"][i] : 1000 + i] = ini + i; }); return o; };
const eps = []; for (let t = 1; t <= 3; t++) for (let e = 1; e <= 10; e++) eps.push([t, e, { dub: fonte("e" + t + e), leg: fonte("l" + t + e) }]);
const PARTES = {
  categorias: { canais: [{ id: "principais", nome: "Principais", ids: [1, 5, 9, 13] }, { id: "esportes", nome: "Esportes" }, { id: "geral", nome: "Variedades" }], filmes: [{ id: "drama", nome: "Drama" }], series: [{ id: "com", nome: "Comédia" }] },
  canais, inicio: [{ t: "Novidades", tipo: "f", ids: filmes.map((f) => f.id) }, { t: "Séries do momento", tipo: "s", ids: series.map((s) => s.id) }],
  apelidos: { f: {}, s: {} }, tmdb: { f: mapa(1), s: mapa(101) }, "filmes/drama": filmes, "series/com": series, guia, transmissoes: [],
};
function catalogo(nome) {
  if (nome === "manifesto") { const p = {}; Object.keys(PARTES).forEach((k) => { p[k] = "1"; }); return { versao: "1", fichas: 1, partes: p }; }
  if (nome.indexOf("fichas/f_") === 0) { const o = {}; filmes.forEach((f) => { o[f.id] = { s: SIN, v: { dub: fonte("f" + f.id), leg: fonte("fl" + f.id) } }; }); return o; }
  if (nome.indexOf("fichas/s_") === 0) { const o = {}; series.forEach((s) => { o[s.id] = { s: SIN, eps }; }); return o; }
  return PARTES[nome];
}
exports.catalogo = catalogo;
/** Troca nome e capa dos cartões inventados pelos de verdade. */
const nomesReais = async (chave) => {
  const um = async (tipo, id, c) => { const d = await (await fetch("https://api.themoviedb.org/3/" + tipo + "/" + id + "?language=pt-BR&api_key=" + chave)).json(); c.t = d.title || d.name || c.t; if (d.poster_path) c.p = "https://image.tmdb.org/t/p/w342" + d.poster_path; if (d.backdrop_path) c.b = d.backdrop_path.slice(1); c.a = +(d.release_date || d.first_air_date || "2020").slice(0, 4); };
  await Promise.all(filmes.map((c, i) => um("movie", IDS.f[i], c)).concat(series.map((c, i) => um("tv", IDS.s[i], c))));
};
/** Supabase de mentira (só o que a sincronização usa): tabelas na memória, com os filtros eq, is.null, lte e gte. */
const conta = { user_id: "u-teste", watch_progress: [], user_lists: [], user_sources: [], profiles: [{ user_id: "u-teste", username: "Teste" }], pedidos: [] };
exports.conta = conta;
function supabase(r, u) {
  const q = r.request(), met = q.method(), cab = { "access-control-allow-origin": "*", "access-control-allow-headers": "*", "access-control-allow-methods": "*" };
  const resp = (st, d) => r.fulfill({ status: st, headers: cab, contentType: "application/json", body: d === undefined ? "" : JSON.stringify(d) });
  if (met === "OPTIONS") return resp(200);
  if (u.pathname.indexOf("/auth/v1/") === 0) return u.pathname.indexOf("logout") > 0 ? resp(204) : resp(200, { access_token: "novo", refresh_token: "r2", expires_in: 3600, user: { id: conta.user_id } });
  const tab = conta[u.pathname.split("/").pop()];
  if (!tab) return resp(404, { code: "PGRST205" }); // tabela que a conta ainda não tem
  conta.pedidos.push(met + " " + u.pathname.split("/").pop());
  const passa = (l) => Array.from(u.searchParams).every(([k, v]) => {
    if (["select", "order", "limit", "on_conflict"].indexOf(k) >= 0) return true;
    if (k === "or") return v.slice(1, -1).split(",").some((c) => { const [, col, op, val] = c.match(/^(\w+)\.(lte|is)\.(.*)$/); return op === "is" ? l[col] == null : Date.parse(l[col]) <= Date.parse(JSON.parse(val)); });
    const x = l[k];
    if (v === "is.null") return x == null;
    const i = v.indexOf("."), op = v.slice(0, i), val = v.slice(i + 1);
    if (op === "eq") return String(x) === val;
    if (op === "like") return String(x).indexOf(val.replace(/\*$/, "")) === 0;
    const a = isNaN(+val) ? Date.parse(x) : +x, b = isNaN(+val) ? Date.parse(val) : +val;
    return op === "lte" ? a <= b : a >= b;
  });
  if (met === "GET") return resp(200, tab.filter(passa));
  if (met === "POST" && u.searchParams.get("on_conflict")) { // upsert
    const ch = u.searchParams.get("on_conflict").split(",");
    JSON.parse(q.postData()).forEach((b) => { const l = tab.filter((x) => ch.every((c) => x[c] === b[c]))[0]; if (l) Object.assign(l, b); else tab.push(b); });
    return resp(201);
  }
  if (met === "POST") { const b = JSON.parse(q.postData()); tab.push(Object.assign({ id: "n" + Math.random(), created_at: new Date().toISOString() }, b)); return resp(201); }
  if (met === "PATCH") { tab.filter(passa).forEach((l) => Object.assign(l, JSON.parse(q.postData()))); return resp(204); }
  const fica = tab.filter((l) => !passa(l));
  tab.length = 0; fica.forEach((l) => tab.push(l));
  return resp(204);
}
/** Jogos: a ESPN recusa o navegador de teste, mas responde ao curl. */
const espn = (r, u) => new Promise((ok) => execFile("curl", ["-s", "-f", "-m", "15", u.href], { maxBuffer: 5e7, encoding: "buffer" }, (e, b) => ok(e ? r.abort() : r.fulfill({ body: b, headers: { "access-control-allow-origin": "*" }, contentType: /scoreboard/.test(u.pathname) ? "application/json" : "image/png" }))));
exports.jogos = (page) => page.route(/espn/, (r) => espn(r, new URL(r.request().url())));
let nomes = null;
exports.preparar = async (page, o) => {
  o = o || {};
  fazerVideo();
  if (REAL && o.chaveTmdb) await (nomes = nomes || nomesReais(o.chaveTmdb));
  const json = (r, d) => r.fulfill({ status: d ? 200 : 404, headers: { "access-control-allow-origin": "*" }, contentType: "application/json", body: JSON.stringify(d || {}) });
  await page.route((u) => u.protocol.indexOf("http") === 0 && u.hostname !== "localhost", (r) => {
    const u = new URL(r.request().url());
    if (u.hostname === "badwolf.pages.dev") return json(r, catalogo(decodeURIComponent(u.pathname).replace(/^.*\/app\/v2\//, "").replace(".json", "")));
    if (REAL && (u.hostname === "api.themoviedb.org" || (u.hostname === "image.tmdb.org" && !/\/[pbc]\d{1,3}\.jpg$/.test(u.pathname)))) return r.continue();
    if (u.hostname === "api.themoviedb.org") return o.semTmdb ? r.abort() : json(r, tmdb(u));
    if (u.hostname === "image.tmdb.org") {
      const m = /\/(w\d+|original)\/([a-z]+)(\d+)/.exec(u.pathname), k = m[2], n = +m[3];
      if (k === "logo") return r.fulfill({ contentType: "image/svg+xml", headers: { "access-control-allow-origin": "*" }, body: `<svg xmlns="http://www.w3.org/2000/svg" width="500" height="150"><text x="0" y="105" font-size="78" font-family="Georgia" font-weight="700" fill="${n % 2 ? "#111" : "#f6d77a"}">${NOMES[(n - 1000) % 12]}</text></svg>` });
      const [w, h] = k === "p" ? [342, 513] : k === "a" ? [185, 278] : k === "c" ? [300, 170] : [1280, 720];
      return r.fulfill({ contentType: "image/svg+xml", headers: { "access-control-allow-origin": "*" }, body: svg(w, h, n, k === "p" ? NOMES[n % 12].slice(0, 12) : k === "c" ? "TV " + n : "") });
    }
    if (u.hostname.indexOf("espn") >= 0) return espn(r, u);
    if (/supabase\.co$/.test(u.hostname)) return supabase(r, u);
    if (u.hostname === "exemplo.invalid") {
      if (u.pathname.indexOf("/quebrado") === 0) return r.fulfill({ status: 404, body: "" });
      const v = fazerVideo(), m = /bytes=(\d+)-(\d*)/.exec(r.request().headers().range || ""), a = m ? +m[1] : 0, z = m && m[2] ? +m[2] : v.length - 1;
      return r.fulfill({ status: m ? 206 : 200, body: v.slice(a, z + 1), contentType: "video/webm", headers: Object.assign({ "accept-ranges": "bytes" }, m ? { "content-range": "bytes " + a + "-" + z + "/" + v.length } : {}) });
    }
    if (u.hostname.indexOf("fenix") >= 0) return json(r, { streams: [] });
    return r.abort();
  });
};
