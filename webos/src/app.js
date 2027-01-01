/*
 * Bad Wolf TV para TVs LG (webOS) e Samsung (Tizen): o mesmo código nas duas; o que muda está em Plataforma.
 * Lê o mesmo catálogo pronto do servidor que o app Android (catálogo v2: badwolf.pages.dev/app/v2/) e só exibe.
 * Visual W4LLE igual ao do app Android TV. Tela de 1920x1080 controlada pelo controle remoto (setas, OK, Voltar).
 * Escrito para TVs a partir de 2018 (webOS 4 e Tizen 4); o build (esbuild) converte para o navegador delas.
 */
import qrcode from "qrcode-generator";
import { icone } from "./icones.js";
import { Tmdb, GENEROS, SEM_TV, img, duracaoTexto } from "./tmdb.js";
import { Eventos, qualidade } from "./eventos.js";

// ======================= configuração =======================

const CFG = window.BW_CONFIG || {};
const SERVIDOR = (CFG.servidor || "https://badwolf.pages.dev").replace(/\/+$/, "");
const VERSAO_APP = CFG.versao || "dev";

const KEY = {
  LEFT: 37, UP: 38, RIGHT: 39, DOWN: 40, OK: 13,
  BACK: [461, 27, 10009], BACKSPACE: 8,
  PLAY: 415, PAUSE: 19, PLAYPAUSE: 10252, STOP: 413, FF: 417, RW: 412,
  CH_UP: [33, 427], CH_DOWN: [34, 428], // LG, Samsung
};

// ======================= utilidades =======================

const $ = (sel, root) => (root || document).querySelector(sel);
const $$ = (sel, root) => Array.prototype.slice.call((root || document).querySelectorAll(sel));

/** h("div.card.foc", {onclick}, [filhos]) -> elemento */
function h(tag, attrs, kids) {
  const parts = tag.split(".");
  const el = document.createElement(parts[0] || "div");
  if (parts.length > 1) el.className = parts.slice(1).join(" ");
  if (attrs) {
    for (const k of Object.keys(attrs)) {
      const v = attrs[k];
      if (v == null || v === false) continue;
      if (k === "text") el.textContent = String(v).replace(/ {2}/g, "\u00a0 "); // dois espaços juntos aparecem, como no Android
      else if (k === "html") el.innerHTML = v;
      else if (k === "style" && typeof v === "object") Object.keys(v).forEach((s) => { el.style[s] = v[s]; });
      else if (k.indexOf("on") === 0) el[k] = v;
      else if (k === "bg") el.style.backgroundImage = v ? "url(\"" + String(v).replace(/"/g, "%22") + "\")" : "";
      else el.setAttribute(k, v);
    }
  }
  if (kids != null) (Array.isArray(kids) ? kids : [kids]).forEach((c) => {
    if (c == null || c === false) return;
    el.appendChild(typeof c === "string" || typeof c === "number" ? document.createTextNode(String(c).replace(/ {2}/g, "\u00a0 ")) : c);
  });
  return el;
}

/** Memória de saúde das fontes e servidores (mesma regra do :core, salva em localStorage). */
const Saude = {
  _m: null,
  _carregar() {
    if (this._m) return this._m;
    const raw = store("bw_saude") || {};
    const corte = Date.now() - 7 * 24 * 3600 * 1000;
    const limpo = {};
    Object.keys(raw).forEach((k) => { if (raw[k] >= corte) limpo[k] = raw[k]; });
    this._m = limpo;
    return limpo;
  },
  _salvar() { store("bw_saude", this._m); },
  host(u) {
    const m = /^https?:\/\/([^\/:?#]+)/i.exec(u || "");
    return m && m[1] ? m[1].toLowerCase() : null;
  },
  marcarOk(u) {
    const m = this._carregar(), now = Date.now(), h = this.host(u);
    m["ok:" + u] = now; delete m["fail:" + u];
    if (h) { m["hok:" + h] = now; delete m["hfail:" + h]; }
    this._salvar();
  },
  marcarFalha(u) {
    const m = this._carregar(), now = Date.now(), h = this.host(u);
    m["fail:" + u] = now;
    if (h) m["hfail:" + h] = now;
    this._salvar();
  },
  nota(u, now) {
    const m = this._carregar();
    const ok = m["ok:" + u] || 0, fail = m["fail:" + u] || 0;
    if (fail > ok && now - fail < 6 * 3600 * 1000) return 4;
    if (ok > 0 && now - ok < 7 * 24 * 3600 * 1000) return 0;
    const h = this.host(u);
    if (!h) return 2;
    const hok = m["hok:" + h] || 0, hfail = m["hfail:" + h] || 0;
    if (hfail > hok && now - hfail < 30 * 60 * 1000) return 3;
    if (hok > 0 && now - hok < 30 * 60 * 1000) return 1;
    return 2;
  },
  ordenar(fontes) {
    if (!fontes || fontes.length < 2) return fontes || [];
    const now = Date.now();
    return fontes.map((f, i) => ({ f, i, n: this.nota(f.u, now) }))
      .sort((a, b) => a.n - b.n || a.i - b.i)
      .map((x) => x.f);
  },
};

/**
 * A última fonte que tocou em cada título e canal: da próxima vez o player começa por ela. Mesma regra, mesmas chaves e
 * mesmo resumo do SourceHealthCore (:core), para a conta servir aos dois.
 * chave -> [valor, quando, 1 se veio do Fenix]; valor: "resumo do link|resumo do servidor|versão dela|versão escolhida".
 */
const Ultimas = {
  _m: null,
  VALE: 180 * 24 * 3600 * 1000,
  tudo() {
    if (this._m) return this._m;
    const raw = store("fontes_lembradas") || {}, corte = Date.now() - this.VALE;
    this._m = {};
    Object.keys(raw).filter((k) => raw[k][1] >= corte).sort((a, b) => raw[b][1] - raw[a][1]).slice(0, 500).forEach((k) => { this._m[k] = raw[k]; });
    return this._m;
  },
  /** "f:34" -> "v2:f:34"; "e:5:1:2" -> "v2:e:5" (a série toda); "c:12" -> "v2:c:12". */
  chave(k) { const p = String(k || "").split(":"); return p[1] ? "v2:" + (p[0] === "s" ? "e" : p[0]) + ":" + p[1] : null; },
  /** FNV-1a: o endereço tem a senha da lista, e na conta só vai este resumo. */
  resumo(s) {
    let x = 0x811c9dc5 | 0;
    for (let i = 0; i < s.length; i++) x = Math.imul(x ^ s.charCodeAt(i), 0x01000193);
    return (x >>> 0).toString(16);
  },
  parte(f) { const host = Saude.host(f.u); return [this.resumo(f.u), host ? this.resumo(host) : "", f.v || ""]; },
  de(chave) { return (chave && this.tudo()[chave]) || null; },
  versao(chave) { const u = this.de(chave); return (u && u[0].split("|")[3]) || null; },
  lembrar(chave, valor, em, fenix, calado) {
    const m = this.tudo(), a = m[chave];
    if (!chave || (a && (a[1] > em || (a[0] === valor && em - a[1] < 60000)))) return;
    m[chave] = [valor, em, fenix ? 1 : 0];
    store("fontes_lembradas", m);
    if (!calado && this.aoLembrar) this.aoLembrar(chave, valor, em);
  },
  tocou(chave, f) { if (chave && f) this.lembrar(chave, this.parte(f).join("|") + "|" + (this.versao(chave) || ""), Date.now(), f.x); },
  /** Escolheu Dublado ou Legendado: vale mais que a fonte em que tinha parado. */
  lembrarVersao(chave, v) { if (chave) this.lembrar(chave, "|||" + v, Date.now()); },
  esquecerTitulos() {
    const m = this.tudo();
    Object.keys(m).forEach((k) => { if (k.indexOf("v2:c:") !== 0) delete m[k]; });
    store("fontes_lembradas", m);
  },
  /** A última que tocou na frente. Sem o mesmo link vale o mesmo servidor, na versão que ia tocar; se falhou há pouco, não. */
  ordenar(chave, fontes) {
    const u = this.de(chave), p = u && u[0].split("|");
    if (!p || p.length !== 4 || !fontes.length) return fontes;
    const now = Date.now(), boa = (f) => Saude.nota(f.u, now) < 3, ver = fontes[0].v || "";
    const f = fontes.filter((x) => this.parte(x)[0] === p[0] && boa(x))[0] ||
      fontes.filter((x) => { const y = this.parte(x); return p[1] && y[1] === p[1] && y[2] === ver && !x.h && boa(x); })[0];
    return f ? [f].concat(fontes.filter((x) => x !== f)) : fontes;
  },
};

const pad2 = (n) => (n < 10 ? "0" : "") + n;
function hora(ms) { const d = new Date(ms); return pad2(d.getHours()) + ":" + pad2(d.getMinutes()); }
function relogio(seg) {
  seg = Math.max(0, Math.floor(seg || 0));
  const hh = Math.floor(seg / 3600), mm = Math.floor(seg / 60) % 60, ss = seg % 60;
  return (hh ? hh + ":" + pad2(mm) : pad2(mm)) + ":" + pad2(ss);
}
function semAcento(s) {
  return (s || "").normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase();
}
function store(k, v) {
  try {
    if (v === undefined) { const s = localStorage.getItem("bw." + k); return s == null ? null : JSON.parse(s); }
    if (v === null) localStorage.removeItem("bw." + k); else localStorage.setItem("bw." + k, JSON.stringify(v));
  } catch (e) { /* sem espaço: segue sem guardar */ }
  return null;
}
function sleep(ms) { return new Promise((r) => setTimeout(r, ms)); }
function comTempo(p, ms, msg) {
  return Promise.race([p, new Promise((_, rej) => setTimeout(() => rej(new Error(msg || "tempo esgotado")), ms))]);
}
function toast(msg, ms) {
  const ov = $("#overlay");
  $$(".toast", ov).forEach((t) => t.remove());
  const t = h("div.toast", null, h("span", { text: msg }));
  ov.appendChild(t);
  setTimeout(() => t.remove(), ms || 2500);
}

// ======================= cache no aparelho (IndexedDB) =======================

const Cache = {
  db: null,
  abrir() {
    return new Promise((res) => {
      try {
        const req = indexedDB.open("badwolf", 1);
        req.onupgradeneeded = () => req.result.createObjectStore("partes");
        req.onsuccess = () => { this.db = req.result; res(); };
        req.onerror = () => res();
      } catch (e) { res(); }
    });
  },
  ler(k) {
    return new Promise((res) => {
      if (!this.db) return res(null);
      try {
        const r = this.db.transaction("partes").objectStore("partes").get(k);
        r.onsuccess = () => res(r.result || null);
        r.onerror = () => res(null);
      } catch (e) { res(null); }
    });
  },
  gravar(k, v) {
    return new Promise((res) => {
      if (!this.db) return res();
      try {
        const tx = this.db.transaction("partes", "readwrite");
        tx.objectStore("partes").put(v, k);
        tx.oncomplete = () => res();
        tx.onerror = () => res();
      } catch (e) { res(); }
    });
  },
};

// ======================= catálogo =======================

const Cat = {
  manifesto: null,
  categorias: { canais: [], filmes: [], series: [] },
  canais: [], canalPorId: {},
  filmePorId: {}, seriePorId: {},
  filmesPorCat: {}, seriesPorCat: {},
  inicio: [],
  apelidos: { f: {}, s: {} },
  guia: null,
  fichas: {}, // parte -> mapa
  token() { return store("token") || CFG.token || ""; },
  base() { return SERVIDOR + "/" + encodeURIComponent(this.token()) + "/app/v2/"; },

  async baixar(caminho, tempo) {
    const r = await comTempo(fetch(this.base() + caminho, { cache: "no-store" }), tempo || 30000, "o servidor não respondeu");
    if (r.status === 404) throw new Error("404");
    if (!r.ok) throw new Error("HTTP " + r.status);
    return r.text();
  },

  /** Parte do catálogo: do cache se o hash bate; senão baixa (3 tentativas) e guarda. */
  async parte(nome) {
    const hash = this.manifesto && this.manifesto.partes[nome];
    const c = await Cache.ler(nome);
    if (c && (c.hash === hash || !hash)) return JSON.parse(c.texto);
    let erro;
    for (let i = 0; i < 3; i++) {
      try {
        const texto = await this.baixar(nome + ".json");
        const dados = JSON.parse(texto);
        Cache.gravar(nome, { hash: hash, texto: texto });
        return dados;
      } catch (e) {
        erro = e;
        if (e.message === "404") break;
        await sleep(600 * (i + 1));
      }
    }
    if (c) return JSON.parse(c.texto); // sem internet: o que já tinha
    throw erro;
  },

  async carregar(progresso) {
    let m = null;
    try {
      m = JSON.parse(await this.baixar("manifesto.json", 20000));
      Cache.gravar("manifesto", { hash: m.versao, texto: JSON.stringify(m) });
    } catch (e) {
      if (e.message === "404") throw new Error("chave");
      const c = await Cache.ler("manifesto");
      if (!c) throw e;
      m = JSON.parse(c.texto);
    }
    this.manifesto = m;
    const nomes = ["categorias", "canais", "inicio", "apelidos", "tmdb"].concat(
      Object.keys(m.partes).filter((p) => p.indexOf("filmes/") === 0 || p.indexOf("series/") === 0));
    let feitas = 0;
    const res = {};
    const fila = nomes.slice();
    const trabalhador = async () => {
      while (fila.length) {
        const n = fila.shift();
        try { res[n] = await this.parte(n); } catch (e) { if (["categorias", "canais"].indexOf(n) >= 0) throw e; }
        feitas++;
        progresso(feitas, nomes.length);
      }
    };
    await Promise.all([trabalhador(), trabalhador(), trabalhador(), trabalhador()]);
    this.categorias = res.categorias || this.categorias;
    this.canais = res.canais || [];
    this.canalPorId = {};
    this.canais.forEach((c) => { this.canalPorId[c.id] = c; });
    this.inicio = res.inicio || [];
    this.guia = null; this._transmissoes = null;
    this.apelidos = res.apelidos || this.apelidos;
    // nosso id -> código do TMDB (para buscar fontes extras no Fenix)
    this.filmeTmdb = {}; this.serieTmdb = {};
    const tm = this._doTmdb = res.tmdb || {};
    Object.keys(tm.f || {}).forEach((k) => { this.filmeTmdb[tm.f[k]] = k; });
    Object.keys(tm.s || {}).forEach((k) => { this.serieTmdb[tm.s[k]] = k; });
    this.filmePorId = {}; this.seriePorId = {}; this.filmesPorCat = {}; this.seriesPorCat = {};
    Object.keys(res).forEach((n) => {
      const serie = n.indexOf("series/") === 0;
      if (!serie && n.indexOf("filmes/") !== 0) return;
      const cat = n.split("/")[1];
      const lista = (res[n] || []).map((c) => {
        c.tipo = serie ? "s" : "f";
        const porId = serie ? this.seriePorId : this.filmePorId;
        return porId[c.id] || (porId[c.id] = c);
      });
      (serie ? this.seriesPorCat : this.filmesPorCat)[cat] = lista;
    });
    Usuario.migrarApelidos();
  },

  async carregarGuia() {
    if (this.guia) return this.guia;
    try { this.guia = await this.parte("guia"); } catch (e) { this.guia = {}; }
    return this.guia;
  },

  /** Quem transmite cada jogo (aba Eventos). */
  transmissoes: [],
  carregarTransmissoes() {
    if (!this._transmissoes) this._transmissoes = this.parte("transmissoes").then((t) => { this.transmissoes = Array.isArray(t) ? t : []; }).catch(() => { this._transmissoes = null; });
    return this._transmissoes;
  },

  programas(canal) {
    const g = this.guia && this.guia[String(canal.id)];
    if (!g) return [];
    return g.map((p) => ({ ini: p[0] * 1000, fim: p[1] * 1000, t: p[2], d: p[3] }));
  },
  agora(canal, t) {
    const ps = this.programas(canal);
    for (let i = 0; i < ps.length; i++) if (ps[i].ini <= t && t < ps[i].fim) return ps[i];
    return null;
  },

  async ficha(tipo, id) {
    const n = this.manifesto.fichas || 256;
    const parte = "fichas/" + tipo + "_" + ("00" + (((id % n) + n) % n)).slice(-3);
    let mapa = this.fichas[parte];
    if (!mapa) {
      mapa = await this.parte(parte);
      this.fichas[parte] = mapa;
      const ks = Object.keys(this.fichas);
      if (ks.length > 8) delete this.fichas[ks[0]];
    }
    return mapa[String(id)] || null;
  },

  card(tipo, id) { return tipo === "s" ? this.seriePorId[id] : this.filmePorId[id]; },
  fundo(card) { return card && card.b ? img(card.b, "w1280") : null; },
  /** Código do TMDB -> nosso título (null = não temos). */
  doTmdb(tipo, id) {
    const m = (this._doTmdb && this._doTmdb[tipo === "tv" ? "s" : "f"]) || {};
    return (id && m[id] && this.card(tipo === "tv" ? "s" : "f", m[id])) || null;
  },
  /** Nome da categoria em que o título está. */
  categoriaDe(card) {
    const s = card.tipo === "s", por = s ? this.seriesPorCat : this.filmesPorCat;
    const c = this.categorias[s ? "series" : "filmes"].filter((x) => por[x.id] && por[x.id].indexOf(card) >= 0)[0];
    return c ? c.nome : null;
  },

  canaisDe(catId) {
    if (catId == null) return this.canais;
    const cat = this.categorias.canais.filter((c) => c.id === catId)[0];
    if (cat && cat.ids) return cat.ids.map((id) => this.canalPorId[id]).filter(Boolean);
    return this.canais.filter((c) => c.c === catId);
  },
};

// ======================= dados do usuário (no aparelho) =======================

const Usuario = {
  favs() { return store("favs") || []; },
  ehFav(k) { return this.favs().indexOf(k) >= 0; },
  trocarFav(k) {
    const f = this.favs(); const i = f.indexOf(k);
    if (i >= 0) f.splice(i, 1); else f.unshift(k);
    store("favs", f);
    Nuvem.favorito(k, i < 0);
    return i < 0;
  },
  progresso() { return store("progresso") || {}; },
  salvarProgresso(k, info) {
    const p = this.progresso();
    if (info) { p[k] = info; Nuvem.onde(k, info.pos, info.dur); } else delete p[k];
    this.guardarProgresso(p);
  },
  /** Guarda os 150 mais recentes. */
  guardarProgresso(p) {
    const ks = Object.keys(p).sort((a, b) => p[b].em - p[a].em);
    ks.slice(150).forEach((x) => delete p[x]);
    store("progresso", p);
  },
  vistos() { return store("vistos") || {}; },
  marcarVisto(k) { const v = this.vistos(), novo = !v[k]; delete v[k]; v[k] = Date.now(); store("vistos", v); if (novo) Nuvem.visto(k); },
  /** Viu até o fim: sai do "Continuar assistindo" e entra nos já assistidos (aqui e na conta). */
  terminou(k, dur) {
    if (this.progresso()[k]) Nuvem.onde(k, dur, dur, true);
    this.marcarVisto(k);
    this.salvarProgresso(k, null);
  },
  /** Interruptores dos Ajustes. */
  liga(k, padrao) { const v = store(k); return v == null ? padrao : !!v; },
  /** Canais que você abriu, do mais novo para o mais velho. */
  canalAberto(id) { store("canais_rec", [id].concat((store("canais_rec") || []).filter((x) => x !== id)).slice(0, 30)); },
  canaisRecentes() { return (store("canais_rec") || []).map((id) => Cat.canalPorId[id]).filter(Boolean); },
  canaisSalvos() { return this.favs().filter((k) => k.indexOf("c:") === 0).map((k) => Cat.canalPorId[k.slice(2)]).filter(Boolean); },
  /** A versão escolhida para o título [chave] (aqui ou em outro aparelho da conta), ou a preferida dos Ajustes. */
  versao(chave) { return Ultimas.versao(chave) || store("versao") || "dub"; },
  migrarApelidos() {
    const a = Cat.apelidos || {};
    const troca = (k) => {
      const p = k.split(":");
      const mapa = p[0] === "f" ? a.f : (p[0] === "s" || p[0] === "e") ? a.s : null;
      if (mapa && mapa[p[1]]) { p[1] = String(mapa[p[1]]); return p.join(":"); }
      return k;
    };
    const f = this.favs().map(troca);
    store("favs", f.filter((k, i) => f.indexOf(k) === i));
    const p = this.progresso(); const np = {};
    Object.keys(p).forEach((k) => { np[troca(k)] = p[k]; });
    store("progresso", np);
    const v = this.vistos(); const nv = {};
    Object.keys(v).forEach((k) => { nv[troca(k)] = v[k] > 1 ? v[k] : 1; });
    store("vistos", nv);
  },
};


// ======================= foco (navegação pelo controle) =======================

/*
 * As telas são feitas de colunas (".linhas") com linhas (".linha") de itens focáveis (".foc"), na ordem em que
 * aparecem. ◀ ▶ andam dentro da linha e ▲ ▼ entre as linhas da coluna; não depende de medir a tela (rápido na TV e
 * sem pular para lugar errado). Nas pontas vale a saída da coluna (_sai = {left, right, up, down}: função que
 * devolve o elemento) e, em cima de tudo, o menu.
 * Classes da linha: "lembra" (volta ao item em que estava), "primeiro" (entra sempre no 1º), "indice" (grade: mesma
 * coluna). Sem classe: o item mais perto.
 */
const visivel = (e) => e.offsetParent !== null;
const focaveis = (raiz) => $$(".foc", raiz).filter(visivel);

/** Itens da linha; numa lista vertical a própria linha é o item. */
const itensDa = (linha) => (linha.classList.contains("foc") ? [linha].filter(visivel) : focaveis(linha));

const Foco = {
  atual: null,
  raiz() {
    const ov = $("#overlay");
    const ds = $$(".dialog", ov);
    if (ds.length) return ds[ds.length - 1];
    return focaveis(ov).length ? ov : $("#ui");
  },
  definir(el) {
    if (!el) return;
    if (this.atual) this.atual.classList.remove("focus");
    this.atual = el;
    el.classList.add("focus");
    const linha = el.closest(".linha");
    if (linha) {
      linha._ultimo = el;
      const col = linha.closest(".linhas");
      if (col) col._ultima = linha;
    }
    const ativo = document.activeElement;
    if (el.tagName === "INPUT") el.focus(); else if (ativo && ativo.tagName === "INPUT") ativo.blur();
    mostrar(el);
    if (el._aoFocar) el._aoFocar();
    const t = Telas.topo();
    if (t && t.focou) t.focou(el);
  },
  /** Tira o foco de tudo (o player em tela cheia não tem item em foco). */
  soltar() { if (this.atual) this.atual.classList.remove("focus"); this.atual = null; },
  /** Item em que o foco entra numa linha, vindo de [de]. */
  naLinha(linha, de) {
    const fs = itensDa(linha);
    if (!fs.length) return null;
    const c = linha.classList;
    if (c.contains("lembra") && linha._ultimo && fs.indexOf(linha._ultimo) >= 0) return linha._ultimo;
    if (c.contains("primeiro") || c.contains("lembra") || !de) return fs[0];
    const antiga = de.closest(".linha");
    if (c.contains("indice") && antiga && antiga.classList.contains("indice")) return fs[Math.min(itensDa(antiga).indexOf(de), fs.length - 1)];
    const x = de.getBoundingClientRect().left;
    let melhor = fs[0], nota = Infinity;
    fs.forEach((f) => { const n = Math.abs(f.getBoundingClientRect().left - x); if (n < nota) { nota = n; melhor = f; } });
    return melhor;
  },
  /** Item em que o foco entra numa coluna: onde estava da última vez ou o primeiro. */
  naColuna(col) {
    if (!col) return null;
    if (col._ultima && col.contains(col._ultima) && visivel(col._ultima)) {
      const u = col._ultima._ultimo;
      if (u && col.contains(u) && visivel(u)) return u;
    }
    return focaveis(col)[0] || null;
  },
  mover(dir) {
    const cur = this.atual && document.contains(this.atual) && visivel(this.atual) ? this.atual : null;
    if (!cur) { this.definir(focaveis(this.raiz())[0]); return true; }
    const linha = cur.closest(".linha");
    if (!linha) return this.moverLivre(cur, dir);
    const col = linha.closest(".linhas") || linha;
    let alvo = null;
    if (dir === "left" || dir === "right") {
      const fs = itensDa(linha);
      alvo = fs[fs.indexOf(cur) + (dir === "right" ? 1 : -1)] || null;
    } else {
      const ls = $$(".linha", col);
      const passo = dir === "down" ? 1 : -1;
      for (let i = ls.indexOf(linha) + passo; i >= 0 && i < ls.length && !alvo; i += passo) if (visivel(ls[i])) alvo = this.naLinha(ls[i], cur);
    }
    if (!alvo) {
      const sai = (linha._sai && linha._sai[dir]) || (col._sai && col._sai[dir]);
      alvo = sai ? sai(cur) : dir === "up" && $("#ui").contains(cur) ? Nav.alvo() : null;
    }
    if (!alvo || alvo === cur) return false;
    this.definir(alvo);
    return true;
  },
  /** Perguntas e botões soltos (fora de linhas): o mais perto na direção. */
  moverLivre(cur, dir) {
    const a = cur.getBoundingClientRect();
    const ax = (a.left + a.right) / 2, ay = (a.top + a.bottom) / 2;
    let melhor = null, nota = Infinity;
    focaveis(this.raiz()).forEach((e) => {
      if (e === cur) return;
      const b = e.getBoundingClientRect(), dx = (b.left + b.right) / 2 - ax, dy = (b.top + b.bottom) / 2 - ay;
      const p = dir === "right" ? dx : dir === "left" ? -dx : dir === "down" ? dy : -dy;
      if (p <= 1) return;
      const n = p + 2.5 * Math.abs(dir === "left" || dir === "right" ? dy : dx);
      if (n < nota) { nota = n; melhor = e; }
    });
    if (!melhor) return false;
    this.definir(melhor);
    return true;
  },
};

/**
 * Caixa que rola: rola("y", {ancora, folga, bloco}, filhos). O miolo anda com transform.
 * ancora: a linha em foco para nesta altura; bloco: mostra a linha inteira (com o título); sem nada: só o item.
 */
function rola(eixo, classe, o, filhos) {
  const miolo = h("div.miolo", null, filhos);
  const cx = h("div.rola" + (eixo === "x" ? ".h" : "") + (classe ? "." + classe : ""), null, miolo);
  cx._eixo = eixo; cx._miolo = miolo; cx._pos = 0; cx._o = o || {};
  return cx;
}
function rolarPara(cx, pos, jaFoi) {
  const m = cx._miolo;
  const max = cx._eixo === "y" ? m.offsetHeight - cx.clientHeight : m.offsetWidth - cx.clientWidth;
  pos = Math.round(Math.max(0, Math.min(pos, max)));
  if (pos === cx._pos) return;
  cx._pos = pos;
  if (cx.classList.contains("pagina")) Nav.fundo(cx);
  if (jaFoi) m.style.transition = "none";
  m.style.transform = pos ? "translate" + cx._eixo.toUpperCase() + "(" + -pos + "px)" : "";
  if (jaFoi) { m.offsetWidth; m.style.transition = ""; }
}
/** Distância de [el] até o começo do miolo (sem contar rolagem nem zoom de foco). */
function distancia(el, miolo, eixo) {
  let d = 0, n = el;
  while (n && n !== miolo) { d += eixo === "y" ? n.offsetTop : n.offsetLeft; n = n.offsetParent; }
  return d;
}
function mostrar(el) {
  let p = el.parentElement;
  while (p && p !== document.body) {
    if (p._eixo) {
      const o = p._o, y = p._eixo === "y";
      const linha = y && (o.bloco || o.ancora != null || o.topo) ? el.closest(".linha") : null;
      if (linha && linha._topo) rolarPara(p, 0);
      else {
        const alvo = linha && (o.bloco || o.ancora != null) ? linha : el;
        const ini = distancia(alvo, p._miolo, p._eixo), fim = ini + (y ? alvo.offsetHeight : alvo.offsetWidth);
        const folga = o.folga == null ? 40 : o.folga, tam = y ? p.clientHeight : p.clientWidth;
        // linha de grade não tem título em cima: para um pouco mais embaixo, sem ficar atrás do menu
        if (o.ancora != null) rolarPara(p, ini - (linha && linha.classList.contains("indice") ? 88 : o.ancora));
        else if (ini - folga < p._pos) rolarPara(p, ini - folga);
        else if (fim + folga > p._pos + tam) rolarPara(p, fim + folga - tam);
      }
    }
    p = p.parentElement;
  }
}

// ======================= telas (pilha para o Voltar) =======================

const Telas = {
  pilha: [],
  /**
   * tela = {montar(caixa) -> elemento a focar, tecla(e), voltar() -> true se tratou, voltou() -> elemento a focar,
   * focou(el), entrar() -> elemento (▼ no menu), esconder(), sair()}. Cada tela tem a sua caixa; a de baixo fica
   * escondida (não é desenhada de novo).
   */
  abrir(tela) {
    const atual = this.topo();
    if (atual) {
      atual._foco = Foco.atual;
      if (atual.esconder) atual.esconder();
      if (atual._caixa) atual._caixa.style.display = "none";
    }
    this.pilha.push(tela);
    this.mostrarTela(tela);
    const alvo = tela._alvo || focaveis(tela._caixa)[0];
    if (alvo) Foco.definir(alvo); else Foco.soltar();
  },
  /** Monta (ou só reaparece) a caixa da tela; o foco fica com quem chamou. */
  mostrarTela(tela) {
    if (tela._caixa) { tela._caixa.style.display = ""; Nav.fundo($(".pagina", tela._caixa)); tela._alvo = tela.voltou ? tela.voltou() : null; return; }
    tela._caixa = h("div.caixa");
    $("#ui").insertBefore(tela._caixa, $("#nav"));
    Nav.fundo(null);
    tela._alvo = tela.montar(tela._caixa) || null;
  },
  tirar(tela) {
    if (tela.sair) tela.sair();
    if (tela._caixa && tela._caixa.parentNode) tela._caixa.parentNode.removeChild(tela._caixa);
    tela._caixa = null;
  },
  voltar() {
    const atual = this.topo();
    if (atual && atual.voltar && atual.voltar()) return;
    if (this.pilha.length <= 1) { perguntarSair(); return; }
    this.pilha.pop();
    this.tirar(atual);
    const ant = this.topo();
    this.mostrarTela(ant);
    Foco.soltar();
    const f = ant._foco;
    Foco.definir(ant._alvo || (f && document.contains(f) && visivel(f) ? f : focaveis(ant._caixa)[0]) || Nav.alvo());
  },
  topo() { return this.pilha[this.pilha.length - 1]; },
};

function perguntarSair() {
  dialogo("Sair do Bad Wolf TV?", null, [
    { t: "Ficar", f: () => {} },
    { t: "Sair", f: () => { Player.parar(); Plataforma.sair(); } },
  ]);
}

/** Caixa por cima de tudo; Voltar fecha. [miolo] vira a caixa inteira (tela de entrar). */
function abrirCaixa(miolo, aoFechar) {
  const anterior = Foco.atual;
  const antes = Dialogo.aberto;
  const caixa = h("div.dialog", null, miolo);
  const fechar = () => {
    if (!caixa.parentNode) return;
    caixa.remove();
    Dialogo.aberto = antes;
    if (aoFechar) aoFechar();
    if (anterior && document.contains(anterior) && visivel(anterior)) Foco.definir(anterior); else Foco.soltar();
  };
  $("#overlay").appendChild(caixa);
  Dialogo.aberto = fechar;
  Foco.definir(focaveis(caixa)[0]);
  return fechar;
}
function dialogo(titulo, texto, botoes) {
  let fechar = null;
  const bs = botoes.map((b) => botao(b.t, { ok: () => { fechar(); b.f(); } }));
  fechar = abrirCaixa(h("div.box", null, [h("h2", { text: titulo }), texto ? h("p", { text: texto }) : null, h("div.btns.linha", null, bs)]));
}
const Dialogo = { aberto: null };

// ======================= a TV: LG (webOS) ou Samsung (Tizen) =======================

const Plataforma = {
  samsung: CFG.plataforma === "samsung" || !!window.tizen,
  get nome() { return this.samsung ? "Samsung" : "LG"; },
  get pacote() { return this.samsung ? "BadWolfTV-Samsung.wgt" : "BadWolfTV-LG.ipk"; },
  iniciar() {
    if (!this.samsung || !window.tizen || !window.tizen.tvinputdevice) return;
    // na Samsung, setas/OK/Voltar já vêm; as outras teclas só chegam depois de pedidas
    ["MediaPlay", "MediaPause", "MediaPlayPause", "MediaStop", "MediaFastForward", "MediaRewind", "ChannelUp", "ChannelDown"].forEach((k) => {
      try { window.tizen.tvinputdevice.registerKey(k); } catch (e) { /* esta TV não tem a tecla */ }
    });
  },
  /** Pedido a um serviço da TV LG (o próprio webOS oferece; em outra TV cai no [erro]). */
  luna(uri, dados, ok, erro) {
    const B = window.WebOSServiceBridge || window.PalmServiceBridge;
    if (!B) { erro(); return; }
    try {
      const b = this._ponte = new B();
      b.onservicecallback = (m) => { let r = {}; try { r = JSON.parse(m); } catch (e) { /* resposta vazia */ } if (r.returnValue === false || r.errorCode) erro(r); else ok(r); };
      b.call(uri, JSON.stringify(dados));
    } catch (e) { erro(); }
  },
  /** Trailer no YouTube da TV; sem ele, um QR Code para ver no celular. */
  trailer(chave) {
    const noCelular = () => abrirCaixa(h("div.box", null, [h("h2", { text: "Trailer" }), h("p", { text: "Aponte a câmera do celular para o código para ver o trailer." }),
      h("div.trl", null, qrCode("https://youtu.be/" + chave)), h("div.btns.linha", null, botao("Fechar", { pri: true, ok: () => Dialogo.aberto() }))]));
    if (!this.samsung) { this.luna("luna://com.webos.applicationManager/launch", { id: "youtube.leanback.v4", params: { contentTarget: "https://www.youtube.com/tv?v=" + chave } }, () => {}, noCelular); return; }
    try {
      const T = window.tizen;
      T.application.launchAppControl(new T.ApplicationControl("http://tizen.org/appcontrol/operation/view", null, null, null,
        [new T.ApplicationControlData("PAYLOAD", [JSON.stringify({ values: "v=" + chave })])]), "111299001912", () => {}, noCelular);
    } catch (e) { noCelular(); }
  },
  sair() {
    try { if (window.tizen && window.tizen.application) { window.tizen.application.getCurrentApplication().exit(); return; } } catch (e) { /* tenta o outro jeito */ }
    try { window.close(); } catch (e) { /* ignore */ }
  },
};

// ======================= Conta W4LLE + Pareamento por QR Code =======================

const Conta = {
  SUPABASE_URL: "https://hkiifyxossklpnsavujw.supabase.co",
  ANON: "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImhraWlmeXhvc3NrbHBuc2F2dWp3Iiwicm9sZSI6ImFub24iLCJpYXQiOjE3NzcxNDc1MTAsImV4cCI6MjA5MjcyMzUxMH0.GFpAWo-8yJVALJIDoiPCfDGYyMgTkVubM8JjYzll5EA",
  PAGINA: "https://badwolf.pages.dev/entrar",
  ALFABETO: "23456789ABCDEFGHJKMNPQRSTVWXYZ",
  STORAGE_KEY: "bw_conta",

  ler() {
    try {
      const s = localStorage.getItem(this.STORAGE_KEY);
      if (!s) return null;
      const o = JSON.parse(s);
      return o && o.user_id && o.refresh ? o : null;
    } catch (e) { return null; }
  },
  salvar(o) {
    try {
      if (o) localStorage.setItem(this.STORAGE_KEY, JSON.stringify(o));
      else localStorage.removeItem(this.STORAGE_KEY);
    } catch (e) { /* ignore */ }
  },
  conectado() { return !!this.ler(); },
  usuario() {
    const s = this.ler();
    return s ? { id: s.user_id, nome: s.nome || "Conta W4LLE" } : null;
  },
  label() {
    const u = this.usuario();
    return u ? (u.nome || "Conta") : "Entrar";
  },

  novoCodigo() {
    let out = "";
    const ab = this.ALFABETO;
    if (window.crypto && window.crypto.getRandomValues) {
      const buf = new Uint8Array(8);
      window.crypto.getRandomValues(buf);
      for (let i = 0; i < 8; i++) out += ab[buf[i] % ab.length];
    } else {
      for (let i = 0; i < 8; i++) out += ab[Math.floor(Math.random() * ab.length)];
    }
    return out;
  },
  mostrarCodigo(c) { return c.slice(0, 4) + "-" + c.slice(4); },
  urlPareamento(c) { return this.PAGINA + "#" + c; },

  _utf8(str) {
    if (typeof TextEncoder !== "undefined") return new TextEncoder().encode(str);
    const s = unescape(encodeURIComponent(str));
    const out = new Uint8Array(s.length);
    for (let i = 0; i < s.length; i++) out[i] = s.charCodeAt(i);
    return out;
  },
  _deUtf8(buf) {
    const bytes = new Uint8Array(buf);
    if (typeof TextDecoder !== "undefined") return new TextDecoder().decode(bytes);
    let s = "";
    for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
    return decodeURIComponent(escape(s));
  },
  _deB64(b64) {
    const bin = atob(String(b64).replace(/\s+/g, ""));
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  },
  _hex(bytes) {
    let s = "";
    for (let i = 0; i < bytes.length; i++) s += (bytes[i] < 16 ? "0" : "") + bytes[i].toString(16);
    return s;
  },
  _sha256Js(bytes) {
    const K = [
      0x428a2f98,0x71374491,0xb5c0fbcf,0xe9b5dba5,0x3956c25b,0x59f111f1,0x923f82a4,0xab1c5ed5,
      0xd807aa98,0x12835b01,0x243185be,0x550c7dc3,0x72be5d74,0x80deb1fe,0x9bdc06a7,0xc19bf174,
      0xe49b69c1,0xefbe4786,0x0fc19dc6,0x240ca1cc,0x2de92c6f,0x4a7484aa,0x5cb0a9dc,0x76f988da,
      0x983e5152,0xa831c66d,0xb00327c8,0xbf597fc7,0xc6e00bf3,0xd5a79147,0x06ca6351,0x14292967,
      0x27b70a85,0x2e1b2138,0x4d2c6dfc,0x53380d13,0x650a7354,0x766a0abb,0x81c2c92e,0x92722c85,
      0xa2bfe8a1,0xa81a664b,0xc24b8b70,0xc76c51a3,0xd192e819,0xd6990624,0xf40e3585,0x106aa070,
      0x19a4c116,0x1e376c08,0x2748774c,0x34b0bcb5,0x391c0cb3,0x4ed8aa4a,0x5b9cca4f,0x682e6ff3,
      0x748f82ee,0x78a5636f,0x84c87814,0x8cc70208,0x90befffa,0xa4506ceb,0xbef9a3f7,0xc67178f2,
    ];
    const H = [0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19];
    const len = bytes.length, bitLen = len * 8;
    const padLen = ((len + 9 + 63) >> 6) << 6;
    const msg = new Uint8Array(padLen);
    msg.set(bytes);
    msg[len] = 0x80;
    const dv = new DataView(msg.buffer);
    dv.setUint32(padLen - 8, Math.floor(bitLen / 0x100000000), false);
    dv.setUint32(padLen - 4, bitLen >>> 0, false);
    const w = new Uint32Array(64);
    for (let off = 0; off < padLen; off += 64) {
      for (let i = 0; i < 16; i++) w[i] = dv.getUint32(off + i * 4, false);
      for (let i = 16; i < 64; i++) {
        const s0 = ((w[i - 15] >>> 7) | (w[i - 15] << 25)) ^ ((w[i - 15] >>> 18) | (w[i - 15] << 14)) ^ (w[i - 15] >>> 3);
        const s1 = ((w[i - 2] >>> 17) | (w[i - 2] << 15)) ^ ((w[i - 2] >>> 19) | (w[i - 2] << 13)) ^ (w[i - 2] >>> 10);
        w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
      }
      let a = H[0], b = H[1], c = H[2], d = H[3], e = H[4], f = H[5], g = H[6], h0 = H[7];
      for (let i = 0; i < 64; i++) {
        const S1 = ((e >>> 6) | (e << 26)) ^ ((e >>> 11) | (e << 21)) ^ ((e >>> 25) | (e << 7));
        const ch = (e & f) ^ (~e & g);
        const t1 = (h0 + S1 + ch + K[i] + w[i]) >>> 0;
        const S0 = ((a >>> 2) | (a << 30)) ^ ((a >>> 13) | (a << 19)) ^ ((a >>> 22) | (a << 10));
        const maj = (a & b) ^ (a & c) ^ (b & c);
        const t2 = (S0 + maj) >>> 0;
        h0 = g; g = f; f = e; e = (d + t1) >>> 0; d = c; c = b; b = a; a = (t1 + t2) >>> 0;
      }
      H[0] = (H[0] + a) >>> 0; H[1] = (H[1] + b) >>> 0; H[2] = (H[2] + c) >>> 0; H[3] = (H[3] + d) >>> 0;
      H[4] = (H[4] + e) >>> 0; H[5] = (H[5] + f) >>> 0; H[6] = (H[6] + g) >>> 0; H[7] = (H[7] + h0) >>> 0;
    }
    const out = new Uint8Array(32);
    const odv = new DataView(out.buffer);
    for (let i = 0; i < 8; i++) odv.setUint32(i * 4, H[i], false);
    return out;
  },
  async sha256(str) {
    const bytes = this._utf8(str);
    try {
      if (window.crypto && window.crypto.subtle && window.crypto.subtle.digest) {
        return new Uint8Array(await window.crypto.subtle.digest("SHA-256", bytes));
      }
    } catch (e) { /* fallback para HTTP / webOS sem subtle */ }
    return this._sha256Js(bytes);
  },
  async canalDo(codigo) {
    return "pair-" + this._hex(await this.sha256("badwolf-canal:" + codigo)).slice(0, 24);
  },
  async decifrar(codigo, ivB64, ctB64) {
    if (!window.crypto || !window.crypto.subtle) throw new Error("WebCrypto indisponível");
    const chaveBytes = await this.sha256("badwolf-chave:" + codigo);
    const key = await window.crypto.subtle.importKey("raw", chaveBytes, { name: "AES-GCM" }, false, ["decrypt"]);
    const plain = await window.crypto.subtle.decrypt(
      { name: "AES-GCM", iv: this._deB64(ivB64) },
      key,
      this._deB64(ctB64)
    );
    return this._deUtf8(plain);
  },

  /** Acesso válido à conta (renova quando está para vencer); null sem conta ou sem internet. */
  token() {
    const s = this.ler();
    if (!s) return Promise.resolve(null);
    if (s.access && s.expira - Date.now() > 60000) return Promise.resolve(s.access);
    // dois pedidos ao mesmo tempo usam a mesma renovação (o código de renovar só vale uma vez)
    if (!this._renova) {
      const fim = (v) => { this._renova = null; return v; };
      this._renova = this.trocarRefresh(s.refresh, s.nome).then((ok) => (ok && this.ler() ? this.ler().access : null), () => null).then(fim);
    }
    return this._renova;
  },

  async trocarRefresh(refresh, nomeDica) {
    const r = await comTempo(fetch(this.SUPABASE_URL + "/auth/v1/token?grant_type=refresh_token", {
      method: "POST",
      headers: { apikey: this.ANON, "Content-Type": "application/json" },
      body: JSON.stringify({ refresh_token: refresh }),
    }), 15000, "tempo esgotado");
    if (!r.ok) {
      // a conta saiu em outro lugar ou o acesso venceu de vez: precisa entrar de novo
      const s = this.ler();
      if ((r.status === 400 || r.status === 401) && s && s.refresh === refresh) { this.salvar(null); toast("Sua conta saiu desta TV. Entre de novo em Ajustes.", 5000); }
      return false;
    }
    const o = await r.json();
    const access = o.access_token;
    const newRefresh = o.refresh_token;
    const userId = o.user && o.user.id;
    if (!access || !newRefresh || !userId) return false;
    let nome = nomeDica || (o.user && o.user.user_metadata && o.user.user_metadata.username) || "";
    try {
      const pr = await comTempo(fetch(this.SUPABASE_URL + "/rest/v1/profiles?select=username&user_id=eq." + encodeURIComponent(userId), {
        headers: { apikey: this.ANON, Authorization: "Bearer " + access },
      }), 8000);
      if (pr.ok) {
        const arr = await pr.json();
        if (Array.isArray(arr) && arr[0] && arr[0].username) nome = arr[0].username;
      }
    } catch (e) { /* usa dica */ }
    this.salvar({
      access,
      refresh: newRefresh,
      expira: Date.now() + (o.expires_in || 3600) * 1000,
      user_id: userId,
      nome: nome || (o.user && o.user.email ? o.user.email.split("@")[0] : "Conta W4LLE"),
    });
    return true;
  },

  sair() {
    const s = this.ler();
    this.salvar(null);
    Nuvem.esquecer();
    if (s && s.access) {
      fetch(this.SUPABASE_URL + "/auth/v1/logout?scope=local", {
        method: "POST",
        headers: { apikey: this.ANON, Authorization: "Bearer " + s.access, "Content-Type": "application/json" },
        body: "{}",
      }).catch(() => {});
    }
  },

  /** Inicia pareamento em tempo real (retorna função para cancelar ao sair da tela). */
  iniciarPareamento(codigo, onEstado) {
    let fechado = false;
    let ws = null;
    let hb = null;
    let recon = null;
    let rotacao = null;
    let ref = 1;
    let processando = false;
    let topic = "";

    const enviar = (t, event, payload) => {
      if (!ws || ws.readyState !== 1) return;
      try { ws.send(JSON.stringify({ topic: t, event, payload, ref: String(ref++) })); } catch (e) { /* ignore */ }
    };
    const fechar = () => {
      fechado = true;
      clearInterval(hb);
      clearTimeout(recon);
      clearTimeout(rotacao);
      if (ws) { try { ws.close(1000); } catch (e) { /* ignore */ } ws = null; }
    };

    const conectar = () => {
      if (fechado) return;
      const url = this.SUPABASE_URL.replace(/^https:\/\//, "wss://") + "/realtime/v1/websocket?apikey=" + encodeURIComponent(this.ANON) + "&vsn=1.0.0";
      try { ws = new WebSocket(url); } catch (e) { onEstado("erro", "WebSocket indisponível nesta TV."); return; }
      ws.onopen = () => {
        if (fechado) { try { ws.close(); } catch (e) { /* ignore */ } return; }
        enviar(topic, "phx_join", { config: { broadcast: { self: false }, private: false } });
        clearInterval(hb);
        hb = setInterval(() => enviar("phoenix", "heartbeat", {}), 25000);
        onEstado("aguardando", "Aguardando conexão pelo celular…");
      };
      ws.onmessage = async (ev) => {
        if (fechado || processando) return;
        let m;
        try { m = JSON.parse(ev.data); } catch (e) { return; }
        if (m.event !== "broadcast" || !m.payload) return;
        const p = m.payload;
        if (p.event !== "sessao" || !p.payload || !p.payload.iv || !p.payload.ct) return;
        processando = true;
        onEstado("entrando", "Conectando sua conta…");
        let ok = false;
        try {
          const texto = await this.decifrar(codigo, p.payload.iv, p.payload.ct);
          const dados = JSON.parse(texto);
          if (dados && dados.refresh_token) {
            ok = await this.trocarRefresh(dados.refresh_token, dados.nome || null);
          }
        } catch (e) { ok = false; }
        enviar(topic, "broadcast", { type: "broadcast", event: "resposta", payload: { ok } });
        await sleep(800);
        if (fechado) return;
        if (ok) {
          fechar();
          onEstado("pronto", this.label());
        } else {
          processando = false;
          onEstado("erro", "Não foi possível entrar. Tente novamente.");
        }
      };
      ws.onclose = () => {
        clearInterval(hb);
        if (!fechado && !processando) {
          recon = setTimeout(conectar, 3000);
        }
      };
      ws.onerror = () => { /* onclose cuida da reconexão */ };
    };

    this.canalDo(codigo).then((canal) => {
      if (fechado) return;
      topic = "realtime:" + canal;
      conectar();
      rotacao = setTimeout(() => {
        if (!fechado && !processando) onEstado("expirado");
      }, 10 * 60 * 1000);
    }).catch(() => {
      if (!fechado) onEstado("erro", "Falha ao preparar o pareamento.");
    });

    return fechar;
  },
};

// ======================= sincronização com a conta =======================

/**
 * Onde parou, Minha lista e já assistidos na conta W4LLE: as mesmas tabelas e regras do Android (Nuvem.kt e NuvemCore).
 * Tudo vai pelo código do TMDB; o mais recente vence. Sem conta, nada disso roda.
 */
const Nuvem = {
  sincronizando: false, pend: {}, fila: Promise.resolve(),
  fontesLa: {}, fontesPend: {}, fontesT: null, // última fonte de cada título: o que já está na conta e o que falta subir
  FOLGA: 2000,
  ultima() { return store("nuvem_ultima") || 0; },
  apagarNotas() { ["uid", "favs", "ultima", "prog", "limpo", "limpar"].forEach((k) => store("nuvem_" + k, null)); this.fontesLa = {}; },
  /** Um pedido de cada vez: duas gravações ao mesmo tempo podiam se desfazer. */
  naFila(oque, f) {
    const p = this.fila.then(f);
    this.fila = p.catch((e) => { console.log("nuvem: " + oque + " não foi agora (" + e.message + ")"); });
    return this.fila;
  },
  pronto() { return Conta.conectado() && Object.keys(Cat.filmeTmdb || {}).length > 0; },

  // ---------- nossa chave <-> TMDB ----------
  item(k) {
    const p = k.split(":"), s = p[0] !== "f";
    if (p[0] === "c") return null;
    if (p[0] === "wf") return { tmdb: +p[1], tipo: "movie", t: null, e: null };
    if (p[0] === "we") return { tmdb: +p[1], tipo: "tv", t: +p[2], e: +p[3] };
    const tmdb = (s ? Cat.serieTmdb : Cat.filmeTmdb)[p[1]];
    return tmdb ? { tmdb, tipo: s ? "tv" : "movie", t: p[0] === "e" ? +p[2] : null, e: p[0] === "e" ? +p[3] : null } : null;
  },
  chave(o, inteira) {
    const c = Cat.doTmdb(o.media_type, +o.media_id);
    if (!c) return null;
    if (o.media_type === "movie") return "f:" + c.id;
    return !inteira && o.season != null && o.episode != null ? "e:" + c.id + ":" + o.season + ":" + o.episode : "s:" + c.id;
  },
  /** Como [chave], e o que não está no catálogo vira "wf:<tmdb>" (filme) ou "we:<tmdb>:<t>:<e>". */
  chaveOuWeb(o) {
    const k = this.chave(o);
    if (k || !+o.media_id) return k;
    if (o.media_type === "movie") return "wf:" + o.media_id;
    return o.media_type === "tv" && o.season != null && o.episode != null ? "we:" + o.media_id + ":" + o.season + ":" + o.episode : null;
  },
  ficha(k) {
    const p = k.split(":"), c = Cat.card(p[0] === "f" ? "f" : "s", +p[1]) || {}, m = /image\.tmdb\.org\/t\/p\/[^/]+(\/[^/?]+)/.exec(c.p || "");
    const o = { title: c.t || "" };
    if (m) o.poster_path = m[1];
    return o;
  },

  // ---------- Supabase ----------
  async pedir(metodo, caminho, corpo, prefer) {
    const token = await Conta.token();
    if (!token) throw new Error("sem acesso à conta");
    const o = { method: metodo, headers: { apikey: Conta.ANON, Authorization: "Bearer " + token, Prefer: prefer || "return=minimal" } };
    if (corpo) { o.headers["Content-Type"] = "application/json"; o.body = JSON.stringify(corpo); }
    const r = await comTempo(fetch(Conta.SUPABASE_URL + "/rest/v1/" + caminho, o), 20000);
    if (!r.ok) throw new Error(metodo + " " + caminho.split("?")[0] + ": " + r.status);
    return metodo === "GET" ? r.json() : null;
  },
  eu() { return "user_id=eq." + encodeURIComponent(Conta.usuario().id); },
  filtro(it) { return this.eu() + "&media_id=eq." + it.tmdb + (it.e != null ? "&season=eq." + it.t + "&episode=eq." + it.e : "&season=is.null&episode=is.null"); },

  /** Baixa tudo da conta, aplica aqui e sobe o que só está aqui. Sem [forcar], no máximo uma vez por minuto. */
  sincronizar(forcar) {
    if (!this.pronto() || this.sincronizando || (!forcar && Date.now() - this.ultima() < 60000)) return Promise.resolve(false);
    this.sincronizando = true;
    avisarSincronia();
    let ok = false;
    return this.naFila("sincronização", async () => { await this.baixar(); store("nuvem_ultima", Date.now()); ok = true; })
      .then(() => { this.sincronizando = false; avisarSincronia(); return ok; });
  },
  async baixar() {
    const uid = Conta.usuario().id, dono = store("nuvem_uid"), primeira = dono !== uid;
    if (primeira && dono) this.apagarNotas(); // trocou de conta: as anotações da outra não valem
    await this.limpar(); // o que foi limpo aqui sem internet voltaria para a lista
    const limpo = store("nuvem_limpo") || 0, ultima = this.ultima();

    // onde parou
    const linhas = await this.pedir("GET", "watch_progress?select=media_id,media_type,season,episode,playback_time,duration,percentage,title,poster_path,updated_at&" + this.eu() + "&order=updated_at.desc&limit=1000");
    const listas = await this.pedir("GET", "user_lists?select=media_id,media_type,list_type,season,episode,created_at&" + this.eu() + "&limit=5000");
    const naNuvem = {}, prog = Usuario.progresso(), vistos = Usuario.vistos(), vistoLa = {}, titulos = {};
    listas.forEach((o) => { const k = o.list_type === "watched" && this.chaveOuWeb(o); if (k) vistoLa[k] = Math.max(vistoLa[k] || 0, Date.parse(o.created_at) || 0); });
    linhas.forEach((o) => {
      titulos[o.media_type + o.media_id] = 1;
      const k = this.chaveOuWeb(o), web = k && k[0] === "w", em = Date.parse(o.updated_at) || 0;
      if (!k || (em && em <= limpo)) return; // sem data: o site já gravou assim
      naNuvem[k] = Math.max(em, naNuvem[k] || 0);
      const aqui = prog[k], pos = +o.playback_time || 0, dur = +o.duration || 0, pct = +o.percentage || 0;
      // a mesma regra do NuvemCore.linha
      if (aqui && em <= aqui.em + this.FOLGA) return;
      if (pct >= 95 || (vistoLa[k] && vistoLa[k] >= em - this.FOLGA)) { delete prog[k]; if (!web && !vistos[k]) vistos[k] = em; }
      else if (!aqui && pct >= 88 && vistos[k]) { /* terminou aqui; a conta ficou com os créditos */ }
      else if (pos > 5 && dur > 60) prog[k] = { pos, dur, em };
      // a fonte do site não disse o minuto: conta como começado (só os 15 que o site também mostra)
      else if (!aqui && Object.keys(titulos).length <= 15) prog[k] = { pos: 0, dur: 0, em };
      // fora do catálogo o card só tem o que a conta guardou
      if (web && prog[k]) { if (o.title) prog[k].titulo = o.title; if (o.poster_path) prog[k].capa = o.poster_path; if (!prog[k].titulo) delete prog[k]; }
    });
    // listas
    const favNuvem = [];
    listas.forEach((o) => {
      if (o.list_type === "watchlist") { const k = this.chave(o, true); if (k && favNuvem.indexOf(k) < 0) favNuvem.push(k); }
      else if (o.list_type === "watched") { const em = Date.parse(o.created_at) || 0, k = em > limpo && this.chave(o); if (k && !vistos[k]) vistos[k] = em; }
    });
    Usuario.guardarProgresso(prog);
    store("vistos", vistos);

    // Minha lista: o que está na conta e não aqui entra; o que saiu da conta (e já tinha subido) sai; o resto sobe
    const antes = store("nuvem_favs") || [], subir = [];
    let favs = favNuvem.filter((k) => !Usuario.ehFav(k)).concat(Usuario.favs());
    favs = favs.filter((k) => {
      if (favNuvem.indexOf(k) >= 0 || !this.item(k)) return true;
      if (!primeira && antes.indexOf(k) >= 0) return false;
      subir.push(k);
      return true;
    });
    store("favs", favs);
    for (let i = 0; i < subir.length; i++) await this.subirFavorito(subir[i], true);
    store("nuvem_favs", favNuvem.concat(subir));

    // "Continuar assistindo": sobe o que andou aqui; tira o que foi tirado no site ou em outro aparelho
    const conhecidos = store("nuvem_prog") || {}, novos = Object.assign({}, naNuvem), tirar = [];
    for (const k of Object.keys(prog)) {
      if (!this.item(k)) continue;
      const x = this.regra(prog[k].em, naNuvem[k], conhecidos[k], primeira, ultima, linhas.length < 1000);
      if (x === "subir") { await this.subirOnde(k, prog[k]); novos[k] = prog[k].em; } else if (x === "tirar") tirar.push(k);
    }
    if (tirar.length) { const p = Usuario.progresso(); tirar.forEach((k) => delete p[k]); Usuario.guardarProgresso(p); }
    store("nuvem_prog", novos);
    // a conta pode ainda não ter onde guardar as fontes: o resto da sincronização vale do mesmo jeito
    try { await this.baixarFontes(limpo); } catch (e) { console.log("nuvem: fontes só nesta TV (" + e.message + ")"); }
    if (primeira) store("nuvem_uid", uid);
  },
  async baixarFontes(limpo) {
    const l = await this.pedir("GET", "user_sources?select=chave,fonte,updated_at&" + this.eu() + "&chave=like.v2:*&order=updated_at.desc&limit=1000"), la = {};
    l.forEach((o) => {
      const em = Date.parse(o.updated_at) || 0;
      if (!o.chave || !o.fonte || o.fonte.length > 100 || (em <= limpo && o.chave.indexOf("v2:c:") !== 0)) return;
      la[o.chave] = em; this.fontesLa[o.chave] = o.fonte;
      const aqui = Ultimas.de(o.chave);
      if (!aqui || (aqui[0] !== o.fonte && em > aqui[1])) Ultimas.lembrar(o.chave, o.fonte, em, false, true);
    });
    const m = Ultimas.tudo();
    await this.subirFontes(Object.keys(m).filter((k) => this.fontesLa[k] !== m[k][0] && m[k][1] > (la[k] || 0)).map((k) => ({ chave: k, fonte: m[k][0], em: m[k][1] })));
  },
  async subirFontes(l) {
    if (!l.length) return;
    await this.pedir("POST", "user_sources?on_conflict=user_id,chave", l.map((x) => ({ user_id: Conta.usuario().id, chave: x.chave, fonte: x.fonte, updated_at: new Date(x.em).toISOString() })), "resolution=merge-duplicates,return=minimal");
    l.forEach((x) => { this.fontesLa[x.chave] = x.fonte; });
  },
  /** Tocou por outra fonte: sobe em 10 s, junto com as outras que mudarem até lá (zapear troca várias). */
  fonte(chave, fonte, em) {
    if (!this.pronto() || this.fontesLa[chave] === fonte) return;
    this.fontesPend[chave] = { chave, fonte, em };
    if (!this.fontesT) this.fontesT = setTimeout(() => this.enviarFontes(), 10000);
  },
  enviarFontes() {
    clearTimeout(this.fontesT); this.fontesT = null;
    const l = Object.keys(this.fontesPend).map((k) => this.fontesPend[k]);
    this.fontesPend = {};
    if (l.length) this.naFila("última fonte", () => this.subirFontes(l));
  },
  /** A mesma regra do NuvemCore.continuar. */
  regra(aqui, la, antes, primeira, ultima, inteira) {
    if (primeira || la != null) return la == null || aqui > la + this.FOLGA ? "subir" : "deixar";
    if (antes != null) return aqui > antes + this.FOLGA ? "subir" : inteira ? "tirar" : "deixar";
    return aqui > ultima ? "subir" : "deixar";
  },

  // ---------- subir ----------
  async subirOnde(k, p) {
    const it = this.item(k);
    if (!it) return;
    const dur = Math.max(1, p.dur || 0), f = this.ficha(k);
    const d = Object.assign({ playback_time: p.pos, duration: dur, percentage: Math.max(0, Math.min(100, 100 * p.pos / dur)), updated_at: new Date(p.em).toISOString() }, f);
    if (!d.title) delete d.title;
    const ja = await this.pedir("GET", "watch_progress?select=id&" + this.filtro(it) + "&limit=1");
    if (ja[0]) await this.pedir("PATCH", "watch_progress?id=eq." + ja[0].id, d);
    else await this.pedir("POST", "watch_progress", Object.assign({ title: "Mídia " + it.tmdb }, d, { user_id: Conta.usuario().id, media_id: String(it.tmdb), media_type: it.tipo, season: it.t, episode: it.e }));
  },
  /** Onde parou mudou: sobe em até 10 s (só a última posição vai). Terminou: a conta fica com 100%, na hora. */
  onde(k, pos, dur, fim) {
    if (!this.pronto() || !this.item(k)) return;
    const p = { pos: fim ? dur : pos, dur, em: Date.now() };
    const antes = this.pend[k];
    if (antes) clearTimeout(antes.t);
    const vai = () => {
      delete this.pend[k];
      return this.naFila("onde parou", async () => { await this.subirOnde(k, p); store("nuvem_prog", Object.assign(store("nuvem_prog") || {}, { [k]: p.em })); });
    };
    // o prazo conta do primeiro aviso: com o vídeo tocando chega um a cada 10 s e ele não pode ser adiado para sempre
    const desde = antes ? antes.desde : Date.now();
    this.pend[k] = { desde, vai, t: setTimeout(vai, fim ? 0 : Math.max(0, 10000 - (Date.now() - desde))) };
  },
  /** Saiu do player ou do app: não espera os 10 s. */
  agora() { Object.keys(this.pend).forEach((k) => { clearTimeout(this.pend[k].t); this.pend[k].vai(); }); this.enviarFontes(); },
  async subirFavorito(k, ligado) {
    const it = this.item(k);
    if (!it) return;
    const f = this.eu() + "&media_id=eq." + it.tmdb + "&media_type=eq." + it.tipo + "&list_type=eq.watchlist";
    if (!ligado) { await this.pedir("DELETE", "user_lists?" + f); return; }
    if ((await this.pedir("GET", "user_lists?select=id&" + f + "&limit=1")).length) return;
    const c = this.ficha(k);
    await this.pedir("POST", "user_lists", Object.assign(c, { title: c.title || "Mídia " + it.tmdb, user_id: Conta.usuario().id, media_id: String(it.tmdb), media_type: it.tipo, list_type: "watchlist" }));
  },
  favorito(k, ligado) {
    if (!this.pronto() || !this.item(k)) return;
    this.naFila("Minha lista", async () => {
      await this.subirFavorito(k, ligado);
      store("nuvem_favs", (store("nuvem_favs") || []).filter((x) => x !== k).concat(ligado ? k : []));
    });
  },
  visto(k) {
    const it = this.pronto() && this.item(k);
    if (!it) return;
    this.naFila("já assistido", async () => {
      if ((await this.pedir("GET", "user_lists?select=id&" + this.filtro(it) + "&list_type=eq.watched&limit=1")).length) return;
      const c = this.ficha(k);
      await this.pedir("POST", "user_lists", Object.assign(c, { title: c.title || "Mídia " + it.tmdb, user_id: Conta.usuario().id, media_id: String(it.tmdb), media_type: it.tipo, list_type: "watched", season: it.t, episode: it.e }));
    });
  },
  /** Limpou o histórico nesta TV: apaga também na conta (só o que é de antes), senão voltava. */
  historicoLimpo() {
    Object.keys(this.pend).forEach((k) => clearTimeout(this.pend[k].t));
    this.pend = {};
    Ultimas.esquecerTitulos();
    this.fontesPend = {}; this.fontesLa = {};
    const em = Date.now();
    store("nuvem_limpo", em); store("nuvem_prog", null);
    if (!Conta.conectado()) return;
    store("nuvem_limpar", em);
    this.naFila("limpeza", async () => { store("nuvem_prog", null); await this.limpar(); });
  },
  async limpar() {
    const em = store("nuvem_limpar");
    if (!em) return;
    const ate = encodeURIComponent(new Date(em).toISOString());
    await this.pedir("DELETE", "watch_progress?" + this.eu() + "&or=" + encodeURIComponent('(updated_at.lte."' + new Date(em).toISOString() + '",updated_at.is.null)'));
    await this.pedir("DELETE", "user_lists?" + this.eu() + "&list_type=eq.watched&created_at=lte." + ate);
    try {
      for (const t of ["v2:f:", "v2:e:", "web:"]) await this.pedir("DELETE", "user_sources?" + this.eu() + "&chave=like." + t + "*&updated_at=lte." + ate);
    } catch (e) { console.log("nuvem: " + e.message); }
    store("nuvem_limpar", null);
  },
  /** Saiu da conta: esquece o que sabia dela (o que está na TV fica). */
  esquecer() {
    Object.keys(this.pend).forEach((k) => clearTimeout(this.pend[k].t));
    this.pend = {};
    clearTimeout(this.fontesT); this.fontesT = null; this.fontesPend = {};
    this.naFila("saída", async () => { if (!Conta.conectado()) this.apagarNotas(); });
  },
};
Ultimas.aoLembrar = (chave, fonte, em) => Nuvem.fonte(chave, fonte, em);
/** Começou ou terminou de sincronizar: as telas abertas (e as guardadas) mostram o que chegou. */
function avisarSincronia() {
  const t = Telas.topo(), l = Object.keys(Nav.guardadas).map((k) => Nav.guardadas[k]);
  (t && l.indexOf(t) < 0 ? l.concat(t) : l).forEach((x) => { if (x._caixa && x.sincronizou) x.sincronizou(); });
}

// ======================= peças do visual =======================

/** botao("Assistir", {ico, pri, soIco, cls, ok}) */
function botao(texto, o) {
  o = o || {};
  const el = h("div.btn.foc" + (o.pri ? ".pri" : "") + (o.soIco ? ".so-ico" : "") + (o.cls ? "." + o.cls : ""), null, [
    o.ico ? icone(o.ico, o.soIco ? 20 : 18, { cheio: o.ico === "Play" }) : null, o.soIco ? null : texto,
  ]);
  if (o.soIco) el.setAttribute("aria-label", texto);
  el._ok = o.ok;
  return el;
}
function pilula(texto, sel, ok, ico, cls) {
  const el = h("div.pil.foc" + (sel ? ".sel" : "") + (cls ? "." + cls : ""), null, [ico ? icone(ico, 15) : null, texto]);
  el._ok = ok;
  return el;
}
const barra = (fracao) => h("div.barra", null, h("i", { style: { width: Math.round(Math.max(0, Math.min(1, fracao)) * 100) + "%" } }));
/** Logo do canal; se a imagem não abrir, fica o nome escrito no lugar (o endereço ruim é lembrado até fechar o app). */
const logosRuins = {};
function logoCanal(c, texto) {
  const nome = texto || (c && c.n) || "", url = c && c.l;
  if (!url || logosRuins[url]) return h("div.lg", null, nome);
  const el = h("div.lg", { style: { backgroundImage: "url(\"" + url + "\"), radial-gradient(circle, rgba(255,255,255,0.13), rgba(255,255,255,0.02))" } });
  const im = new Image();
  im.onerror = () => { logosRuins[url] = 1; el.style.backgroundImage = ""; el.textContent = nome; };
  im.src = url;
  return el;
}
function aviso(ico, titulo, texto, botoes) {
  return h("div.aviso", null, [icone(ico, 34), h("b", { text: titulo }), texto || null, botoes ? h("div.btns.linha", null, botoes) : null]);
}
/** QR Code desenhado aqui mesmo (nada vai para outro serviço). */
function qrCode(texto) {
  const q = qrcode(0, "M");
  q.addData(texto);
  q.make();
  const n = q.getModuleCount();
  let d = "";
  for (let y = 0; y < n; y++) for (let x = 0; x < n; x++) if (q.isDark(y, x)) d += "M" + x + " " + y + "h1v1h-1z";
  return h("div.cod", { html: "<svg viewBox=\"0 0 " + n + " " + n + "\" shape-rendering=\"crispEdges\"><path d=\"" + d + "\" fill=\"#000\"/></svg>" });
}
function plural(n, um, varios) { return n.toLocaleString("pt-BR") + " " + (n === 1 ? um : varios); }
const nota1 = (n) => n.toFixed(1);

// ---------- títulos: um formato só para o TMDB e o nosso catálogo ----------

/** Cartão do catálogo -> título ({tipo, id do TMDB, titulo, poster, fundo...}) com o cartão junto. */
function itemDoCard(c) {
  const s = c.tipo === "s";
  return {
    tipo: s ? "tv" : "movie", id: (s ? Cat.serieTmdb : Cat.filmeTmdb)[c.id] || null, titulo: c.t, poster: c.p || null,
    fundo: Cat.fundo(c), nota: 0, data: null, ano: c.a ? String(c.a) : null, generos: [], nomesGeneros: c.g || [], sinopse: "", card: c,
  };
}
const nossoCard = (t) => t.card || Cat.doTmdb(t.tipo, t.id);
/** Já estreou? Sem data conta como lançado (igual ao site). */
function hojeIso() { const d = new Date(); return d.getFullYear() + "-" + pad2(d.getMonth() + 1) + "-" + pad2(d.getDate()); }
const lancado = (t) => !t.data || t.data.slice(0, 10) <= hojeIso();

/** Está no catálogo: abre a nossa tela. Senão: Detalhes só com o TMDB (Fenix ou QR Code para o site). */
function abrirItem(t) { Telas.abrir(TelaDetalhes(t, nossoCard(t))); }

/** Capa 2:3; em foco aparece o nome. o = {frac, ep, ok} */
function capa(t, largura, o) {
  o = o || {};
  const p = img(t.poster, "w342");
  const el = h("div.capa.foc", { bg: p, style: { width: largura + "px", height: Math.round(largura * 1.5) + "px" } }, [
    p ? null : h("div.sem", { text: t.titulo }),
    o.ep ? h("div.ep", { text: o.ep }) : null,
    o.frac ? h("div.bar", null, h("i", { style: { width: Math.round(Math.min(1, o.frac) * 100) + "%" } })) : null,
  ]);
  el._aoFocar = () => {
    if (el._info || !p) return;
    el._info = 1;
    el.appendChild(h("div.info", null, [h("b", { text: t.titulo }), h("span", null, [
      t.nota > 0 ? h("i", null, [icone("Star", 9, { cheio: true }), nota1(t.nota)]) : null,
      t.ano ? h("i", { text: t.ano }) : null, h("i", { text: t.tipo === "tv" ? "Série" : "Filme" }),
    ])]));
  };
  el._ok = o.ok || (() => abrirItem(t));
  el._longo = () => { const c = nossoCard(t); if (c) trocarLista(c); else toast("Este título ainda não está no catálogo"); };
  return el;
}
function cartaoCanal(c, canais, i, antes) {
  const el = h("div.canal.foc", null, [logoCanal(c), h("div.nm", { text: c.n })]);
  el._ok = () => { if (antes) antes(); Player.abrirCanal(canais, i, null); };
  el._longo = () => toast(Usuario.trocarFav("c:" + c.id) ? "Adicionado à Minha lista" : "Tirado da Minha lista");
  return el;
}

/**
 * Fileira com título. [itens]: função que devolve os elementos, chamada só quando a fileira chega perto da tela
 * (pode devolver uma promessa; vazia, a fileira some).
 */
function fileira(titulo, itens, o) {
  o = o || {};
  const tira = rola("x", "tira", { folga: o.folga || 72 });
  const el = h("div.linha.lembra", null, [h("div.sec", null, titulo), tira]);
  const esqueleto = () => { for (let i = 0; i < 9; i++) tira._miolo.appendChild(h("div.capa", { style: { width: "128px", height: "192px" } })); };
  el._montar = () => {
    if (el._feita) return;
    el._feita = true;
    const r = itens();
    const por = (l) => {
      tira._miolo.innerHTML = "";
      if (!l.length) { el.style.display = "none"; return; }
      l.forEach((x) => tira._miolo.appendChild(x));
    };
    if (r && r.then) { esqueleto(); r.then(por, () => { el._feita = false; por([]); }); } else por(r);
  };
  return el;
}
function fileiraTmdb(titulo, caminho, top10) {
  return fileira(titulo, () => Tmdb.lista(caminho).then((l) => {
    l = l.filter((t) => t.poster);
    if (!top10) return l.map((t) => capa(t, 128));
    return l.slice(0, 10).map((t, i) => h("div.top10" + (i === 9 ? ".dez" : ""), null, [h("div.n", { text: i + 1 }), capa(t, 122)]));
  }));
}
/** Monta as fileiras em volta da que está em foco (são dezenas: montar tudo de uma vez pesa na TV). */
function montarPerto(pagina, el) {
  const fs = $$(".linha", pagina).filter((x) => x._montar && x.style.display !== "none");
  const i = el ? fs.indexOf(el.closest(".linha")) : -1;
  for (let j = Math.max(0, i - 1); j <= i + 2 && j < fs.length; j++) fs[j]._montar();
}

/** Logo oficial do título; enquanto não chega (ou sem logo), o nome em letras grandes. */
function porLogo(onde, t, logo) {
  onde.innerHTML = "";
  if (!logo) { onde.appendChild(h("div.nome-t", { text: t.titulo })); return; }
  const im = h("img.logo-t", { alt: t.titulo, crossOrigin: "anonymous", src: img(logo, "w500") });
  im.onload = () => { if (logoEscura(im)) im.classList.add("clara"); };
  im.onerror = () => porLogo(onde, t, null);
  onde.appendChild(im);
}
/** Logo preta some no fundo escuro: mede o brilho dos pontos visíveis e, se for escura, ela é pintada de branco. */
function logoEscura(im) {
  try {
    const c = document.createElement("canvas");
    c.width = 48; c.height = 24;
    const x = c.getContext("2d");
    x.drawImage(im, 0, 0, 48, 24);
    const d = x.getImageData(0, 0, 48, 24).data;
    let soma = 0, n = 0;
    for (let i = 0; i < d.length; i += 4) if (d[i + 3] > 127) { soma += (0.2126 * d[i] + 0.7152 * d[i + 1] + 0.0722 * d[i + 2]) / 255; n++; }
    return n > 0 && soma / n < 0.22;
  } catch (e) { return false; }
}
const CORES_IND = { L: "#0c9447", 10: "#0f7dc2", 12: "#f8c411", 14: "#e67824", 16: "#db2827", 18: "#1d1815" };
/** "★ 7,8 · 2025 · 2h 10min [14] · Ação, Drama" */
function linhaMeta(nota, partes, ind, generos) {
  const el = h("div.meta");
  const pt = () => { if (el.childNodes.length) el.appendChild(h("span.pt", { text: "·" })); };
  if (nota > 0) el.appendChild(h("span.nota", null, [icone("Star", 13, { cheio: true }), nota1(nota)]));
  partes.filter(Boolean).forEach((p) => { pt(); el.appendChild(h("span", { text: p })); });
  if (ind) el.appendChild(h("span.ind", { text: ind, style: { background: CORES_IND[ind], color: ind === "12" ? "#000" : "#fff" } }));
  if (generos) { pt(); el.appendChild(h("span.gen", { text: generos })); }
  return el;
}

// ======================= menu do topo =======================

const ABAS = [
  { id: "inicio", t: "Início", ico: "House" }, { id: "aovivo", t: "Ao vivo", ico: "Tv" }, { id: "eventos", t: "Eventos", ico: "Trophy" },
  { id: "filmes", t: "Filmes", ico: "Film" }, { id: "series", t: "Séries", ico: "Clapperboard" }, { id: "lista", t: "Minha lista", ico: "Bookmark" },
];

const Nav = {
  el: null, aba: null, guardadas: {},
  montar() {
    const item = (a, soIco) => {
      const el = h("div.foc." + (soIco ? "aba-ico" : "aba"), { "data-aba": a.id, "aria-label": a.t }, [icone(a.ico, soIco ? 22 : 18), soIco ? null : a.t]);
      // parou na aba: troca a tela sem precisar de OK. OK (ou ▼) entra na tela
      el._aoFocar = () => { clearTimeout(this._t); this._t = setTimeout(() => { if (Foco.atual === el && this.aba !== a.id) this.abrir(a.id); }, 350); };
      el._ok = () => { clearTimeout(this._t); if (this.aba === a.id && Telas.pilha.length === 1) this.entrar(); else this.abrir(a.id); };
      return el;
    };
    this.el = h("div.linha", { id: "nav" }, [
      h("div.marca", null, [h("img", { src: "logo.png" }), h("span", { text: "BAD WOLF" })]),
      h("div.pilula", null, ABAS.map((a) => item(a))), h("div.meio"),
      item({ id: "busca", t: "Buscar", ico: "Search" }, true), item({ id: "ajustes", t: "Ajustes", ico: "Settings" }, true),
    ]);
    this.el._sai = { down: () => { this.entrar(); return null; } };
    $("#ui").appendChild(this.el);
  },
  item(id) { return $("[data-aba='" + id + "']", this.el); },
  /** Página rolada: o menu ganha fundo, para o que passa por baixo não se misturar com ele. */
  fundo(pagina) { if (this.el) this.el.classList.toggle("solido", !!pagina && pagina._pos > 24); },
  alvo() { return this.el && visivel(this.el) ? this.item(this.aba || "inicio") : null; },
  noMenu() { return !!(Foco.atual && this.el && this.el.contains(Foco.atual)); },
  /** ▼ no menu: entra na tela aberta. */
  entrar() {
    const t = Telas.topo();
    if (!t) return;
    const foi = Foco.atual && Foco.atual.getAttribute("data-aba");
    if (foi && foi !== this.aba) { clearTimeout(this._t); this.abrir(foi); return this.entrar(); }
    Foco.definir((t.entrar && t.entrar()) || Foco.naColuna($(".linhas", t._caixa)));
  },
  abrir(id) {
    if (this.aba === id && Telas.pilha.length === 1) return;
    const camada = Telas.pilha.length > 1;
    while (Telas.pilha.length > 1) Telas.tirar(Telas.pilha.pop());
    const atual = Telas.pilha.pop();
    const mesma = !!atual && atual._aba === id; // OK na aba com Detalhes aberto por cima: volta para a tela dela
    if (atual && !mesma) {
      if (atual.esconder) atual.esconder();
      // Início, Filmes, Séries e Busca ficam prontas: voltar para elas é na hora
      if (atual.guardar && this.guardadas[atual._aba] === atual) atual._caixa.style.display = "none"; else Telas.tirar(atual);
    }
    this.aba = id;
    const feitas = this.guardadas;
    const tela = (mesma && atual) || feitas[id] ||
      { inicio: TelaInicio, aovivo: TelaAoVivo, eventos: TelaEventos, filmes: () => TelaCatalogo("movie"), series: () => TelaCatalogo("tv"), lista: TelaLista, busca: TelaBusca, ajustes: TelaAjustes }[id]();
    tela._aba = id;
    if (tela.guardar) feitas[id] = tela;
    $$(".sel", this.el).forEach((e) => e.classList.remove("sel"));
    this.item(id).classList.add("sel");
    Telas.pilha.push(tela);
    if (mesma && !camada) return;
    Telas.mostrarTela(tela);
  },
  /** O catálogo mudou: as telas guardadas são refeitas na próxima visita. */
  esquecer() {
    Object.keys(this.guardadas).forEach((id) => { const t = this.guardadas[id]; if (Telas.pilha.indexOf(t) < 0) Telas.tirar(t); });
    this.guardadas = {};
  },
};

/** Voltar dentro de uma aba: vai para o menu; no menu, Início; no Início, pergunta se quer sair. */
function voltarParaMenu() {
  if (!Nav.noMenu()) { const a = Nav.alvo(); if (a) { Foco.definir(a); return true; } return false; }
  if (Nav.aba !== "inicio") { Foco.definir(Nav.item("inicio")); Nav.abrir("inicio"); return true; }
  return false;
}

// ======================= destaque (banner) =======================

/** Destaque que troca sozinho: fundo, logo, nota, sinopse e botões; as miniaturas à direita trocam o título. */
function Destaque(lista, rotulo) {
  let idx = 0, t0 = null;
  const imgs = [h("img.img"), h("img.img")];
  let qual = 0;
  const txt = h("div.txt"), acoes = h("div.acoes.linha.primeiro");
  acoes._topo = true;
  const el = h("div.hero", null, imgs.concat([h("div.som1"), h("div.som2"), txt, acoes]));
  const btn = botao("Assistir", { ico: "Play", pri: true, ok: () => abrirItem(lista[idx]) });
  const info = botao("Mais informações", { ico: "Info", soIco: true, ok: () => abrirItem(lista[idx]) });
  const naLista = botao("Minha lista", { ico: "Plus", soIco: true, ok: () => { trocarLista(nossoCard(lista[idx])); botoes(); } });
  const minis = lista.map((t, i) => {
    const m = h("div.mini.foc", { bg: img(t.fundo, "w300") });
    m._aoFocar = () => mostrarT(i);
    m._ok = () => { mostrarT(i); Foco.definir(btn); };
    return m;
  });
  [btn, info, naLista, h("div.minis", null, minis)].forEach((x) => acoes.appendChild(x));

  const botoes = () => {
    const t = lista[idx], saiu = lancado(t), nosso = nossoCard(t);
    btn.classList.toggle("pri", saiu); btn.classList.toggle("apagado", !saiu);
    btn.innerHTML = "";
    btn.appendChild(icone(saiu ? "Play" : "Clock", 18, { cheio: saiu }));
    btn.appendChild(document.createTextNode(saiu ? "Assistir" : "Em breve"));
    if (Foco.atual !== naLista) naLista.classList.toggle("hidden", !nosso);
    naLista.innerHTML = "";
    naLista.appendChild(icone(nosso && Usuario.ehFav(nosso.tipo + ":" + nosso.id) ? "Check" : "Plus", 20));
  };
  const mostrarT = (i) => {
    idx = i;
    const t = lista[i];
    const nova = imgs[qual = 1 - qual], velha = imgs[1 - qual];
    nova.onload = () => { if (lista[idx] === t) { nova.classList.add("on"); velha.classList.remove("on"); } };
    nova.src = img(t.fundo, "w1280");
    txt.innerHTML = "";
    const nome = h("div");
    txt.appendChild(h("div.alta", null, [h("b", { text: "EM ALTA" }), rotulo(i)]));
    txt.appendChild(nome);
    porLogo(nome, t, null);
    if (Tmdb.temChave && t.id) {
      nome.style.visibility = "hidden"; // espera a logo um instante para o nome não piscar antes dela
      const mostrarNome = setTimeout(() => { nome.style.visibility = ""; }, 900);
      Tmdb.logo(t.tipo, t.id).catch(() => null).then((l) => { clearTimeout(mostrarNome); if (lista[idx] === t) { if (l) porLogo(nome, t, l); nome.style.visibility = ""; } });
    }
    const gs = t.nomesGeneros || t.generos.map((g) => GENEROS[g]).filter(Boolean);
    txt.appendChild(linhaMeta(t.nota, [t.ano, t.tipo === "tv" ? "Série" : "Filme"], null, gs.slice(0, 2).join(", ")));
    if (t.sinopse) txt.appendChild(h("div.sin", { text: t.sinopse }));
    minis.forEach((m, j) => m.classList.toggle("on", j === i));
    botoes();
    contar();
  };
  const contar = () => {
    clearTimeout(t0);
    if (lista.length < 2) return;
    t0 = setTimeout(() => {
      const f = Foco.atual;
      // parado enquanto a tela está escondida, no player ou com uma miniatura (ou a Minha lista) em foco
      if (!visivel(el) || Player.ativo || document.hidden || f === naLista || (f && f.classList.contains("mini"))) { contar(); return; }
      mostrarT((idx + 1) % lista.length);
    }, 8000);
  };
  el._parar = () => clearTimeout(t0);
  el._atualizar = botoes;
  mostrarT(0);
  return el;
}
function trocarLista(card) {
  if (!card) return;
  toast(Usuario.trocarFav(card.tipo + ":" + card.id) ? "Adicionado à Minha lista" : "Tirado da Minha lista");
}
/** Título já visto não fica em "Continuar"; série aparece uma vez, no último episódio. */
function continuar(tipo) {
  const prog = Usuario.progresso(), ja = {}, out = [];
  Object.keys(prog).sort((a, b) => prog[b].em - prog[a].em).forEach((k) => {
    const p = k.split(":"), s = p[0] === "e" || p[0] === "we";
    if ((!s && p[0] !== "f" && p[0] !== "wf") || (tipo && (tipo === "tv") !== s)) return;
    const o = { frac: prog[k].dur ? prog[k].pos / prog[k].dur : 0, ep: s ? "T" + p[2] + " E" + p[3] : null };
    if (p[0][0] === "w") { // começado no site e fora do catálogo: abre os Detalhes do TMDB
      const id = p[0] + p[1];
      if (ja[id]) return;
      ja[id] = 1;
      out.push(capa({ tipo: s ? "tv" : "movie", id: +p[1], titulo: prog[k].titulo, poster: prog[k].capa || null, fundo: null, nota: 0, data: null, ano: null, generos: [], sinopse: "" }, 128, o));
      return;
    }
    const card = Cat.card(s ? "s" : "f", +p[1]);
    if (!card || ja[card.tipo + card.id]) return;
    ja[card.tipo + card.id] = 1;
    out.push(capa(itemDoCard(card), 128, o));
  });
  return out.slice(0, 30);
}

/** Página com destaque e fileiras (Início, Filmes, Séries): "Continuar assistindo" é refeita quando você volta. */
function paginaDeFileiras(ui) {
  const pag = rola("y", "pagina.linhas", { ancora: 60 });
  ui.appendChild(pag);
  return pag;
}
function atualizarContinuar(velha, tipo) {
  const nova = fileira("Continuar assistindo", () => continuar(tipo));
  nova._montar();
  if (velha) velha.parentNode.replaceChild(nova, velha);
  return nova;
}

// ======================= Início =======================

const FILEIRAS_INICIO = [
  ["Lançamentos", "/movie/now_playing"], ["Filmes em Alta", "/trending/movie/week"], ["Séries em Alta", "/trending/tv/week"],
  ["Ação e Adrenalina", "/discover/movie?with_genres=28&sort_by=popularity.desc"],
  ["Para dar Risada", "/discover/movie?with_genres=35&sort_by=popularity.desc"],
  ["Animações e Família", "/discover/movie?with_genres=16&sort_by=popularity.desc"],
  ["Filmes com as Melhores Notas", "/movie/top_rated"], ["Séries Aclamadas pela Crítica", "/tv/top_rated"],
];
/** Títulos do nosso catálogo para o destaque quando o TMDB não responde. */
function destaquesDoCatalogo(tipo) {
  const out = [];
  Cat.inicio.forEach((l) => (l.itens || (l.ids || []).map((id) => ({ tipo: l.tipo, id }))).forEach((x) => {
    const c = out.length < 5 && Cat.card(x.tipo, x.id);
    if (c && c.b && (!tipo || c.tipo === tipo) && !out.some((t) => t.card === c)) out.push(itemDoCard(c));
  }));
  return out;
}
/** Fileiras só com o catálogo (sem TMDB). */
function fileirasDoCatalogo(tipo) {
  const out = [];
  Cat.inicio.forEach((l) => {
    const cs = (l.itens || (l.ids || []).map((id) => ({ tipo: l.tipo, id }))).map((x) => Cat.card(x.tipo, x.id)).filter((c) => c && (!tipo || c.tipo === tipo));
    if (cs.length) out.push(fileira(l.t, () => cs.map((c) => capa(itemDoCard(c), 128))));
  });
  const cats = (lista, por) => lista.forEach((c) => {
    const l = por[c.id];
    if (l && l.length) out.push(fileira(c.nome.replace(" · ", ": "), () => l.slice(0, 40).map((x) => capa(itemDoCard(x), 128))));
  });
  if (tipo !== "s") cats(Cat.categorias.filmes, Cat.filmesPorCat);
  if (tipo !== "f") cats(Cat.categorias.series, Cat.seriesPorCat);
  return out;
}

function TelaInicio() {
  let pag, cont, hero = null, feita = false;
  const montarCom = (lista, comTmdb) => {
    if (!pag.parentNode) return;
    feita = true;
    const m = pag._miolo;
    m.innerHTML = "";
    if (lista.length) m.appendChild(hero = Destaque(lista, (i) => (comTmdb ? "#" + (i + 1) + " NA SEMANA" : "NO CATÁLOGO")));
    else m.appendChild(h("div", { style: { height: "76px" } }));
    if (comTmdb) m.appendChild(fileiraTmdb("Top 10 do Brasil Hoje", "/trending/all/day", true));
    m.appendChild(cont = atualizarContinuar(null));
    (comTmdb ? FILEIRAS_INICIO.map((f) => fileiraTmdb(f[0], f[1])) : fileirasDoCatalogo()).forEach((f) => m.appendChild(f));
    montarPerto(pag, null);
    // a tela ficou pronta depois de aberta: o foco desce para o "Assistir"
    if (Telas.topo() === tela && !tela._entrou && !Dialogo.aberto && (!Foco.atual || Foco.atual === Nav.item("inicio"))) { tela._entrou = true; Foco.definir(Foco.naColuna(pag)); }
  };
  const tela = {
    guardar: true,
    montar(ui) {
      pag = paginaDeFileiras(ui);
      pag._miolo.appendChild(h("div", { style: { height: "470px", background: "#111216" } }));
      if (!Tmdb.temChave) { montarCom(destaquesDoCatalogo(), false); return null; }
      Tmdb.lista("/trending/all/week").then((l) => montarCom(l.filter((t) => t.fundo && t.sinopse).slice(0, 5), true))
        .catch(() => montarCom(destaquesDoCatalogo(), false));
      return null;
    },
    focou(el) { if (feita && pag.contains(el)) montarPerto(pag, el); },
    voltou() {
      if (!feita) return null;
      const nela = tela._foco && cont.contains(tela._foco);
      cont = atualizarContinuar(cont);
      if (hero) hero._atualizar();
      return nela ? focaveis(cont)[0] || focaveis(pag)[0] : null;
    },
    entrar() { rolarPara(pag, 0); return focaveis(pag)[0]; },
    voltar: voltarParaMenu,
    sincronizou() { if (feita && cont && !(Foco.atual && cont.contains(Foco.atual))) { cont = atualizarContinuar(cont); if (hero) hero._atualizar(); } },
    sair() { if (hero) hero._parar(); },
  };
  return tela;
}

// ======================= Filmes / Séries =======================

const CHIPS = {
  movie: [[28, "Ação"], [12, "Aventura"], [16, "Animação"], [35, "Comédia"], [80, "Crime"], [99, "Documentário"], [18, "Drama"], [10751, "Família"],
    [14, "Fantasia"], [878, "Ficção científica"], [10752, "Guerra"], [10749, "Romance"], [53, "Suspense"], [27, "Terror"]],
  tv: [[10759, "Ação e aventura"], [16, "Animação"], [35, "Comédia"], [80, "Crime"], [99, "Documentário"], [18, "Drama"], [10751, "Família"],
    [10762, "Infantil"], [9648, "Mistério"], [10766, "Novela"], [10764, "Reality"], [10765, "Sci-fi e fantasia"], [10768, "Guerra e política"]],
};
const gF = (id, t) => [t, "/discover/movie?with_genres=" + id + "&sort_by=popularity.desc"];
const gS = (id, t) => [t, "/discover/tv?with_genres=" + id + "&without_genres=" + SEM_TV + "&sort_by=popularity.desc"];
const FILEIRAS = {
  movie: [["Nos cinemas", "/movie/now_playing?region=BR"], ["Em alta na semana", "/trending/movie/week"], gF(28, "Ação"), ["Chegando em breve", "/movie/upcoming?region=BR"],
    ["Cinema nacional", "/discover/movie?with_origin_country=BR&sort_by=popularity.desc"], gF(878, "Ficção científica"), ["Populares", "/movie/popular"],
    gF(27, "Terror"), gF(35, "Comédia"), gF(16, "Animação"), ["Os mais bem avaliados", "/movie/top_rated"]],
  tv: [["Em alta na semana", "/trending/tv/week"], ["No ar esta semana", "/tv/on_the_air"], gS(80, "Crime"), ["Populares", "/tv/popular"],
    ["Animes", "/discover/tv?with_genres=16&with_original_language=ja&sort_by=popularity.desc"], gS(35, "Comédia"),
    ["Séries nacionais", "/discover/tv?with_origin_country=BR&without_genres=" + SEM_TV + "&sort_by=popularity.desc"], gS(10765, "Sci-fi e fantasia"), gS(18, "Drama"),
    ["Aclamadas pela crítica", "/tv/top_rated"]],
};
const ORDENS = [["populares", "Populares"], ["notas", "Melhores notas"], ["novos", "Recentes"]];
/** Endereço da grade de um gênero (as mesmas regras do celular e do site). */
function caminhoGrade(tipo, genero, ordem) {
  const s = tipo === "tv", campo = s ? "first_air_date" : "primary_release_date";
  return "/discover/" + tipo + "?include_adult=false&with_genres=" + genero + (s ? "&without_genres=" + SEM_TV : "") + (
    ordem === "notas" ? "&sort_by=vote_average.desc&vote_count.gte=" + (s ? 150 : 300)
      : ordem === "novos" ? "&sort_by=" + campo + ".desc&" + campo + ".lte=" + hojeIso() + "&vote_count.gte=" + (s ? 10 : 20)
        : "&sort_by=popularity.desc");
}

/** Grade de capas em linhas de [colunas]; por(els) acrescenta, completando a última linha. */
function Grade(onde, colunas) {
  let linha = null;
  return {
    por(els) {
      els.forEach((e) => {
        if (!linha || linha.children.length >= colunas) onde.appendChild(linha = h("div.grade-l.linha.indice"));
        linha.appendChild(e);
      });
    },
    /** O item está nas últimas [n] linhas? */
    pertoDoFim(el, n) { const ls = $$(".indice", onde); const i = ls.indexOf(el.closest(".linha")); return i >= 0 && i >= ls.length - n; },
  };
}

function TelaCatalogo(tipo) {
  const s = tipo === "tv", varios = s ? "séries" : "filmes";
  let pag, corpo, topo, chips, hero = null, cont = null, genero = null, ordem = "populares", destaques = null, g = null, comTmdb = Tmdb.temChave;

  const desenharTopo = () => {
    if (hero) { hero._parar(); hero = null; }
    topo.innerHTML = "";
    if (genero) topo.appendChild(h("div.h1", { text: s ? "Séries" : "Filmes", style: { padding: "96px 48px 4px", fontSize: "38px", lineHeight: "46px" } }));
    else if (!destaques) topo.appendChild(h("div", { style: { height: "470px", background: "#111216" } }));
    else if (destaques.length) topo.appendChild(hero = Destaque(destaques, (i) => (comTmdb ? "#" + (i + 1) + " ENTRE " + (s ? "AS SÉRIES" : "OS FILMES") + " DA SEMANA" : "NO CATÁLOGO")));
    else topo.appendChild(h("div", { style: { height: "76px" } }));
  };
  const desenharCorpo = () => {
    corpo.innerHTML = "";
    g = null; cont = null;
    if (!genero) {
      corpo.appendChild(cont = atualizarContinuar(null, tipo));
      if (comTmdb) corpo.appendChild(fileiraTmdb(s ? "Top 10 séries hoje" : "Top 10 filmes hoje", "/trending/" + tipo + "/day", true));
      (comTmdb ? FILEIRAS[tipo].map((f) => fileiraTmdb(f[0], f[1])) : fileirasDoCatalogo(s ? "s" : "f")).forEach((f) => corpo.appendChild(f));
      montarPerto(pag, null);
      return;
    }
    const total = h("p", { text: " " });
    const ord = h("div.ordens.linha", null, ORDENS.map((o) => pilula(o[1], o[0] === ordem, () => {
      if (ordem === o[0]) return;
      ordem = o[0]; desenharCorpo();
      Foco.definir($(".ordens .sel", corpo));
    }, null, "leve")));
    ord._topo = true;
    corpo.appendChild(h("div.cab", null, [h("div", null, [h("h2", { text: CHIPS[tipo].filter((c) => c[0] === genero)[0][1] }), total]), ord]));
    const caixa = h("div");
    corpo.appendChild(caixa);
    const meu = g = { pagina: 0, paginas: 1, vistos: {}, indo: false, grade: Grade(caixa, 7) };
    meu.mais = () => {
      if (meu.indo || meu.pagina >= meu.paginas) return;
      meu.indo = true;
      if (!meu.pagina) { caixa.innerHTML = ""; caixa.appendChild(h("div.grade-l", null, [0, 1, 2, 3, 4, 5, 6].map(() => h("div.capa", { style: { width: "155px", height: "232px" } })))); }
      Tmdb.pagina(caminhoGrade(tipo, genero, ordem), meu.pagina + 1).then((r) => {
        if (g !== meu) return;
        if (!meu.pagina) caixa.innerHTML = "";
        meu.pagina++; meu.paginas = r.paginas; meu.indo = false;
        if (r.total != null) total.textContent = plural(r.total, s ? "série" : "filme", varios);
        const novos = r.itens.filter((t) => t.poster && !meu.vistos[t.id] && (meu.vistos[t.id] = 1));
        meu.grade.por(novos.map((t) => capa(t, 155)));
        if (!caixa.children.length) caixa.appendChild(aviso("Film", "Nenhum título encontrado aqui", "Tente outra ordem."));
        else if (meu.pagina === 1) meu.mais();
      }).catch(() => {
        if (g !== meu) return;
        meu.indo = false;
        if (!meu.pagina) { caixa.innerHTML = ""; caixa.appendChild(aviso("RefreshCw", "Não foi possível carregar", "Confira a internet da TV.", [botao("Tentar de novo", { ico: "RefreshCw", ok: () => { Foco.definir(focaveis(chips)[0]); meu.mais(); } })])); }
      });
    };
    meu.mais();
  };
  const tela = {
    guardar: true,
    montar(ui) {
      pag = paginaDeFileiras(ui);
      topo = h("div"); corpo = h("div");
      const tira = rola("x", "tira", { folga: 60 });
      tira._miolo.style.padding = "16px 48px";
      chips = h("div.linha.lembra", null, tira);
      chips._topo = true;
      const escolher = (id, el) => {
        if (genero === id) return;
        const antes = genero;
        genero = id; ordem = "populares";
        $$(".sel", chips).forEach((x) => x.classList.remove("sel"));
        el.classList.add("sel");
        if (!antes || !id) desenharTopo();
        desenharCorpo();
      };
      if (comTmdb) [[null, "Destaques"]].concat(CHIPS[tipo]).forEach((c) => {
        const el = pilula(c[1], c[0] === null, () => escolher(c[0], el), c[0] === null ? "Sparkles" : null);
        tira._miolo.appendChild(el);
      }); else chips.style.display = "none";
      [topo, chips, corpo].forEach((x) => pag._miolo.appendChild(x));
      const pronto = (l) => { destaques = l; if (!genero) { desenharTopo(); if (!comTmdb) desenharCorpo(); } };
      desenharTopo();
      if (comTmdb) {
        desenharCorpo();
        Tmdb.lista("/trending/" + tipo + "/week").then((l) => pronto(l.filter((t) => t.fundo && t.poster && t.sinopse).slice(0, 5)))
          .catch(() => { comTmdb = false; genero = null; chips.style.display = "none"; pronto(destaquesDoCatalogo(s ? "s" : "f")); });
      } else pronto(destaquesDoCatalogo(s ? "s" : "f"));
      return null;
    },
    focou(el) {
      if (!pag.contains(el)) return;
      if (g) { if (g.grade.pertoDoFim(el, 2)) g.mais(); } else montarPerto(corpo, el.closest(".linha")._montar ? el : null);
    },
    voltou() {
      if (!cont) return null;
      const nela = tela._foco && cont.contains(tela._foco);
      cont = atualizarContinuar(cont, tipo);
      if (hero) hero._atualizar();
      return nela ? focaveis(cont)[0] || focaveis(pag)[0] : null;
    },
    entrar() {
      rolarPara(pag, 0);
      if (genero) return $(".sel", chips);
      return focaveis(pag)[0];
    },
    voltar() {
      // no meio da página (ou num gênero): sobe para o menu; o gênero fica como estava
      return voltarParaMenu();
    },
    sincronizou() { if (cont && cont.parentNode && !(Foco.atual && cont.contains(Foco.atual))) { cont = atualizarContinuar(cont, tipo); if (hero) hero._atualizar(); } },
    sair() { if (hero) hero._parar(); },
  };
  return tela;
}

// ======================= Detalhes (filme, série e título só do TMDB) =======================

const relogioCurto = (seg) => { const s = relogio(seg); return s.charAt(0) === "0" ? s.slice(1) : s; };
/** Fontes de um filme/episódio na versão escolhida; as da outra versão ficam no fim, como reserva. */
const fontesDe = (v, versao) => [versao, versao === "dub" ? "leg" : "dub"].reduce((l, x) => l.concat(((v && v[x]) || []).map((f) => Object.assign({ v: x }, f))), []);
const temVersao = (v, qual) => !!(v && v[qual] && v[qual].length);
const comparavel = (s) => semAcento(String(s || "").replace(/[([].*?[)\]]/g, "")).replace(/[^a-z0-9]+/g, "");

/** Código do TMDB do título; sem ele, procura pelo nome e só aceita o mesmo tipo, nome igual e ano perto. */
async function acharTmdb(t) {
  if (t.id || !Tmdb.temChave) return t.id;
  const alvo = comparavel(t.titulo);
  if (!alvo) return null;
  const achados = await Tmdb.buscar(t.titulo.replace(/[([].*?[)\]]/g, "").trim());
  const x = achados.filter((a) => a.tipo === t.tipo && comparavel(a.titulo) === alvo && (!t.ano || !a.ano || Math.abs(a.ano - t.ano) <= 1))[0];
  return x ? x.id : null;
}

function TelaDetalhes(t, card) {
  const serie = t.tipo === "tv", kLista = card ? card.tipo + ":" + card.id : null;
  let pag, rot, nome, meta, sin, btns, resto, epsBox, tmdbBox, fundoImg;
  let ficha = null, d = null, tmdbId = t.id, fenix = null, erro = false;
  const categoria = card ? Cat.categoriaDe(card) : null;
  let semTmdb = !Tmdb.temChave;
  let eps = [], temps = [], temp = null, tentou = false;
  const nomesEp = {}; // "temporada:episódio" -> nome, para o player
  const saiu = () => lancado(d && d.data ? d : t);

  const porFundo = (u) => { if (u && fundoImg._u !== u) { fundoImg._u = u; fundoImg.onload = () => fundoImg.classList.add("on"); fundoImg.src = u; } };
  const sinopse = () => {
    const tm = (d && d.sinopse) || (!card ? t.sinopse : ""), cat = ficha && ficha.s;
    sin.textContent = (d && d.ingles ? cat || tm : tm || cat) || "";
  };
  const textos = () => {
    rot.textContent = [serie ? "Série" : "Filme", serie ? d && d.emissora : categoria].filter(Boolean).join("  ·  ").toUpperCase();
    const gs = (d && d.generos) || t.nomesGeneros || t.generos.map((g) => GENEROS[g]).filter(Boolean);
    const nt = (d && d.temporadas) || (card && card.nt);
    const novo = linhaMeta((d && d.nota) || t.nota, [(d && d.ano) || t.ano, serie ? (nt ? plural(nt, "temporada", "temporadas") : null) : d && duracaoTexto(d.duracao)],
      d && d.classificacao, gs.slice(0, 3).join(", "));
    meta.parentNode.replaceChild(novo, meta);
    meta = novo;
    sinopse();
  };

  // ---------- tocar ----------
  const chaveEp = (ep) => "e:" + card.id + ":" + ep[0] + ":" + ep[1];
  const itemFilme = () => ({ titulo: t.titulo, sub: [t.ano, categoria].filter(Boolean).join("  ·  "), tipo: "movie", tmdb: () => tmdbId, lista: kLista, v: ficha && ficha.v, chave: card ? kLista : null, fenix: { tipo: "f", id: card ? card.id : 0, tmdb: tmdbId } });
  const itemEp = (ep) => ({
    titulo: t.titulo, ep: ep[0] ? "T" + ep[0] + " E" + ep[1] : "Episódio " + ep[1], nome: nomesEp[ep[0] + ":" + ep[1]] || "", tipo: "tv", tmdb: () => tmdbId, lista: kLista, v: ep[2], chave: chaveEp(ep),
    fenix: { tipo: "s", id: card.id, tmdb: tmdbId, t: ep[0], e: ep[1] },
  });
  const tocarEp = (ep) => {
    const p = Usuario.progresso()[chaveEp(ep)];
    const lista = eps.filter((e) => e === ep || fontesDe(e[2], "dub").length);
    Player.abrirFila(lista.map(itemEp), lista.indexOf(ep), p && p.pos > 30 && !Usuario.vistos()[chaveEp(ep)] ? p.pos : 0);
  };
  /** Episódio do botão: o último aberto, se ficou no meio; o seguinte, se já terminou; senão o primeiro. */
  const epAlvo = () => {
    const prog = Usuario.progresso(), vistos = Usuario.vistos();
    let ult = null, em = 0, iv = -1;
    eps.forEach((e, i) => { 
      const p = prog[chaveEp(e)], v = vistos[chaveEp(e)];
      if (p && p.em > em) { em = p.em; ult = e; }
      if (v) { iv = i; if (v > em && eps[i + 1]) { em = v; ult = eps[i + 1]; } } // terminou este depois: o próximo
    });
    return ult || (iv >= 0 && eps[iv + 1]) || eps[0] || null;
  };

  // ---------- botões ----------
  const botoes = () => {
    const tinha = btns.contains(Foco.atual);
    const pos = tinha ? focaveis(btns).indexOf(Foco.atual) : 0;
    btns.innerHTML = ""; resto.innerHTML = "";
    const espera = (x) => btns.appendChild(h("div.procura", null, [h("div.spinner.p"), x]));
    const mostrarResto = (p, texto) => { if (p && p.dur) resto.appendChild(h("div.resto", null, [barra(p.pos / p.dur), texto || ""])); };
    if (!card) {
      if (!saiu()) btns.appendChild(h("div.btn.apagado.foc", null, [icone("Clock", 18), "Em breve"]));
      else if (fenix === null) espera("Procurando onde assistir…");
      else if (fenix.length) {
        btns.appendChild(botao("Assistir", { ico: "Play", pri: true, ok: () => Player.abrirFila([Object.assign(itemFilme(), { fontes: fenix, fenix: null })], 0, 0) }));
        if (fenix[0].q) btns.appendChild(h("span", { text: fenix[0].q.split(" ")[0], style: { fontSize: "12px", color: "var(--muted)" } }));
      }
    } else if (!ficha) espera(serie ? "Buscando os episódios…" : "Abrindo…");
    else if (serie) {
      const ep = epAlvo();
      if (!ep) {
        btns.appendChild(botao("Tentar de novo", { ico: "RefreshCw", pri: true, ok: () => { ficha = null; botoes(); buscarFicha(); } }));
        resto.appendChild(h("div.resto", { text: erro ? "Não consegui buscar os episódios. Confira a internet da TV." : "Nenhum episódio disponível agora." }));
      } else {
        const p = Usuario.progresso()[chaveEp(ep)];
        btns.appendChild(botao((p ? "Continuar" : "Assistir") + (ep[0] ? " T" + ep[0] + " E" + ep[1] : " episódio " + ep[1]), { ico: "Play", pri: true, ok: () => tocarEp(ep) }));
        mostrarResto(p);
      }
    } else {
      const p = Usuario.progresso()[kLista], meio = p && p.pos > 30 && (!p.dur || p.pos < p.dur * 0.95);
      btns.appendChild(botao(meio ? "Continuar de " + relogioCurto(p.pos) : "Assistir", { ico: "Play", pri: true, ok: () => Player.abrirFila([itemFilme()], 0, meio ? p.pos : 0) }));
      if (meio) {
        btns.appendChild(botao("Do início", { ico: "RotateCcw", soIco: true, ok: () => Player.abrirFila([itemFilme()], 0, 0) }));
        mostrarResto(p, p.dur ? "faltam " + Math.max(1, Math.round((p.dur - p.pos) / 60)) + " min" : "");
      }
    }
    if (d && d.trailer) btns.appendChild(botao("Trailer", { ico: "Film", ok: () => Plataforma.trailer(d.trailer) }));
    if (card) btns.appendChild(botao("Minha lista", { ico: Usuario.ehFav(kLista) ? "Check" : "Plus", soIco: true, ok: () => { trocarLista(card); botoes(); } }));
    const fs = focaveis(btns);
    if (Telas.topo() !== tela || Dialogo.aberto) return;
    if (tinha || !Foco.atual || !document.contains(Foco.atual)) {
      // enquanto procurava, o foco estava na Minha lista: quando o Assistir aparece, vai para ele
      const alvo = fs[tentou && pos < fs.length ? pos : 0] || Foco.naColuna(pag);
      if (alvo) Foco.definir(alvo);
      if (!card ? fenix !== null : ficha) tentou = true;
    }
  };

  // ---------- episódios ----------
  let epsLinha = null;
  const cartaoEp = (ep, extra, alvo) => {
    const prog = Usuario.progresso()[chaveEp(ep)], visto = Usuario.vistos()[chaveEp(ep)];
    const tem = fontesDe(ep[2], "dub").length > 0;
    const foto = extra && extra.imagem ? img(extra.imagem, "w500") : null;
    const el = h("div.epi.foc", null, [
      h("div.ft", { bg: foto }, [
        foto ? null : h("div.num", { text: ep[1] }), h("div.play", null, icone("Play", 20, { cheio: true })),
        visto ? h("div.ok", null, icone("Check", 15, { traco: 3 })) : ep === alvo ? h("div.prox", { text: "PRÓXIMO" }) : null,
        extra && extra.duracao ? h("div.dur", { text: duracaoTexto(extra.duracao) }) : null,
        prog && prog.dur && !visto ? h("div.bar", null, h("i", { style: { width: Math.round(100 * prog.pos / prog.dur) + "%" } })) : null,
      ]),
      h("h4", { text: ep[1] + ". " + ((extra && extra.nome) || "Episódio " + ep[1]) }),
      h("p", { text: (extra && extra.sinopse) || (tem ? "" : "Só pelas fontes extras") }),
    ]);
    el._ok = () => tocarEp(ep);
    return el;
  };
  const desenharEps = (focar) => {
    const lista = eps.filter((e) => e[0] === temp), alvo = epAlvo(), minha = temp;
    const tira = rola("x", "tira", { folga: 72 });
    epsLinha.innerHTML = "";
    epsLinha.appendChild(tira);
    $(".qtd", epsBox).textContent = plural(lista.length, "episódio", "episódios");
    const por = (extras) => {
      const f = Foco.atual && tira.contains(Foco.atual) ? focaveis(tira).indexOf(Foco.atual) : -1;
      tira._miolo.innerHTML = "";
      lista.forEach((e) => tira._miolo.appendChild(cartaoEp(e, extras[e[1]], alvo)));
      // de volta do player: no episódio que estava tocando; senão, no próximo a ver
      const tocou = lista.filter((e) => chaveEp(e) === Player.ultimaChave)[0];
      const i = f >= 0 ? f : lista.indexOf(tocou || alvo);
      epsLinha._ultimo = tira._miolo.children[Math.max(0, i)];
      if (epsLinha._ultimo) {
        const x = distancia(epsLinha._ultimo, tira._miolo, "x");
        if (x + 272 > 1280 - 72) rolarPara(tira, x - 72, true);
      }
      if (f >= 0 || focar) Foco.definir(epsLinha._ultimo);
    };
    por({});
    if (tmdbId && temp && Tmdb.temChave) Tmdb.temporada(tmdbId, temp).then((m) => { Object.keys(m).forEach((n) => { nomesEp[minha + ":" + n] = m[n].nome; }); if (temp === minha && tira.parentNode) por(m); }).catch(() => {});
  };
  const secaoEps = () => {
    epsBox.innerHTML = "";
    if (!eps.length) return;
    epsBox.appendChild(h("div.sec", null, ["Episódios", h("small.qtd"), h("span.dir", { text: d && d.proximo ? "Próximo: " + d.proximo : "" })]));
    if (temps.length > 1) {
      const tira = rola("x", "tira", { folga: 60 });
      tira._miolo.style.padding = "14px 48px 16px"; // espaço embaixo para o brilho do foco
      tira.style.marginBottom = "-16px";
      const lin = h("div.linha.lembra", null, tira);
      temps.forEach((n) => {
        const el = pilula(n === 0 ? "Extras" : "Temporada " + n, n === temp, () => {
          if (temp === n) return;
          temp = n;
          $$(".sel", tira).forEach((x) => x.classList.remove("sel"));
          el.classList.add("sel");
          desenharEps();
        });
        if (n === temp) lin._ultimo = el;
        tira._miolo.appendChild(el);
      });
      epsBox.appendChild(lin);
    }
    epsBox.appendChild(epsLinha = h("div.linha.lembra"));
    desenharEps();
  };

  // ---------- elenco, recomendações, QR Code ----------
  const secoes = () => {
    tmdbBox.innerHTML = "";
    if (!card && saiu() && fenix && !fenix.length) tmdbBox.appendChild(h("div.qr", null, [
      qrCode(SITE_W4LLE + (serie ? "/streaming/detalhes/tv/" : "/streaming/assistir/movie/") + t.id),
      h("div.tx", null, [h("h3", null, [icone("Tv", 16), "Não disponível na TV"]),
        h("p", { text: (serie ? "Esta série ainda não está no nosso catálogo." : "Não achamos este filme para tocar aqui.") + " Aponte a câmera do celular para o código e assista no site." }),
        h("small", { text: SITE_W4LLE.replace("https://", "") })]),
    ]));
    if (d && d.elenco.length) {
      const f = fileira("Elenco", () => d.elenco.map((p) => h("div.pes.foc", null, [
        h("div.ft" + (p.foto ? "" : ".semfoto"), { bg: img(p.foto, "w185") }, p.foto ? null : p.nome.split(" ").filter(Boolean).slice(0, 2).map((x) => x.charAt(0).toUpperCase()).join("")),
        h("b", { text: p.nome }), h("span", { text: p.papel }),
      ])));
      f._montar();
      tmdbBox.appendChild(f);
    }
    if (d && d.recomendacoes.length) { const f = fileira("Você também pode gostar", () => d.recomendacoes.map((x) => capa(x, 128))); f._montar(); tmdbBox.appendChild(f); }
    if (card && semTmdb) {
      // sem TMDB: outros da mesma categoria do catálogo
      const por = serie ? Cat.seriesPorCat : Cat.filmesPorCat;
      const cat = Object.keys(por).filter((c) => por[c].indexOf(card) >= 0)[0];
      const outros = cat ? por[cat].filter((c) => c !== card).slice(0, 20) : [];
      if (outros.length) { const f = fileira("Mais como este", () => outros.map((c) => capa(itemDoCard(c), 128))); f._montar(); tmdbBox.appendChild(f); }
    }
  };

  const buscarFicha = () => {
    erro = false;
    Cat.ficha(card.tipo, card.id).then((f) => { ficha = f || (serie ? { eps: [] } : { v: {} }); }).catch(() => { erro = true; ficha = serie ? { eps: [] } : { v: {} }; }).then(() => {
      if (!pag.parentNode) return;
      if (ficha.b && !Cat.fundo(card) && !(d && d.fundo)) porFundo(img(ficha.b, "w1280"));
      if (serie) {
        // extras (temporada 0) ficam no fim
        eps = (ficha.eps || []).slice().sort((a, b) => ((a[0] || 999) - (b[0] || 999)) || (a[1] - b[1]));
        temps = eps.map((e) => e[0]).filter((x, i, l) => l.indexOf(x) === i);
        const a = epAlvo();
        temp = a ? a[0] : null;
        secaoEps();
      }
      sinopse(); botoes();
      if (semTmdb) secoes();
    });
  };
  const buscarTmdb = () => {
    if (!Tmdb.temChave) return;
    acharTmdb(t).catch(() => null).then((id) => {
      if (!id) return null;
      tmdbId = id;
      return Tmdb.detalhes(t.tipo, id);
    }).then((x) => {
      if (!pag.parentNode) return;
      if (!x) { semTmdb = true; secoes(); return; }
      d = x;
      porLogo(nome, t, d.logo);
      textos();
      porFundo(img(d.fundo || t.fundo, "w1280"));
      if (serie && eps.length) { $(".dir", epsBox).textContent = d.proximo ? "Próximo: " + d.proximo : ""; if (!t.id) desenharEps(); }
      secoes();
      if (!card || d.trailer) botoes();
    }).catch(() => { semTmdb = true; if (pag.parentNode) secoes(); });
  };

  const tela = {
    montar(ui) {
      fundoImg = h("img");
      ui.appendChild(h("div.fundo", null, fundoImg));
      pag = rola("y", "pagina.linhas", { bloco: true, folga: 24 });
      rot = h("div.rot"); nome = h("div"); meta = h("div.meta"); sin = h("div.sin");
      btns = h("div.btns.linha"); btns._topo = true;
      resto = h("div"); epsBox = h("div"); tmdbBox = h("div");
      pag._miolo.appendChild(h("div.dtopo" + (card ? "" : ".semrot"), null, [rot, nome, meta, sin, btns, resto]));
      pag._miolo.appendChild(epsBox); pag._miolo.appendChild(tmdbBox);
      ui.appendChild(pag);
      porLogo(nome, t, null);
      textos();
      const f = card ? Cat.fundo(card) || t.fundo : t.fundo;
      if (f) porFundo(img(f, "w1280"));
      botoes();
      if (card) buscarFicha();
      else if (serie || !saiu()) { fenix = []; secoes(); botoes(); }
      else Fenix.fontes({ tipo: "f", tmdb: t.id }).then((l) => { fenix = l; if (pag.parentNode) { secoes(); botoes(); } });
      buscarTmdb();
      return focaveis(btns)[0];
    },
    voltou() {
      if (!card || !ficha) return null;
      const noEp = tela._foco && epsLinha && epsLinha.contains(tela._foco), i = noEp ? focaveis(epsLinha).indexOf(tela._foco) : -1;
      Foco.soltar();
      if (serie && eps.length) {
        const a = eps.filter((e) => chaveEp(e) === Player.ultimaChave)[0];
        if (a && a[0] !== temp) { temp = a[0]; secaoEps(); } else desenharEps();
      }
      botoes();
      return noEp ? epsLinha._ultimo || focaveis(epsLinha)[i] : focaveis(btns)[0];
    },
    entrar() { return focaveis(btns)[0] || focaveis(pag)[0]; },
  };
  return tela;
}
const SITE_W4LLE = "https://w4lle-tv.vercel.app";

// ======================= Ao vivo =======================

function TelaAoVivo() {
  const agora = () => Date.now();
  const grupos = () => [
    { id: "rec", nome: "Recentes", ico: "History", canais: () => Usuario.canaisRecentes() },
    { id: "fav", nome: "Minha lista", ico: "Bookmark", canais: () => Usuario.canaisSalvos() },
  ].filter((g) => g.canais().length).concat(
    Cat.categorias.canais.slice(0, 1).map((c) => ({ id: c.id, nome: c.nome, canais: () => Cat.canaisDe(c.id) })),
    [{ id: "", nome: "Todos", canais: () => Cat.canais }],
    Cat.categorias.canais.slice(1).map((c) => ({ id: c.id, nome: c.nome, canais: () => Cat.canaisDe(c.id) })));
  let gs = grupos(), sel = null, canais = [], montados = 0, lista, colG, painel, box, pinfo, rel, focado = null, previa = null, t1 = null;
  const LOTE = 40;

  const faltam = (p) => { const m = Math.max(0, Math.round((p.fim - agora()) / 60000)); return "falta " + (m >= 60 ? Math.floor(m / 60) + " h " + (m % 60) + " min" : m + " min"); };
  const programa = (el) => {
    const c = el._canal, ps = Cat.programas(c), t = agora();
    const cur = ps.filter((p) => p.ini <= t && t < p.fim)[0], prox = ps.filter((p) => p.ini > t)[0];
    const novo = h("div.prg", null, [
      h("div.ag", { text: cur ? cur.t : (Cat.categorias.canais.filter((x) => x.id === c.c)[0] || {}).nome || "Sem guia de programação" }),
      cur ? h("div.se", null, [barra((t - cur.ini) / Math.max(1, cur.fim - cur.ini)), h("span.corta", { text: prox ? "A seguir: " + prox.t : "Até " + hora(cur.fim) })]) : null,
    ]);
    const velho = $(".prg", el);
    velho.parentNode.replaceChild(novo, velho);
  };
  const marca = (el) => { const nm = $(".nm", el), i = $(".ico", nm); if (i) i.remove(); if (Usuario.ehFav("c:" + el._canal.id)) nm.insertBefore(icone("Bookmark", 13), $(".selo", nm)); };
  /** Qualidade da primeira fonte, quando o nome do canal já não diz. */
  const qualDe = (c) => { const q = c.f && c.f[0] && c.f[0].q; return q && !(new RegExp(" " + q.split(" ")[0].replace(/[^\w]/g, "") + "$")).test(c.n) ? q : ""; };
  const linhaCanal = (c, i) => {
    const el = h("div.ch.foc.linha", { "data-id": c.id }, [
      h("div.num", { text: i + 1 }), logoCanal(c),
      h("div.tx", null, [h("div.nm", null, [h("span.corta", { text: c.n }), qualDe(c) ? h("span.q", { text: qualDe(c) }) : null, h("div.selo.p", { text: "AO VIVO" })]), h("div.prg")]),
    ]);
    el._canal = c;
    if (previa && previa.id === c.id) el.classList.add("tocando");
    programa(el); marca(el);
    el._aoFocar = () => { focado = c; clearTimeout(el._t); el._t = setTimeout(() => { if (focado === c) desenharPainel(); }, 120); };
    el._ok = () => {
      if (previa && previa.id === c.id && Player.ativo) { Player.abrirCanal(canais, i, sel); return; }
      previa = c;
      tocando();
      box.classList.remove("video");
      Player.previa(c, box, canais, i);
      desenharPainel();
    };
    el._longo = () => { toast(Usuario.trocarFav("c:" + c.id) ? "Adicionado à Minha lista" : "Tirado da Minha lista"); marca(el); };
    return el;
  };
  const tocando = () => $$(".ch", lista).forEach((x) => x.classList.toggle("tocando", !!previa && x._canal.id === previa.id));
  const montarMais = () => { const fim = Math.min(canais.length, montados + LOTE); for (; montados < fim; montados++) lista._miolo.appendChild(linhaCanal(canais[montados], montados)); };
  const mostrarGrupo = (id) => {
    sel = id;
    store("cat_live", id);
    canais = gs.filter((g) => g.id === id)[0].canais();
    montados = 0;
    lista._miolo.innerHTML = ""; lista._ultima = null;
    rolarPara(lista, 0, true);
    if (!canais.length) lista._miolo.appendChild(aviso("Tv", "Nenhum canal aqui"));
    montarMais();
    if (!previa) { focado = null; desenharPainel(); } // até escolher um canal, o quadro fica "aguardando sinal"
  };
  const desenharPainel = () => {
    const c = previa || focado;
    const video = !!previa && Player.ativo;
    box.classList.toggle("video", video);
    const velha = $(".lg", box);
    $$(".espera, .q", box).forEach((x) => x.remove());
    pinfo.innerHTML = "";
    $(".selo", box).style.display = c ? "" : "none";
    if (!c) {
      velha.style.backgroundImage = ""; velha.textContent = "";
      box.appendChild(h("div.espera", null, [icone("Radio", 28), "Aguardando sinal"]));
      pinfo.appendChild(h("div.escolha", { text: "Escolha um canal e aperte OK para ver a prévia aqui." }));
      return;
    }
    box.replaceChild(logoCanal(c), velha);
    if (qualDe(c)) box.appendChild(h("div.q", { text: qualDe(c) }));
    const noCanal = Foco.atual && Foco.atual._canal;
    const cheia = previa && (!noCanal || noCanal.id === previa.id);
    pinfo.appendChild(h("div.dica", null, [icone(cheia ? "Tv" : "Radio", 13), !previa ? "OK: ver a prévia" : cheia ? "OK de novo: tela cheia" : "OK: trocar a prévia para este canal"]));
    const ps = Cat.programas(c), t = agora(), cur = ps.filter((p) => p.ini <= t && t < p.fim)[0];
    pinfo.appendChild(h("div.qual", { text: c.n.toUpperCase() }));
    pinfo.appendChild(h("h3", { text: cur ? cur.t : "Sem guia de programação" }));
    if (cur) {
      pinfo.appendChild(h("div.sub", { text: hora(cur.ini) + " – " + hora(cur.fim) + "  ·  " + faltam(cur) }));
      pinfo.appendChild(barra((t - cur.ini) / Math.max(1, cur.fim - cur.ini)));
      if (cur.d) pinfo.appendChild(h("div.desc", { text: cur.d }));
    }
    const prox = ps.filter((p) => p.ini > t).slice(0, 3);
    if (prox.length) pinfo.appendChild(h("div.seg", null, [h("span.rotulo", { text: "A SEGUIR" })].concat(prox.map((p) => h("div.corta", null, [h("span", { text: hora(p.ini) }), p.t])))));
  };
  const desenharGrupos = () => {
    colG._miolo.innerHTML = "";
    gs.forEach((g) => {
      const el = h("div.cat.foc.linha" + (g.id === sel ? ".sel" : ""), { "data-g": g.id }, [g.ico ? icone(g.ico, 16) : null, h("span", { text: g.nome }), h("i", { text: g.canais().length })]);
      el._aoFocar = () => {
        clearTimeout(t1);
        t1 = setTimeout(() => {
          if (sel === g.id || Foco.atual !== el) return;
          $$(".sel", colG).forEach((x) => x.classList.remove("sel"));
          el.classList.add("sel");
          mostrarGrupo(g.id);
        }, 300);
      };
      el._ok = () => Foco.mover("right");
      if (g.id === sel) { colG._ultima = el; el._ultimo = el; }
      colG._miolo.appendChild(el);
    });
  };
  let relT = null;
  const tela = {
    montar(ui) {
      rel = h("div.relogio", { text: hora(agora()) });
      ui.appendChild(h("div.cabv", null, [h("div.h1", { text: "Ao vivo" }), h("div.selo", { text: "AO VIVO" }), rel]));
      colG = rola("y", "cats.linhas", { folga: 70 });
      lista = rola("y", "chs.linhas", { folga: 112 });
      box = h("div.pbox", null, [h("div.lg"), h("div.selo.p", { text: "AO VIVO" })]);
      pinfo = h("div");
      painel = h("div.pre", null, [box, pinfo]);
      [colG, lista, painel].forEach((x) => ui.appendChild(x));
      colG._sai = { right: () => {
        // se a troca de grupo ainda estava esperando, faz agora
        const g = Foco.atual && Foco.atual.getAttribute("data-g");
        if (g != null && g !== String(sel)) { clearTimeout(t1); $$(".sel", colG).forEach((x) => x.classList.remove("sel")); Foco.atual.classList.add("sel"); mostrarGrupo(gs.filter((x) => String(x.id) === g)[0].id); }
        return Foco.naColuna(lista);
      } };
      lista._sai = { left: () => $(".sel", colG) };
      const g = store("cat_live"), padrao = Cat.categorias.canais[0] ? Cat.categorias.canais[0].id : "";
      sel = gs.some((x) => x.id === g) ? g : padrao;
      desenharGrupos();
      mostrarGrupo(sel);
      Cat.carregarGuia().then(() => { if (lista.parentNode) { $$(".ch", lista).forEach(programa); desenharPainel(); } });
      relT = setInterval(() => {
        rel.textContent = hora(agora());
        if (new Date().getSeconds() < 15 && Telas.topo() === tela) { $$(".ch", lista).forEach(programa); desenharPainel(); }
      }, 15000);
      return null;
    },
    focou(el) {
      if (el._canal && canais.indexOf(el._canal) >= montados - 10) montarMais();
    },
    entrar() { return previa ? Foco.naColuna(lista) : $(".sel", colG) || Foco.naColuna(lista); },
    atualizarPainel() { if (!Player.ativo) { previa = null; tocando(); } desenharPainel(); },
    /** Voltou da tela cheia: a prévia segue no canal que estava tocando (trocado com ▲▼ ou não), sem recarregar. */
    voltou() {
      previa = Player.ativo && Player.canalAtual ? Player.canalAtual : null;
      tocando();
      if (!previa) { desenharPainel(); return null; }
      const i = canais.indexOf(previa);
      while (i >= montados && montados < canais.length) montarMais();
      const el = $(".ch[data-id='" + previa.id + "']", lista);
      focado = previa;
      Player.mostrarPrevia(box);
      desenharPainel();
      return el;
    },
    esconder() { if (Player.modo === "previa") Player.esconderVideo(); },
    voltar() {
      if (previa && !Nav.noMenu()) { previa = null; Player.parar(); tocando(); desenharPainel(); return true; }
      if (Foco.atual && Foco.atual._canal) { Foco.definir($(".sel", colG)); return true; }
      return voltarParaMenu();
    },
    sair() { clearInterval(relT); clearTimeout(t1); Player.parar(); },
  };
  return tela;
}

// ======================= Eventos (futebol) =======================

function TelaEventos() {
  let aba = "hoje", cab, lista, painel, aberto = null, relT = null, tentou = false, falhou = false, novaT = null, assinatura = "";
  const vivo = (j) => j.estado === "in";
  /** Escudo do time; sem escudo (alguns times pequenos não têm), as três primeiras letras. */
  const escudo = (t, g) => {
    const el = h("div.esc" + (g ? ".g" : ""));
    const sigla = () => { t.logo = null; el.innerHTML = ""; el.classList.add("semlogo"); el.textContent = t.nome.slice(0, 3).toUpperCase(); };
    if (t.logo) el.appendChild(h("img", { src: t.logo, onerror: sigla })); else sigla();
    return el;
  };
  const linhaJogo = (j) => {
    const of = Eventos.oficiais(j, Cat.transmissoes).map((e) => e.n);
    const el = h("div.jogo.foc.linha" + (j.id === aberto ? ".aberto" : ""), { "data-j": j.id }, [
      h("div.qd" + (vivo(j) ? ".vivo" : ""), { text: Eventos.quando(j) }),
      h("div.ct", null, [
        h("div.ts", null, [h("span", { text: j.casa.nome }), escudo(j.casa), h("b" + (j.placar === "x" ? ".x" : ""), { text: j.placar }), escudo(j.fora), h("span", { text: j.fora.nome })]),
        h("div.lgj", { text: [j.liga].concat(of.length ? of.slice(0, 3).join(", ") : []).join("  ·  ") }),
      ]), h("div.fim"),
    ]);
    el._aoFocar = () => { if (aberto === j.id) return; aberto = j.id; $$(".aberto", lista).forEach((x) => x.classList.remove("aberto")); el.classList.add("aberto"); desenharPainel(); };
    el._ok = () => { const a = Foco.naColuna(painel); if (a) Foco.definir(a); else toast("Este jogo ainda não tem canal na nossa lista"); };
    return el;
  };
  const tocarCanal = (c) => Player.abrirCanal([c], 0, null);
  const desenharPainel = () => {
    const j = aberto && Eventos.jogos[aberto], noPainel = Foco.atual && painel.contains(Foco.atual) ? focaveis(painel).indexOf(Foco.atual) : -1;
    const m = painel._miolo;
    m.innerHTML = ""; painel._ultima = null;
    rolarPara(painel, 0, true);
    if (!j) return;
    m.appendChild(h("div.placar", null, [
      h("div.lj", null, [j.ligaLogo ? h("i", { bg: j.ligaLogo }) : null, j.liga]),
      h("div.tt", null, [h("div", null, [escudo(j.casa, 1), j.casa.nome]), h("b", { text: j.placar }), h("div", null, [escudo(j.fora, 1), j.fora.nome])]),
      h("div.lg2" + (vivo(j) ? ".vivo" : ""), { text: Eventos.legenda(j) }),
    ]));
    const o = Eventos.onde(j, Cat);
    if (o.oficiais.length) {
      m.appendChild(h("div.rotj", { text: "Transmissão oficial" }));
      m.appendChild(h("div.ofis", null, o.oficiais.slice(0, 3).map((e) => h("div.ofi", null, [e.i ? h("i", { bg: e.i }) : null, e.n]))));
    }
    if (o.canais.length) m.appendChild(h("div.rotj", { text: o.relacionados ? "Canais relacionados" : "Onde assistir" }));
    o.canais.forEach((c) => {
      const princ = h("div.cjc.foc", null, [logoCanal({ l: c.logo, n: c.nome }), h("b", { text: c.nome }), h("span", { text: qualidade(c.opcoes[0]) }), icone("Play", 16, { cheio: true })]);
      princ._ok = () => tocarCanal(c.opcoes[0]);
      m.appendChild(h("div.cj.linha.primeiro", null, [princ].concat(c.opcoes.slice(1, 3).map((x) => pilula(qualidade(x) || "Outra", false, () => tocarCanal(x))))));
    });
    if (o.aviso) m.appendChild(h("div.aviso", { text: o.aviso, style: { padding: "34px 20px" } }));
    if (noPainel >= 0) Foco.definir(focaveis(painel)[noPainel] || focaveis(painel)[0] || $(".aberto", lista));
  };
  const desenhar = (forcar) => {
    const secs = Eventos.secoes(aba);
    const ass = JSON.stringify([aba, tentou, falhou, secs.map((s) => [s.titulo, s.jogos.map((j) => [j.id, j.placar, j.situacao, j.estado])])]);
    if (!forcar && ass === assinatura) return;
    assinatura = ass;
    const naLista = Foco.atual && lista.contains(Foco.atual);
    const m = lista._miolo;
    m.innerHTML = "";
    const todos = [].concat.apply([], secs.map((s) => s.jogos));
    if (!todos.some((j) => j.id === aberto)) { aberto = todos[0] ? todos[0].id : null; rolarPara(lista, 0, true); }
    if (!todos.length) {
      m.appendChild(!tentou ? h("div.aviso", null, [h("div.spinner", { style: { margin: "40px auto 18px" } }), h("b", { text: "Buscando os jogos…" }), "Isso leva alguns segundos."])
        : falhou ? aviso("Trophy", "Não deu para buscar os jogos.", "Confira a internet da TV. A tela tenta de novo sozinha.")
          : aviso("Trophy", aba === "hoje" ? "Nenhum jogo agora" : aba === "proximos" ? "Nenhum jogo nos próximos dias" : "Nenhum jogo encerrado", aba === "hoje" ? "Veja em Próximos o que vem por aí." : "A lista se atualiza sozinha."));
    }
    secs.forEach((s) => { m.appendChild(h("div.secj", { text: s.titulo })); s.jogos.forEach((j) => m.appendChild(linhaJogo(j))); });
    const el = $(".aberto", lista);
    if (el) { lista._ultima = el; el._ultimo = el; }
    if (naLista) Foco.definir(el || $(".sel", cab));
    desenharPainel();
  };
  const atualizar = async () => {
    const minha = aba;
    const ok = await (aba === "hoje" ? Eventos.atualizarHoje() : Eventos.atualizarSemana());
    if (!lista.parentNode || minha !== aba) return;
    tentou = true; falhou = !ok;
    if (Telas.topo() === tela) desenhar();
    clearTimeout(novaT);
    if (!ok) novaT = setTimeout(() => { if (Telas.topo() === tela && !document.hidden) atualizar(); }, 15000);
  };
  const tela = {
    montar(ui) {
      const trocar = (id, el) => { if (aba === id) return; aba = id; tentou = falhou = false; aberto = null; $$(".sel", cab).forEach((x) => x.classList.remove("sel")); el.classList.add("sel"); desenhar(true); atualizar(); };
      cab = h("div.cabv.linha.lembra", null, [h("div.h1", { text: "Eventos" })].concat([["hoje", "Hoje"], ["proximos", "Próximos"], ["encerrados", "Encerrados"]].map((a) => {
        const el = pilula(a[1], a[0] === aba, () => trocar(a[0], el));
        el._aoFocar = () => { clearTimeout(cab._t); cab._t = setTimeout(() => { if (Foco.atual === el) trocar(a[0], el); }, 350); };
        return el;
      })));
      cab._ultimo = $(".sel", cab);
      lista = rola("y", "jogos.linhas", { folga: 60 });
      painel = rola("y", "painel.linhas", { folga: 40 });
      cab._sai = { down: () => Foco.naColuna(lista) };
      lista._sai = { up: () => $(".sel", cab), right: () => Foco.naColuna(painel) };
      painel._sai = { left: () => $(".aberto", lista), up: () => $(".sel", cab) };
      [cab, lista, painel].forEach((x) => ui.appendChild(x));
      desenhar(true);
      atualizar();
      relT = setInterval(() => { if (!document.hidden && Telas.topo() === tela) atualizar(); }, 60000);
      Promise.all([Cat.carregarGuia(), Cat.carregarTransmissoes()]).then(() => { if (lista.parentNode && Telas.topo() === tela) desenhar(true); });
      return null;
    },
    voltou() { desenhar(); return null; },
    entrar() { return Foco.naColuna(lista) || $(".sel", cab); },
    voltar() {
      if (Foco.atual && painel.contains(Foco.atual)) { Foco.definir($(".aberto", lista)); return true; }
      return voltarParaMenu();
    },
    sair() { clearInterval(relT); clearTimeout(novaT); },
  };
  return tela;
}

// ======================= Busca =======================

const GENEROS_BUSCA = [["Ação e Aventura", 28, 10759], ["Comédia", 35, 35], ["Ficção e Fantasia", 878, 10765], ["Terror e Suspense", 27, 9648], ["Drama", 18, 18], ["Animação", 16, 16]];

function TelaBusca() {
  let termo = "", filtro = "tudo", genero = null, campo, tec, res, tBusca = null, vez = 0, ultimo = "";
  const m = () => res._miolo;
  const pilulas = (ops, sel, ok) => {
    const tira = rola("x", "tira", { folga: 40 });
    tira._miolo.style.padding = "8px 48px 6px 16px";
    ops.forEach((o) => tira._miolo.appendChild(pilula(o[1], o[0] === sel, () => ok(o[0]), o[2], "fina" + (o[3] ? "." + o[3] : ""))));
    return h("div.linha.lembra", null, tira);
  };
  /** Redesenha a coluna da direita; se o foco estava nela, volta para a mesma linha. */
  const trocarResultados = (f) => {
    const nela = Foco.atual && res.contains(Foco.atual);
    m().innerHTML = ""; res._ultima = null;
    f();
    rolarPara(res, 0, true);
    if (nela) { const alvo = $(".pil.sel", res) || focaveis(res)[0]; if (alvo) Foco.definir(alvo); else Foco.definir(focaveis(tec)[0]); }
  };
  const grade = (l) => { const c = h("div"); Grade(c, 6).por(l.map((t) => capa(t, 128, { ok: () => { guardar(); abrirItem(t); } }))); m().appendChild(c); };
  const guardar = () => {
    const q = termo.trim();
    if (q.length < 2) return;
    store("buscas", [q].concat((store("buscas") || []).filter((x) => x.toLowerCase() !== q.toLowerCase())).slice(0, 8));
  };
  const doCatalogo = (q) => {
    const achados = [];
    const testar = (c) => { const n = semAcento(c.t), i = n.indexOf(q); if (i >= 0) achados.push([i === 0 ? 0 : n.charAt(i - 1) === " " ? 1 : 2, c]); };
    Object.keys(Cat.seriePorId).forEach((id) => testar(Cat.seriePorId[id]));
    Object.keys(Cat.filmePorId).forEach((id) => testar(Cat.filmePorId[id]));
    return achados.sort((a, b) => a[0] - b[0]).slice(0, 60).map((x) => itemDoCard(x[1]));
  };
  const vazio = () => {
    const minha = ++vez;
    trocarResultados(() => {
      const rec = store("buscas") || [];
      if (rec.length) {
        m().appendChild(h("div.rotulo", { text: "BUSCAS RECENTES" }));
        m().appendChild(pilulas(rec.map((x) => [x, x, "Clock"]).concat([["\n", "Limpar", "X", "solta"]]), null, (x) => { if (x === "\n") { store("buscas", null); vazio(); return; } termo = x; escrever(); buscar(); }));
      }
      if (Tmdb.temChave) m().appendChild(pilulas([[null, "Em Alta", "TrendingUp"]].concat(GENEROS_BUSCA.map((g) => [g[1], g[0]])), genero, (g) => { genero = g; vazio(); }));
      const g = GENEROS_BUSCA.filter((x) => x[1] === genero)[0];
      m().appendChild(h("div.sec", { text: g ? "Explorando: " + g[0] : Tmdb.temChave ? "Em Alta Nesta Semana" : "No catálogo" }));
      if (!Tmdb.temChave) { grade(destaquesDoCatalogo().concat(Object.keys(Cat.filmePorId).slice(0, 25).map((id) => itemDoCard(Cat.filmePorId[id])))); return; }
      const cx = h("div");
      m().appendChild(cx);
      const p = g ? Promise.all([Tmdb.lista("/discover/movie?with_genres=" + g[1] + "&sort_by=popularity.desc"), Tmdb.lista("/discover/tv?with_genres=" + g[2] + "&without_genres=" + SEM_TV + "&sort_by=popularity.desc")])
        .then((r) => { const out = []; for (let i = 0; i < 20; i++) r.forEach((l) => { if (l[i]) out.push(l[i]); }); return out; }) : Tmdb.lista("/trending/all/week");
      p.then((l) => { if (vez === minha && cx.parentNode) Grade(cx, 6).por(l.filter((t) => t.poster).slice(0, 36).map((t) => capa(t, 128))); }).catch(() => {});
    });
  };
  const buscar = () => {
    clearTimeout(tBusca);
    if (termo.trim() !== ultimo) { ultimo = termo.trim(); filtro = "tudo"; }
    const q = semAcento(termo).trim(), minha = ++vez;
    if (q.length < 2) { vazio(); return; }
    const nossos = doCatalogo(q);
    const canais = Cat.canais.filter((c) => semAcento(c.n).indexOf(q) >= 0).slice(0, 24);
    const mostrarTudo = (tmdb) => trocarResultados(() => {
      m().appendChild(pilulas([["tudo", "Tudo"], ["movie", "Filmes"], ["tv", "Séries"]].concat(canais.length ? [["canais", "Canais"]] : []), filtro, (f) => { filtro = f; mostrarTudo(tmdb); }));
      if (canais.length && (filtro === "tudo" || filtro === "canais")) {
        const f = fileira(["Canais ao vivo", h("small", { text: canais.length })], () => canais.map((c, i) => cartaoCanal(c, canais, i, guardar)));
        f._montar();
        m().appendChild(f);
      }
      // os do nosso catálogo com o mesmo código do TMDB viram um só
      const ja = {}, l = [];
      const por = (t) => { const c = nossoCard(t), k = c ? c.tipo + c.id : t.tipo + "#" + t.id; if (!ja[k] && (t.poster || t.card)) { ja[k] = 1; l.push(t); } };
      const comeca = nossos.filter((t) => semAcento(t.titulo).indexOf(q) === 0);
      if (tmdb) tmdb.forEach(por); else comeca.forEach(por);
      nossos.forEach(por);
      const vis = filtro === "canais" ? [] : l.filter((t) => filtro === "tudo" || t.tipo === filtro);
      if (vis.length) { m().appendChild(h("div.sec", { text: "Resultados para \"" + termo.trim() + "\"" })); grade(vis.slice(0, 72)); }
      else if (!canais.length || filtro === "movie" || filtro === "tv") m().appendChild(tmdb === undefined ? h("div.aviso", { text: "Buscando…" }) : aviso("Search", "Nada encontrado para \"" + termo.trim() + "\"", "Tente só uma parte do nome (ex.: \"vingad\" em vez do título inteiro)."));
    });
    mostrarTudo(Tmdb.temChave ? undefined : null);
    if (Tmdb.temChave) Tmdb.buscar(termo).catch(() => null).then((l) => { if (vez === minha && res.parentNode) mostrarTudo(l); });
  };
  const escrever = () => { campo.innerHTML = ""; campo.appendChild(icone("Search", 18)); campo.appendChild(termo ? document.createTextNode(termo + "|") : h("span", { text: "Buscar filmes, séries, canais..." })); };
  const digitar = (f) => { termo = f(termo).slice(0, 40); escrever(); clearTimeout(tBusca); tBusca = setTimeout(buscar, 450); };
  /** Teclado da própria TV (com voz, nas que têm): escreve no mesmo campo. */
  const tecladoDaTv = () => {
    const el = h("input", { type: "text", autocomplete: "off" });
    el.value = termo;
    campo.innerHTML = ""; campo.appendChild(icone("Search", 18)); campo.appendChild(el);
    el.oninput = () => { termo = el.value.slice(0, 40); clearTimeout(tBusca); tBusca = setTimeout(buscar, 450); };
    el.onblur = () => { el.onblur = null; escrever(); buscar(); };
    el.focus();
  };
  return {
    guardar: true,
    montar(ui) {
      tec = h("div.tec.linhas");
      tec.appendChild(campo = h("div.campo"));
      escrever();
      ["abcdef", "ghijkl", "mnopqr", "stuvwx", "yz1234", "567890"].forEach((l) => tec.appendChild(h("div.tl.linha.indice", null, l.split("").map((x) => {
        const el = h("div.tecla.foc", { text: x.toUpperCase() });
        el._ok = () => digitar((t) => t + x);
        return el;
      }))));
      const esp = (ico, t, f) => { const el = h("div.tecla.txt.foc", { "aria-label": t }, ico ? icone(ico, 17) : t); el._ok = f; return el; };
      tec.appendChild(h("div.tl.linha", null, [esp("Space", "Espaço", () => digitar((t) => (t ? t + " " : t))), esp("Delete", "Apagar", () => digitar((t) => t.slice(0, -1))), esp(null, "Limpar", () => { termo = ""; escrever(); buscar(); })]));
      const daTv = h("div.tecla.txt.larga.foc", { "aria-label": "Teclado da TV" }, [icone("Mic", 17), h("b", { text: "Teclado do sistema / voz" })]);
      daTv._ok = tecladoDaTv;
      tec.appendChild(h("div.tl.linha", null, daTv));
      res = rola("y", "res.linhas", { bloco: true, folga: 20 });
      tec._sai = { right: () => Foco.naColuna(res) };
      res._sai = { left: () => Foco.naColuna(tec) };
      ui.appendChild(tec); ui.appendChild(res);
      vazio();
      return null;
    },
    /** Teclado de verdade (ou o do celular ligado à TV) também escreve. */
    tecla(e) {
      if (Nav.noMenu() || (document.activeElement && document.activeElement.tagName === "INPUT") || !e.key || e.key.length !== 1 || e.keyCode < 48 || e.keyCode > 90) return false;
      digitar((t) => t + e.key);
      return true;
    },
    entrar() { return Foco.naColuna(tec); },
    voltar() {
      if (Foco.atual && res.contains(Foco.atual)) { Foco.definir(Foco.naColuna(tec)); return true; }
      return voltarParaMenu();
    },
  };
}

// ======================= Minha lista =======================

const GRUPOS_LISTA = [["Todos", null], ["Ação/Aventura", /a[cç][aã]o|aventura/i], ["Comédia", /com[eé]dia/i], ["Terror/Suspense", /terror|suspense|mist[eé]rio/i],
  ["Ficção/Fantasia", /fic[cç][aã]o|fantasia|sci/i], ["Drama", /drama/i], ["Animação", /anima[cç]/i]];

function TelaLista() {
  let pag, aba = "ver", genero = 0, tipo = 0, ano = null, ordem = 0;
  const TIPOS = ["Tipo: todos", "Filmes", "Séries"], ORD = ["Ordem: padrão", "Mais novos", "A-Z"];
  const itens = () => {
    const chaves = [];
    if (aba === "ver") Usuario.favs().forEach((k) => chaves.push(k));
    else { const v = Usuario.vistos(); Object.keys(v).sort((a, b) => v[b] - v[a]).forEach((k) => { const p = k.split(":"), x = (p[0] === "e" ? "s" : p[0]) + ":" + p[1]; if (chaves.indexOf(x) < 0) chaves.push(x); }); }
    return chaves.map((k) => { const p = k.split(":"); return p[0] === "c" ? null : Cat.card(p[0], +p[1]); }).filter(Boolean);
  };
  const icoSec = (nome, cls) => { const i = icone(nome, 18); if (cls) i.setAttribute("class", "ico " + cls); return i; };
  const desenhar = (focar) => {
    const m = pag._miolo;
    m.innerHTML = "";
    const todos = itens(), canais = aba === "ver" ? Usuario.canaisSalvos() : [];
    const pil = (texto, sel, f, chave, ico, cls) => { const el = pilula(texto, sel, () => { f(); desenhar(chave); }, ico, cls == null ? "fina" : cls); el.setAttribute("data-k", chave); return el; };
    const abas = (id, texto) => pil(texto, aba === id, () => { if (aba !== id) { aba = id; genero = tipo = ordem = 0; ano = null; } }, id, null, "");
    const l1 = h("div.linha.cab", { style: { padding: "96px 48px 18px" } }, [
      icone("Bookmark", 26), h("div.h1", { text: "Minha Lista", style: { margin: "0 28px 0 12px" } }), h("div.segm", null, [abas("ver", "Para Assistir"), abas("visto", "Já Assistidos")]),
    ]);
    l1._topo = true;
    m.appendChild(l1);
    const anos = todos.map((c) => c.a).filter((x, i, l) => x && l.indexOf(x) === i).sort((a, b) => b - a);
    if (ano && anos.indexOf(ano) < 0) ano = null;
    if (todos.length) {
      const tira = rola("x", "tira", { folga: 60 });
      tira._miolo.style.padding = "2px 48px 18px";
      GRUPOS_LISTA.forEach((g, i) => tira._miolo.appendChild(pil(g[0], genero === i, () => { genero = i; }, "g" + i)));
      tira._miolo.appendChild(h("div.sep"));
      tira._miolo.appendChild(pil(TIPOS[tipo], !!tipo, () => { tipo = (tipo + 1) % 3; }, "tipo", "Film"));
      tira._miolo.appendChild(pil(ano ? String(ano) : "Ano: todos", !!ano, () => { ano = ano ? anos[anos.indexOf(ano) + 1] || null : anos[0] || null; }, "ano", "Clock"));
      tira._miolo.appendChild(pil(ORD[ordem], !!ordem, () => { ordem = (ordem + 1) % 3; }, "ordem", "SlidersHorizontal"));
      if (genero || tipo || ano || ordem) tira._miolo.appendChild(pil("Limpar", false, () => { genero = tipo = ordem = 0; ano = null; }, "ordem", "X", "fina.solta"));
      const l2 = h("div.linha.lembra", null, tira);
      l2._topo = true;
      m.appendChild(l2);
    }
    if (canais.length) { const f = fileira([icoSec("Radio", "vivo"), "Canais salvos", h("small", { text: canais.length })], () => canais.map((c, i) => cartaoCanal(c, canais, i))); f._montar(); m.appendChild(f); }
    let l = todos.filter((c) => (!GRUPOS_LISTA[genero][1] || (c.g || []).some((g) => GRUPOS_LISTA[genero][1].test(g))) && (!tipo || c.tipo === (tipo === 1 ? "f" : "s")) && (!ano || c.a === ano));
    if (ordem === 2) l = l.sort((a, b) => a.t.localeCompare(b.t)); else if (ordem === 1) l = l.sort((a, b) => (b.a || 0) - (a.a || 0));
    if (l.length) {
      m.appendChild(h("div.sec", null, [icoSec(aba === "ver" ? "Bookmark" : "CircleCheck"), aba === "ver" ? "Filmes e séries" : "Já assistidos", h("small", { text: l.length.toLocaleString("pt-BR") })]));
      const cx = h("div");
      Grade(cx, 7).por(l.slice(0, 210).map((c) => capa(itemDoCard(c), 155)));
      m.appendChild(cx);
    } else if (todos.length) m.appendChild(aviso("Bookmark", "Nenhum título com os filtros selecionados.", null, [botao("Limpar filtros", { ico: "X", ok: () => { genero = tipo = ordem = 0; ano = null; desenhar("ordem"); } })]));
    else if (!canais.length) m.appendChild(aviso(aba === "ver" ? "Bookmark" : "CircleCheck", "Você ainda não tem nenhum título nesta aba.",
      aba === "ver" ? "Segure o botão OK em um filme, série ou canal para guardar aqui." : "Os filmes e séries que você terminar de ver aparecem aqui."));
    if (focar) Foco.definir($("[data-k='" + focar + "']", pag) || focaveis(pag)[0]);
  };
  const tela = {
    montar(ui) { pag = rola("y", "pagina.linhas.lis", { ancora: 60 }); ui.appendChild(pag); desenhar(); return null; },
    sincronizou() { if (Telas.topo() === tela && !(Foco.atual && pag.contains(Foco.atual))) desenhar(); },
    voltou() {
      const f = tela._foco, i = f && pag.contains(f) ? focaveis(pag).indexOf(f) : -1;
      desenhar();
      const fs = focaveis(pag);
      return i >= 0 ? fs[Math.min(i, fs.length - 1)] : null;
    },
    entrar() { rolarPara(pag, 0); return $(".pil.sel", pag); },
    voltar: voltarParaMenu,
  };
  return tela;
}

// ======================= Ajustes e conta =======================

/** Tela de entrar: QR Code para o celular e o código para digitar no site. */
function abrirEntrar(aoFechar) {
  let parar = null, fechar = null;
  const cod = h("div"), codigo = h("b"), st = h("div.st");
  const novo = () => {
    if (parar) parar();
    const c = Conta.novoCodigo();
    cod.innerHTML = "";
    cod.appendChild(qrCode(Conta.urlPareamento(c)));
    codigo.textContent = Conta.mostrarCodigo(c);
    st.className = "st"; st.textContent = "Preparando…";
    parar = Conta.iniciarPareamento(c, (estado, msg) => {
      if (estado === "expirado") { novo(); return; }
      st.className = "st" + (estado === "erro" ? " err" : estado === "pronto" ? " ok" : "");
      if (estado === "pronto") { toast("Conta conectada: " + msg); Nuvem.sincronizar(true); fechar(); return; }
      st.textContent = estado === "aguardando" ? "Aguardando celular…" : msg || "";
    });
  };
  const passo = (n, t) => h("div.passo", null, [h("b", { text: n }), t]);
  novo();
  fechar = abrirCaixa(h("div.entrar", null, [
    h("div.esq", null, [cod, st]),
    h("div", { style: { flex: "1" } }, [
      h("div.topo", null, [h("img", { src: "logo.png" }), "BAD WOLF TV", h("span", { text: "CONTA OPCIONAL" })]),
      h("h2", { text: "Entre ou crie sua conta grátis" }),
      passo(1, "Aponte a câmera do celular para o QR Code"), passo(2, "Entre ou crie sua conta grátis na página"), passo(3, "A TV conecta automaticamente na hora"),
      h("div.cx", null, ["Ou acesse badwolf.pages.dev/entrar e digite o código:", codigo]),
      h("div.btns.linha", null, botao("Continuar sem conta", { pri: true, ok: () => fechar() })),
    ]),
  ]), () => { if (parar) parar(); if (aoFechar) aoFechar(); });
}

function TelaAjustes() {
  let esq, dir, certeza = null;
  const txt = (titulo, texto) => h("div.tx", null, [titulo, texto ? h("p", { text: texto }) : null]);
  const linhaAj = (titulo, texto, els) => h("div.lin.linha.lembra", null, [txt(titulo, texto)].concat(els));
  const secao = (t, linhas, pe) => h("div.secao", null, [h("div.rotulo", { text: t }), h("div.cartao", null, linhas), pe ? h("div.pe", { text: pe }) : null]);
  /** Liga e desliga: a linha inteira é o botão. */
  const interruptor = (k, padrao, titulo, texto) => {
    const ch = h("div.chave" + (Usuario.liga(k, padrao) ? ".on" : ""), null, h("i"));
    const el = h("div.lin.linha.foc", { role: "switch" }, [txt(titulo, texto), ch]);
    el._ok = () => { const v = !Usuario.liga(k, padrao); store(k, v ? 1 : 0); ch.classList.toggle("on", v); };
    return el;
  };
  /** Limpar em dois apertos: o primeiro pede "Confirmar", o segundo apaga. */
  const perigo = (k, f) => {
    const nome = (x) => { el.lastChild.textContent = x; };
    const el = botao("Limpar", { ico: "Delete", cls: "perigo", ok: () => {
      if (certeza !== k) { certeza = k; el.classList.add("certeza"); nome("Confirmar"); setTimeout(() => { if (certeza === k && el.parentNode) { certeza = null; el.classList.remove("certeza"); nome("Limpar"); } }, 5000); return; }
      certeza = null; f(); toast("Limpo"); desenhar(k);
    } });
    el.setAttribute("data-k", k);
    return el;
  };
  const estado = () => (!Conta.conectado() ? "Entre para levar sua lista e onde parou para o celular, o PC e o site."
    : Nuvem.sincronizando ? "Sincronizando agora…" : Nuvem.ultima() ? "Sincronizado às " + hora(Nuvem.ultima()) : "Ainda não sincronizou");
  const desenharConta = () => {
    const u = Conta.usuario(), vistos = Object.keys(Usuario.vistos()), series = {};
    vistos.forEach((k) => { if (k[0] !== "f") series[k.split(":")[1]] = 1; });
    const num = (n, t) => h("div", null, [h("b", { text: n.toLocaleString("pt-BR") }), t]);
    const bs = u ? [botao("Sincronizar", { ico: "RefreshCw", ok: () => { toast("Sincronizando…"); Nuvem.sincronizar(true).then((ok) => { if (!ok) toast("Não deu para sincronizar agora. Confira a internet da TV."); }); } }),
      botao("Sair", { ico: "LogOut", ok: () => dialogo("Sair da conta?", "O app continua funcionando nesta TV, só para de sincronizar.", [{ t: "Ficar", f: () => {} }, { t: "Sair", f: () => { Conta.sair(); toast("Você saiu da conta"); desenhar("conta"); } }]) })]
      : [botao("Entrar ou criar conta", { ico: "UserPlus", pri: true, ok: () => abrirEntrar(() => desenhar("conta")) })];
    bs[0].setAttribute("data-k", "conta");
    return h("div.cartao.perfil", null, [
      h("div.quem", null, [h("div.avatar" + (u ? ".on" : ""), null, u ? u.nome.trim().charAt(0).toUpperCase() : icone("User", 28)), h("div", null, [h("b", { text: u ? u.nome : "Visitante" }), h("p.estado", { text: estado() })])]),
      h("div.nums", null, [num(Usuario.favs().filter((k) => k[0] !== "c").length, "Na lista"), num(vistos.filter((k) => k[0] === "f").length, "Filmes vistos"), num(Object.keys(series).length, "Séries vistas")]),
      h("div.btns.linha", null, bs),
    ]);
  };
  const desenhar = (focar) => {
    esq.innerHTML = ""; dir._miolo.innerHTML = ""; esq._ultima = dir._ultima = null;
    esq.appendChild(h("div.h1", { text: "Ajustes" }));
    esq.appendChild(desenharConta());
    esq.appendChild(h("div.sobre", null, [h("img", { src: "logo.png" }), h("div", null, [h("b", { text: "Bad Wolf TV · versão " + VERSAO_APP }), "Dados de filmes e séries do TMDB, que não endossa nem certifica este app."])]));

    const v = Usuario.versao();
    const vs = (id) => { const el = pilula(nomeVersao(id), v === id, () => { store("versao", id); desenhar(id); }, v === id ? "Check" : null); el.setAttribute("data-k", id); return el; };
    const acao = (k, t, ico, f) => { const el = botao(t, { ico, ok: f }); el.setAttribute("data-k", k); return el; };
    dir._miolo.appendChild(secao("REPRODUÇÃO", [
      linhaAj("Versão preferida", "Filmes e séries abrem nesta versão. Em cada título dá para trocar durante o vídeo.", [vs("dub"), vs("leg")]),
      interruptor("abre_canal", false, "Abrir no último canal", "Ao abrir o app, já começa a tocar o último canal assistido."),
      interruptor("setas_canal", true, "Setas ▲▼ trocam de canal", "No canal ao vivo, ▲ volta um canal e ▼ passa para o próximo."),
    ]));
    dir._miolo.appendChild(secao("CATÁLOGO E VERSÃO", [
      linhaAj("Atualizar o catálogo", [plural(Cat.canais.length, "canal", "canais"), plural(Object.keys(Cat.filmePorId).length, "filme", "filmes"), plural(Object.keys(Cat.seriePorId).length, "série", "séries")].join("  ·  "),
        [acao("cat", "Atualizar", "RefreshCw", () => { toast("Atualizando…", 6000); recarregarCatalogo(true).then(() => { if (dir.parentNode) desenhar("cat"); }); })]),
      linhaAj("Procurar atualização", "Versão instalada: " + VERSAO_APP + ". O app também confere sozinho ao abrir.", [acao("ver", "Procurar", null, () => { toast("Procurando…"); Atualizador.verificar(true); })]),
    ], "Os canais, filmes e séries chegam prontos do servidor e se atualizam sozinhos."));
    const n = (store("buscas") || []).length;
    dir._miolo.appendChild(secao("MEUS DADOS", [
      linhaAj("Buscas recentes", n ? plural(n, "busca salva", "buscas salvas") : "Vazio", [perigo("buscas", () => { store("buscas", null); Nav.esquecer(); })]),
      linhaAj("Histórico", "Continuar assistindo, já assistidos e canais recentes" + (Conta.conectado() ? ", aqui e na sua conta." : "."), [perigo("hist", () => { ["progresso", "vistos", "canais_rec"].forEach((k) => store(k, null)); Nuvem.historicoLimpo(); Nav.esquecer(); })]),
    ], "Apaga o que está salvo nesta TV. Não dá para desfazer."));
    if (focar) Foco.definir($("[data-k='" + focar + "']", esq.parentNode) || focaveis(dir)[0]);
  };
  return {
    montar(ui) {
      esq = h("div.aj1.linhas"); dir = rola("y", "aj2.linhas", { folga: 50 });
      esq._sai = { right: () => Foco.naColuna(dir) };
      dir._sai = { left: () => focaveis(esq)[0] };
      ui.appendChild(esq); ui.appendChild(dir);
      desenhar();
      return null;
    },
    /** Só o cartão da conta muda (horário e números); o foco fica no mesmo botão. */
    sincronizou() {
      if (!esq.parentNode) return;
      const velho = $(".perfil", esq), i = focaveis(velho).indexOf(Foco.atual), novo = desenharConta();
      velho.parentNode.replaceChild(novo, velho);
      if (esq._ultima && !document.contains(esq._ultima)) esq._ultima = null;
      if (i >= 0) Foco.definir(focaveis(novo)[i] || focaveis(novo)[0]);
    },
    entrar() { return focaveis(esq)[0]; },
    voltar: voltarParaMenu,
  };
}

// ======================= Fenix (fonte extra) =======================

/**
 * Fontes extras de filmes e episódios: o addon "Fenix Plus" do Stremio (/stream/movie/tmdb:<id>.json e, em série,
 * /stream/series/<imdb>:<t>:<e>.json, com o IMDb tirado da ficha dele). Entram no fim, como reserva; se o addon
 * não responder em 4 s, o vídeo segue só com as fontes do catálogo. Mesmo addon dos apps Android/Windows (FenixAddon).
 */
const Fenix = {
  BASE: "https://fenixflix.fenixhub.online/qualities=4k,1080p,720p,sd,cam%7Caudio=dublado,legendado%7C" +
    "catalogs=populares_movie,populares_series,recentes_movie,recentes_series,episodios_novos%7Cfallback=1",
  cache: {},
  imdb: {},
  json(url) {
    return Promise.race([
      fetch(url).then((r) => { if (!r.ok) throw new Error(String(r.status)); return r.json(); }),
      new Promise((_, rej) => setTimeout(() => rej(new Error("demorou")), 4000)),
    ]);
  },
  qualidade(nome) {
    const n = (nome || "").toLowerCase();
    if (n.indexOf("4k") >= 0 || n.indexOf("2160") >= 0) return "4K";
    if (n.indexOf("1080") >= 0) return "FHD";
    if (n.indexOf("720") >= 0) return "HD";
    if (n.indexOf("480") >= 0 || /\bsd\b/.test(n)) return "SD";
    if (n.indexOf("cam") >= 0) return "CAM";
    return "";
  },
  ler(o) {
    const vistos = {};
    return ((o && o.streams) || []).filter((s) => s.url && /^https?:/.test(s.url) && !vistos[s.url] && (vistos[s.url] = 1)).map((s) => ({
      u: s.url,
      q: [this.qualidade(s.name), "Fenix"].filter(Boolean).join(" "),
      leg: /legendado/i.test(s.title || ""),
    }));
  },
  async buscar(caminho) {
    const c = this.cache[caminho];
    if (c && Date.now() - c.em < 20 * 60000) return c.fontes;
    const fontes = this.ler(await this.json(this.BASE + "/stream/" + caminho + ".json"));
    this.cache[caminho] = { em: Date.now(), fontes };
    return fontes;
  },
  /** ref: {tipo: "f"|"s", id, t, e}. Devolve fontes no formato do catálogo ({u, q}), a versão escolhida primeiro. */
  async fontes(ref, versao) {
    try {
      let lista = [];
      if (ref.tipo === "f") {
        const tmdb = ref.tmdb || Cat.filmeTmdb[ref.id];
        if (!tmdb) return [];
        lista = await this.buscar("movie/tmdb:" + tmdb);
      } else {
        const tmdb = ref.tmdb || Cat.serieTmdb[ref.id];
        if (!tmdb || !ref.t || !ref.e) return [];
        let imdb = this.imdb[tmdb];
        if (!imdb) {
          const m = await this.json(this.BASE + "/meta/series/tmdb:" + tmdb + ".json");
          imdb = m && m.meta && m.meta.imdb_id;
          if (!imdb || imdb.indexOf("tt") !== 0) return [];
          this.imdb[tmdb] = imdb;
        }
        lista = await this.buscar("series/" + imdb + ":" + ref.t + ":" + ref.e);
      }
      const querLeg = (versao || Usuario.versao()) === "leg";
      return lista.filter((f) => f.leg === querLeg).concat(lista.filter((f) => f.leg !== querLeg))
        .map((f) => ({ u: f.u, q: f.q + (f.leg ? " · Legendado" : " · Dublado"), v: f.leg ? "leg" : "dub", x: 1 }));
    } catch (e) {
      console.log("fenix: " + e.message);
      return [];
    }
  },
};

function xtreamHls(url) {
  const m = /^(https?:\/\/[^/]+)\/(.*?)(\?.*)?$/.exec(url);
  if (!m) return null;
  const segs = m[2].split("/"), q = m[3] || "";
  const last = segs[segs.length - 1];
  if (segs.length === 4 && segs[0] === "live" && /\.ts$/.test(last)) return m[1] + "/live/" + segs[1] + "/" + segs[2] + "/" + last.replace(/\.ts$/, "") + ".m3u8" + q;
  if (segs.length === 3 && /^\d+(\.ts)?$/.test(last)) return m[1] + "/live/" + segs[0] + "/" + segs[1] + "/" + last.replace(/\.ts$/, "") + ".m3u8" + q;
  return null;
}

// ======================= Player =======================

const Player = {
  video: null, hls: null,
  ativo: false, modo: null, // "previa" | "cheia"
  aoVivo: false,
  canalAtual: null, canais: [], idx: 0, catLive: null,
  item: null, fila: [], filaIdx: 0, ultimaChave: null,
  tentativas: [], tentIdx: 0, tocouUmaVez: false,
  vigia: null, ultimoTempo: -1, paradoDesde: 0, reconexoes: 0,
  ui: null, esconderT: null,
  seekAlvo: null, seekT: null, seekInicio: 0, seekUltimo: 0,
  zapIdx: -1, zapT: null, velocidade: 1, autoEps: 0,
  salvarT: 0,

  iniciar() {
    this.video = $("#video");
    const v = this.video;
    const marcou = () => {
      const t = this.tentativas && this.tentativas[this.tentIdx];
      if (t && t.orig) { Saude.marcarOk(t.orig); Ultimas.tocou(this.chaveFonte(), t.f); }
    };
    v.addEventListener("playing", () => { this.tocouUmaVez = true; this.jaTocou = true; this.reconexoes = 0; this.carregando(false); this.ultimoTempo = -1; marcou(); });
    // "esperando dados" vem a cada oscilação: só mostra o carregando se o vídeo ficar parado mais de 1,5 s
    v.addEventListener("waiting", () => {
      clearTimeout(this._esperaT);
      const t0 = v.currentTime;
      this._esperaT = setTimeout(() => { if (this.ativo && v.currentTime === t0 && !v.paused) this.carregando(true); }, 1500);
    });
    let ultimo = -1;
    v.addEventListener("timeupdate", () => {
      if (v.currentTime !== ultimo) { ultimo = v.currentTime; clearTimeout(this._esperaT); if (this.tocouUmaVez) this.carregando(false); }
    });
    v.addEventListener("error", () => this.falhou("erro do vídeo " + (v.error ? v.error.code : "")));
    v.addEventListener("ended", () => this.terminou());
    v.addEventListener("timeupdate", () => this.tempo());
    v.addEventListener("loadedmetadata", () => { this.aplicarVelocidade(); if (this.ui) { this.ui.atualizar(); this.ui.botoes(); } });
    ["play", "pause"].forEach((x) => v.addEventListener(x, () => { if (this.ui) this.ui.botoes(); }));
    // o player da própria TV nem sempre manda "playing" no .ts ao vivo: conta como aberto quando o vídeo anda
    const abriu = () => { if (this.ativo && !this.tocouUmaVez && (v.currentTime > 0 || this.quadros() > 0)) { this.tocouUmaVez = true; this.jaTocou = true; this.reconexoes = 0; this.carregando(false); marcou(); } };
    v.addEventListener("timeupdate", abriu);
    v.addEventListener("loadeddata", abriu);
    v.addEventListener("canplay", abriu);
  },

  // ---------- fontes ----------
  /** A chave com que a última fonte do que está tocando fica guardada. */
  chaveFonte() { return this.canalAtual ? "v2:c:" + this.canalAtual.id : Ultimas.chave(this.item && this.item.chave); },
  /** Tentativas de um canal/vídeo: ordenadas por saúde (localStorage) ANTES de cortar em 8; no ao vivo, também a versão .m3u8. */
  montarTentativas(fontes, aoVivo) {
    const base = fontes.filter((f) => !f.h).concat(fontes.filter((f) => f.h));
    let ordem = Saude.ordenar(base);
    if (!aoVivo && ordem.length) { const quer = Usuario.versao(this.chaveFonte()); ordem = ordem.filter((f) => f.v === quer).concat(ordem.filter((f) => f.v !== quer)); }
    ordem = Ultimas.ordenar(this.chaveFonte(), ordem).slice(0, 8);
    const temJs = !!(window.Hls && window.Hls.isSupported());
    const out = [];
    ordem.forEach((f) => {
      const ehM3u8 = /\.m3u8(\?|$)/i.test(f.u);
      const m3u8 = ehM3u8 ? f.u : (aoVivo ? xtreamHls(f.u) : null);
      // 1) HLS pelo hls.js, com a lista sempre pedida no link original (o endereço redirecionado vence em
      //    segundos). Lista que chega de outra máquina do servidor fora de sincronia recomeça do zero (ver
      //    carregarUrl). Na LG o .ts direto no player da TV piscava a cada 8-15 s; por isso o HLS vem antes.
      if (m3u8 && temJs) out.push({ url: m3u8, orig: f.u, q: f.q, f, js: true, tipo: "HLS" });
      // 2) reserva: o link do jeito que veio, no player da TV
      if (!ehM3u8 || !temJs) out.push({ url: f.u, orig: f.u, q: f.q, f, tipo: ehM3u8 ? "HLS (TV)" : aoVivo ? "TS" : "" });
    });
    return out;
  },

  /** Carregador de listas do hls.js que sempre volta no link original do canal e renova token expirado em sub-playlists. */
  carregadorEstavel(original) {
    const Base = window.Hls.DefaultConfig.loader;
    // todos os endereços para onde o link original já redirecionou (o hls.js continua pedindo o primeiro)
    const redirecionados = {};
    return class extends Base {
      load(context, config, callbacks) {
        if (redirecionados[context.url]) context.url = original;
        const ok = callbacks.onSuccess;
        const err = callbacks.onError;
        const ctx = context;
        const self = this;
        let renovou = false;
        callbacks = Object.assign({}, callbacks, {
          onSuccess(resp, stats, c, net) {
            if (resp && resp.url && resp.url !== ctx.url) redirecionados[resp.url] = 1;
            ok(resp, stats, c, net);
          },
          onError(resp, c, net, stats) {
            const code = resp && resp.code;
            if (!renovou && ctx.url !== original && (code === 401 || code === 403 || code === 404 || code === 410)) {
              renovou = true;
              ctx.url = original;
              self.load(ctx, config, callbacks);
              return;
            }
            if (err) err(resp, c, net, stats);
          },
        });
        super.load(context, config, callbacks);
      }
    };
  },

  carregarUrl(t) {
    const url = t.url;
    const v = this.video;
    if (this.hls) { try { this.hls.destroy(); } catch (e) { /* ignore */ } this.hls = null; }
    v.removeAttribute("src");
    try { v.load(); } catch (e) { /* ignore */ }
    if (t.js) {
      const hls = new window.Hls({
        enableWorker: true, lowLatencyMode: false, backBufferLength: 30, maxBufferLength: 30,
        liveSyncDurationCount: 3, liveMaxLatencyDurationCount: 10, manifestLoadingMaxRetry: 4, levelLoadingMaxRetry: 6, fragLoadingMaxRetry: 6,
        pLoader: this.carregadorEstavel(url),
      });
      hls.on(window.Hls.Events.ERROR, (_, d) => {
        if (!d) return;
        const code = d.response && d.response.code ? d.response.code : 0;
        // lista que veio de outra máquina do servidor, fora de sincronia: recomeça do zero (sem misturar os pedaços)
        if (d.details === window.Hls.ErrorDetails.LEVEL_PARSING_ERROR && this.hls === hls) {
          const agora = Date.now();
          this._trocasLista = (this._trocasLista || []).filter((x) => agora - x < 60000).concat(agora);
          if (this._trocasLista.length <= 5) { console.log("player: lista de outro servidor, recomeçando"); this.carregarUrl(t); return; }
          this.falhou("lista instável", code);
          return;
        }
        if (!d.fatal) return;
        // erro de rede/mídia no meio: o hls.js tenta se recuperar antes de trocar de fonte
        if (d.type === window.Hls.ErrorTypes.MEDIA_ERROR && !this._recuperouMidia) { this._recuperouMidia = true; hls.recoverMediaError(); return; }
        this.falhou("hls " + d.details, code);
      });
      this._recuperouMidia = false;
      hls.loadSource(url);
      hls.attachMedia(v);
      this.hls = hls;
    } else {
      v.src = url;
    }
    const p = v.play();
    if (p && p.catch) p.catch(() => {});
  },

  tentar() {
    clearTimeout(this._abrirT);
    clearTimeout(this._reconT);
    if (this.tentIdx >= this.tentativas.length) { this.semFonte(); return; }
    const t = this.tentativas[this.tentIdx];
    this.tocouUmaVez = false;
    this.jaTocou = false;
    this._limitRetried = false;
    this.carregando(true);
    this.carregarUrl(t);
    const minha = this.tentIdx;
    // não abriu a tempo: próxima fonte
    this._abrirT = setTimeout(() => { if (this.tentIdx === minha && !this.tocouUmaVez) this.falhou("demorou"); }, this.aoVivo ? 12000 : 25000);
  },

  falhou(motivo, httpCode) {
    if (!this.ativo) return;
    clearTimeout(this._abrirT);
    clearTimeout(this._reconT);
    const t = this.tentativas[this.tentIdx];
    const maxRec = this.aoVivo ? 6 : 2;
    // HTTP 401/403 logo ao abrir ou reconectar: aguarda 2,5s para o painel liberar a conexão anterior (1 tela)
    if (this.aoVivo && (httpCode === 401 || httpCode === 403) && !this._limitRetried) {
      this._limitRetried = true;
      const minha = this.tentIdx;
      this.carregando(true);
      this._reconT = setTimeout(() => { if (this.ativo && this.tentIdx === minha) this.carregarUrl(t); }, 2500);
      return;
    }
    if (this.jaTocou && this.reconexoes < maxRec) {
      // estava tocando e caiu: reabre a mesma fonte. As 3 primeiras na hora (servidor que corta o vídeo a cada
      // poucos segundos: esperar fazia o carregando piscar o tempo todo); depois 1 s, 2 s, 3 s
      this.reconexoes++;
      const espera = (httpCode === 401 || httpCode === 403) ? 2500 : (this.reconexoes <= 3 ? 0 : Math.min(5000, (this.reconexoes - 3) * 1000));
      const pos = this.aoVivo ? 0 : this.video.currentTime;
      const minha = this.tentIdx;
      this.tocouUmaVez = false;
      this.carregando(true);
      if (pos) this._retomar = pos;
      this._reconT = setTimeout(() => {
        if (!this.ativo || this.tentIdx !== minha) return;
        this.carregarUrl(t);
        this._abrirT = setTimeout(() => { if (this.tentIdx === minha && !this.tocouUmaVez) this.falhou("demorou"); }, this.aoVivo ? 12000 : 25000);
      }, espera);
      return;
    }
    console.log("player: fonte falhou (" + motivo + ")");
    if (t && t.orig) Saude.marcarFalha(t.orig);
    this.tentIdx++;
    this.reconexoes = 0;
    this.tentar();
  },

  // ---------- vigia: imagem parada ----------
  /** Quadros desenhados até agora (quando a TV informa): anda mesmo quando o relógio do vídeo não anda. */
  quadros() {
    const v = this.video;
    try {
      if (v.getVideoPlaybackQuality) return v.getVideoPlaybackQuality().totalVideoFrames;
      if (v.webkitDecodedFrameCount != null) return v.webkitDecodedFrameCount;
    } catch (e) { /* ignore */ }
    return -1;
  },
  ligarVigia() {
    clearInterval(this.vigia);
    this.ultimoTempo = -1; this.ultimosQuadros = -1; this.paradoDesde = Date.now(); this.estavelDesde = 0;
    this.vigia = setInterval(() => {
      const v = this.video;
      const t = v.currentTime, q = this.quadros();
      const andou = t !== this.ultimoTempo || (q >= 0 && q !== this.ultimosQuadros);
      this.ultimoTempo = t; this.ultimosQuadros = q;
      if (!this.ativo || v.paused || !this.tocouUmaVez || andou) {
        if (andou) {
          if (!this.estavelDesde) this.estavelDesde = Date.now();
          else if (this.reconexoes > 0 && Date.now() - this.estavelDesde >= 15000) this.reconexoes = 0;
        }
        this.paradoDesde = Date.now();
        return;
      }
      this.estavelDesde = 0;
      // relógio e quadros parados: só conta como travado se a TV também diz que está sem dados para tocar
      // (algumas TVs LG não atualizam o relógio no ao vivo e o vídeo segue normal)
      const semDados = v.readyState < 3;
      if (!semDados && q < 0) { this.paradoDesde = Date.now(); return; }
      if (Date.now() - this.paradoDesde > (this.aoVivo ? 12000 : 25000)) {
        this.paradoDesde = Date.now();
        console.log("player: imagem parada, reconectando");
        this.falhou("parado");
      }
    }, 2000);
  },

  // ---------- abrir ----------
  comecar(fontes, aoVivo) {
    this.parar(true);
    this.ativo = true;
    this.aoVivo = aoVivo;
    this.tentativas = this.montarTentativas(fontes, aoVivo);
    this.tentIdx = 0; this.reconexoes = 0;
    this.ligarVigia();
    this.tentar();
  },

  previa(canal, box, canais, idx) {
    this.canais = canais; this.idx = idx; this.canalAtual = canal; this.item = null;
    this.modo = "previa";
    Usuario.canalAberto(canal.id);
    this.comecar(canal.f || [], true);
    this.mostrarPrevia(box);
  },
  mostrarPrevia(box) {
    if (!box || !this.ativo) return;
    this.modo = "previa";
    const r = box.getBoundingClientRect();
    const v = this.video;
    v.classList.remove("full");
    v.style.left = r.left + "px"; v.style.top = r.top + "px"; v.style.width = r.width + "px"; v.style.height = r.height + "px";
    box.classList.add("video");
    v.muted = false;
  },
  esconderVideo() { const v = this.video; v.style.width = "0"; v.style.height = "0"; },

  abrirCanal(canais, idx, catLive) {
    const c = canais[idx];
    const mesmo = this.ativo && this.canalAtual && this.canalAtual.id === c.id;
    this.canais = canais; this.idx = idx; this.canalAtual = c; this.catLive = catLive; this.item = null; this.fila = [];
    if (!mesmo) { Usuario.canalAberto(c.id); this.comecar(c.f || [], true); }
    this.aoVivo = true;
    this.telaCheia();
  },
  /** Fila de itens {titulo, sub, v: {dub, leg} (fontes), chave, fenix}: um filme ou os episódios em ordem. */
  abrirFila(fila, idx, pos) {
    this.canalAtual = null; this.fila = fila; this.filaIdx = idx; this.velocidade = 1;
    this.carregarItem(fila[idx], pos);
    this.telaCheia();
  },
  carregarItem(item, pos) {
    this.item = item;
    this.ultimaChave = item.chave;
    const versao = this.versao(), ultima = Ultimas.de(this.chaveFonte());
    const fontes = item.fontes || fontesDe(item.v, versao);
    const extras = item.fenix ? Fenix.fontes(item.fenix, versao) : Promise.resolve([]);
    if (item.fenix && (!fontes.length || (ultima && ultima[2]))) {
      // sem nenhuma fonte do catálogo, ou parou numa do Fenix: espera ele (até 4 s) antes de começar
      this.parar(true);
      this.ativo = true; this.aoVivo = false; this.tentativas = []; this.tentIdx = 0; this.tocouUmaVez = this.jaTocou = false;
      extras.then((l) => { if (this.item === item && this.ativo) this.comecar(fontes.concat(l), false); });
    } else {
      this.comecar(fontes, false);
      // as do Fenix entram no fim da fila, como reserva (o vídeo já começou pelas do catálogo)
      extras.then((l) => { if (this.item === item && this.ativo && l.length) this.tentativas = this.tentativas.concat(this.montarTentativas(l, false)); });
    }
    this._retomar = pos || 0;
  },
  irPara(i) {
    if (!this.fila[i]) return;
    this.filaIdx = i;
    const it = this.fila[i], p = it.chave && !Usuario.vistos()[it.chave] && Usuario.progresso()[it.chave];
    this.salvar(true);
    this.carregarItem(it, p && p.pos > 30 ? p.pos : 0);
    if (this.ui) this.ui.trocou();
  },
  versao() { return Usuario.versao(this.chaveFonte()); },
  guardarVersao(v) { store("versao", v); Ultimas.lembrarVersao(this.chaveFonte(), v); },
  /** Dublado <-> Legendado no mesmo ponto do vídeo (e passa a ser a versão preferida). */
  trocarVersao() {
    this.guardarVersao(this.versao() === "dub" ? "leg" : "dub");
    this.carregarItem(this.item, this._retomar || this.video.currentTime);
  },

  telaCheia() {
    this.modo = "cheia";
    const v = this.video;
    v.style.left = "0"; v.style.top = "0"; v.style.width = ""; v.style.height = "";
    v.classList.add("full");
    $("#ui").classList.add("hidden");
    Telas.abrir(TelaPlayer());
  },

  parar(trocando) {
    clearTimeout(this._abrirT); clearTimeout(this._reconT); clearInterval(this.vigia); clearTimeout(this.zapT); clearTimeout(this.seekT);
    this.zapIdx = -1; this.seekAlvo = null;
    this.salvar(true);
    if (!trocando) Nuvem.agora();
    if (this.hls) { try { this.hls.destroy(); } catch (e) { /* ignore */ } this.hls = null; }
    const v = this.video;
    if (v) { try { v.pause(); } catch (e) { /* ignore */ } v.removeAttribute("src"); try { v.load(); } catch (e) { /* ignore */ } }
    if (!trocando) { this.ativo = false; this.canalAtual = null; this.esconderVideo(); v && v.classList.remove("full"); this.modo = null; }
  },

  // ---------- eventos ----------
  tempo() {
    const v = this.video;
    if (this._retomar && v.duration && isFinite(v.duration)) {
      const p = this._retomar; this._retomar = 0;
      if (p < v.duration - 5) { try { v.currentTime = p; } catch (e) { /* ignore */ } }
    }
    if (this.ui && this.ui.atualizar) this.ui.atualizar();
    if (Date.now() - this.salvarT > 10000) this.salvar(false);
  },
  salvar(forcar) {
    const v = this.video, it = this.item;
    if (!it || !it.chave || this.aoVivo || !v || !v.duration || !isFinite(v.duration)) return;
    this.salvarT = Date.now();
    const pos = v.currentTime, dur = v.duration;
    if (pos < 10 && !forcar) return;
    if (pos > dur * 0.92) { Usuario.terminou(it.chave, dur); return; }
    if (pos > 10) Usuario.salvarProgresso(it.chave, { pos, dur, em: Date.now() });
  },
  terminou() {
    if (this.aoVivo) { this.falhou("fim da transmissão"); return; }
    if (this.item && this.item.chave) Usuario.terminou(this.item.chave, this.video.duration || 0);
    if (this.fila && this.filaIdx + 1 < this.fila.length) { if (this.ui) this.ui.proximo(); else this.irPara(this.filaIdx + 1); return; }
    Telas.voltar();
  },
  semFonte() {
    clearTimeout(this._abrirT);
    this.carregando(false);
    if (this.modo === "previa") { const t = Telas.topo(); toast("Este canal não abriu agora"); this.parar(); if (t && t.atualizarPainel) t.atualizarPainel(); return; }
    if (this.ui) this.ui.erro();
  },
  carregando(on) { if (this.ui && this.ui.carregando) this.ui.carregando(on); },

  // ---------- pulo (filme/série) ----------
  passoSeek() {
    const seg = (Date.now() - this.seekInicio) / 1000;
    return seg < 1.5 ? 10 : seg < 3 ? 30 : seg < 5 ? 60 : 300;
  },
  aplicarVelocidade() { const v = this.video, x = this.aoVivo ? 1 : this.velocidade; try { v.defaultPlaybackRate = x; v.playbackRate = x; } catch (e) { /* esta TV não muda a velocidade */ } },
  /** Escolhe o ponto para onde ir; o vídeo só pula [espera] ms depois do último aperto. Sem [passo], segurar vai mais rápido. */
  pular(dir, passo, espera) {
    const v = this.video;
    if (!v.duration || !isFinite(v.duration)) return;
    const agora = Date.now();
    if (this.seekAlvo == null) this.seekAlvo = v.currentTime;
    if (agora - this.seekUltimo > 700) this.seekInicio = agora;
    this.seekUltimo = agora;
    this.seekAlvo = Math.max(0, Math.min(v.duration - 3, this.seekAlvo + dir * (passo || this.passoSeek())));
    clearTimeout(this.seekT);
    this.seekT = setTimeout(() => this.confirmarPulo(), espera || 600);
    if (this.ui) this.ui.atualizar();
  },
  confirmarPulo() {
    clearTimeout(this.seekT);
    if (this.seekAlvo == null) return;
    try { this.video.currentTime = this.seekAlvo; } catch (e) { /* ignore */ }
    this.seekAlvo = null;
    if (this.ui) this.ui.atualizar();
  },
  desistirPulo() { clearTimeout(this.seekT); this.seekAlvo = null; if (this.ui) this.ui.atualizar(); },

  // ---------- troca de canal na tela cheia ----------
  zap(delta) {
    if (this.canais.length < 2) return;
    const base = this.zapIdx >= 0 ? this.zapIdx : this.idx;
    this.zapIdx = (base + delta + this.canais.length) % this.canais.length;
    if (this.ui) this.ui.zap(this.canais[this.zapIdx], this.zapIdx);
    clearTimeout(this.zapT);
    this.zapT = setTimeout(() => this.sintonizar(this.zapIdx), 700);
  },
  /** Troca de verdade para o canal [i] da lista. */
  sintonizar(i) {
    clearTimeout(this.zapT);
    this.zapIdx = -1;
    const c = this.canais[i];
    if (!c) return;
    if (i === this.idx && this.tentIdx < this.tentativas.length) { if (this.ui) this.ui.trocou(); return; }
    this.idx = i; this.canalAtual = c;
    Usuario.canalAberto(c.id);
    this.comecar(c.f || [], true);
    if (this.ui) this.ui.trocou();
  },
  desistirZap() { clearTimeout(this.zapT); this.zapIdx = -1; if (this.ui) this.ui.desistiuZap(); },
};

/**
 * Controles do player, iguais aos do Android TV: em cima a logo do título (ou o nome); no meio, voltar 10 s / play /
 * avançar 10 s (no ao vivo, canal anterior / próximo); embaixo, a barra de tempo e as pílulas. O controle anda em três
 * andares: meio, barra de tempo e pílulas. Fica na camada de cima; a #ui some para o vídeo aparecer inteiro.
 */
const VELOCIDADES = [0.75, 1, 1.25, 1.5, 2];
const nomeVelocidade = (v) => (v === 1 ? "normal" : v + "x");
const TELAS = [["contain", "Original"], ["cover", "Preencher (corta as bordas)"], ["fill", "Esticar"]];
const nomeVersao = (v) => (v === "leg" ? "Legendado" : "Dublado");
/** Nome da lista do canal: a de onde foi aberto (ex.: "Principais") ou a categoria dele. */
function nomeListaCanal(c) {
  const id = Player.catLive;
  if (id === "rec") return "Recentes";
  if (id === "fav") return "Minha lista";
  const acha = (x) => (Cat.categorias.canais.filter((g) => g.id === x)[0] || {}).nome;
  return (id && acha(id)) || acha(c.c) || "Ao vivo";
}

function TelaPlayer() {
  const P = Player, anterior = Telas.topo();
  let raiz, ctl, logoBox, cima, titulo, agl, meio, tocar, tempo, ir, tAtual, tTotal, trilho, posB, bufB, bola, pils, dir, faixa, centro;
  let aberto = false, lado = null, cartao = null, faixaManual = false, escT = null, faixaT = null, cartaoT = null, assinatura = "", logoDe = null;
  const filme = () => !P.aoVivo && P.item;
  const chaveLista = () => (P.aoVivo ? P.canalAtual && "c:" + P.canalAtual.id : P.item && P.item.lista);

  // ---------- mostrar e esconder ----------
  const contar = (ms) => {
    clearTimeout(escT);
    // pausado, os controles ficam na tela
    escT = setTimeout(() => { if (P.video.paused && P.tocouUmaVez) contar(); else esconder(); }, ms || 5000);
  };
  const mostrar = (foco, ms) => {
    if (lado || cartao) return;
    esconderFaixa();
    const ja = aberto;
    aberto = true;
    ctl.classList.remove("hidden");
    textos(); botoes(); ui.atualizar();
    if (foco || !ja || !Foco.atual || !ctl.contains(Foco.atual)) Foco.definir(foco || (tocar && tocar.parentNode ? tocar : focaveis(ctl)[0]));
    contar(ms);
  };
  const esconder = () => {
    clearTimeout(escT);
    aberto = false;
    ctl.classList.add("hidden");
    if (Foco.atual && ctl.contains(Foco.atual)) Foco.soltar();
  };
  const esconderFaixa = () => { clearTimeout(faixaT); faixa.classList.add("hidden"); faixaManual = false; };
  /** Faixa do canal: logo, número, nome, "Agora" e "A seguir" (ao abrir o canal, com ◀▶ e ao trocar com ▲▼). */
  const mostrarFaixa = (ms, c, i, sozinha) => {
    c = c || P.canalAtual; if (i == null) i = P.idx;
    if (!c || cartao || lado) return;
    esconder();
    const ps = Cat.programas(c), t = Date.now(), cur = ps.filter((p) => p.ini <= t && t < p.fim)[0], prox = ps.filter((p) => p.ini > t)[0];
    faixa.innerHTML = "";
    if (c.l) faixa.appendChild(logoCanal(c));
    faixa.appendChild(h("div.tx", null, [
      h("div.cima", { text: (i + 1) + " · " + nomeListaCanal(c) }), h("h2.corta", { text: c.n }),
      cur ? h("div.ag.corta", { text: "Agora · " + cur.t + "  (" + hora(cur.ini) + " – " + hora(cur.fim) + ")" }) : null,
      prox ? h("div.dp.corta", { text: "A seguir · " + hora(prox.ini) + "  " + prox.t }) : null,
      Usuario.ehFav("c:" + c.id) ? h("div.dp", { text: "Na Minha lista" }) : null,
    ]));
    faixa.classList.remove("hidden");
    faixaManual = !sozinha;
    clearTimeout(faixaT);
    faixaT = setTimeout(esconderFaixa, ms);
  };

  // ---------- textos ----------
  const textos = () => {
    const c = P.canalAtual, it = P.item;
    if (P.aoVivo && c) {
      const t = Date.now(), cur = Cat.programas(c).filter((p) => p.ini <= t && t < p.fim)[0];
      logoBox.innerHTML = ""; logoDe = null;
      cima.textContent = (P.idx + 1) + "  ·  " + nomeListaCanal(c);
      titulo.textContent = c.n;
      agl.textContent = cur ? "Agora · " + cur.t + "  (" + hora(cur.ini) + " – " + hora(cur.fim) + ")" : "";
    } else if (it) {
      const temLogo = !!logoBox.firstChild, linha = [it.ep, it.nome].filter(Boolean).join("  ·  ");
      cima.textContent = temLogo ? "" : it.ep ? it.titulo + "  ·  " + it.ep : it.sub || "";
      titulo.textContent = temLogo ? "" : it.nome || it.titulo;
      agl.textContent = temLogo ? linha || it.sub || "" : "";
      buscarLogo(it);
    }
    [cima, titulo, agl].forEach((x) => { x.style.display = x.textContent ? "" : "none"; });
  };
  /** Logo oficial do título no lugar do nome escrito; sem logo, fica o nome. */
  const buscarLogo = (it) => {
    const id = it.tmdb && it.tmdb();
    if (!id || !Tmdb.temChave || logoDe === it.tipo + id) return;
    const meu = logoDe = it.tipo + id;
    logoBox.innerHTML = "";
    Tmdb.logo(it.tipo, id).then((l) => {
      if (!l || logoDe !== meu || !logoBox.parentNode) return;
      const im = h("img.logo-t", { alt: it.titulo, crossOrigin: "anonymous" });
      im.onload = () => { if (logoDe !== meu) return; if (logoEscura(im)) im.classList.add("clara"); logoBox.innerHTML = ""; logoBox.appendChild(im); textos(); };
      im.src = img(l, "w500");
    }).catch(() => { if (logoDe === meu) logoDe = null; });
  };

  // ---------- botões ----------
  const redondo = (ico, nome, cls, tam, ok) => { const el = h("div.rd.foc" + (cls ? "." + cls : ""), { "aria-label": nome }, icone(ico, tam)); el._ok = ok; return el; };
  const pausar = () => {
    const v = P.video;
    if (v.paused) { const p = v.play(); if (p && p.catch) p.catch(() => {}); } else v.pause();
    setTimeout(botoes, 0);
  };
  const faixasDe = (tipo) => { try { const l = P.video[tipo]; return l ? Array.prototype.slice.call(l) : []; } catch (e) { return []; } };
  const montarMeio = () => {
    meio.innerHTML = "";
    tocar = null;
    if (P.aoVivo) {
      if (P.canais.length > 1) [redondo("SkipBack", "Canal anterior", "", 22, () => P.zap(-1)), redondo("SkipForward", "Próximo canal", "", 22, () => P.zap(1))].forEach((x) => meio.appendChild(x));
      return;
    }
    const pulo = (ico, nome, d) => { const el = redondo(ico, nome, "pulo", 38, () => { P.pular(d, 10); contar(); }); el.appendChild(h("b", { text: "10" })); return el; };
    [pulo("RotateCcw", "Voltar 10 segundos", -1), tocar = redondo("Pause", "Pausar", "tocar", 28, pausar), pulo("RotateCw", "Avançar 10 segundos", 1)].forEach((x) => meio.appendChild(x));
    meio._ultimo = tocar;
  };
  const botoes = () => {
    if (!raiz) return;
    if (tocar) {
      const parado = P.video.paused;
      tocar.innerHTML = "";
      tocar.appendChild(icone(parado ? "Play" : "Pause", 28, { cheio: true }));
      tocar.setAttribute("aria-label", parado ? "Continuar" : "Pausar");
    }
    const it = P.item, v = it && it.v, k = chaveLista(), serie = filme() && P.fila.length > 1;
    const l = [];
    if (P.aoVivo && P.canais.length > 1) l.push(["Canais", "Tv", () => painelCanais()]);
    if (serie) l.push(["Episódios", "ListVideo", painelEpisodios]);
    if (faixasDe("textTracks").length) l.push(["Legendas", "Captions", painelLegendas]);
    if (faixasDe("audioTracks").length > 1) l.push(["Áudio", "Volume2", painelAudio]);
    if (filme() && temVersao(v, "dub") && temVersao(v, "leg")) l.push([nomeVersao(P.versao()), "Languages", painelVersao]);
    l.push(["Fonte", "MonitorPlay", painelFontes], ["Tela", "Maximize", painelTela]);
    if (filme()) l.push(["Velocidade", "Gauge", painelVelocidade]);
    if (k) l.push(["Minha lista", Usuario.ehFav(k) ? "Check" : "Plus", () => { toast(Usuario.trocarFav(k) ? "Adicionado à Minha lista" : "Tirado da Minha lista"); botoes(); }]);
    const ass = JSON.stringify([l.map((x) => [x[0], x[1]]), P.filaIdx, P.aoVivo]);
    if (ass === assinatura) return;
    assinatura = ass;
    const linha = pils.closest(".linha"), pos = Foco.atual && linha.contains(Foco.atual) ? focaveis(linha).indexOf(Foco.atual) : -1;
    pils._miolo.innerHTML = ""; dir.innerHTML = ""; linha._ultimo = null;
    l.forEach((x) => { const el = h("div.bp.foc", null, [icone(x[1], 17), x[0]]); el._ok = x[2]; pils._miolo.appendChild(el); });
    if (serie && P.filaIdx > 0) dir.appendChild(redondo("SkipBack", "Episódio anterior", "p", 18, () => P.irPara(P.filaIdx - 1)));
    if (serie && P.fila[P.filaIdx + 1]) { const el = h("div.bp.pri.foc", null, [icone("SkipForward", 17, { cheio: true }), "Próximo episódio"]); el._ok = () => P.irPara(P.filaIdx + 1); dir.appendChild(el); }
    if (pos >= 0) { const fs = focaveis(linha); Foco.definir(fs[Math.min(pos, fs.length - 1)]); }
  };

  // ---------- painel do lado direito ----------
  const fecharPainel = (voltou) => {
    if (!lado) return;
    const f = lado._fechou;
    lado.remove(); lado = null;
    Foco.soltar();
    if (voltou && f) f();
  };
  const painel = (nome, ops, aoFechar) => {
    fecharPainel(); esconder(); esconderFaixa();
    const col = rola("y", "linhas", { folga: 120 });
    let foco = null;
    ops.forEach((o) => {
      const el = h("div.op.foc.linha" + (o.sel ? ".sel" : ""), null, [h("div", null, [o.t, o.d ? h("span", { text: o.d }) : null]), o.sel ? icone("Check", 18) : null]);
      el._ok = () => { fecharPainel(); if (o.ok) o.ok(); };
      if (o.sel && !foco) foco = el;
      col._miolo.appendChild(el);
    });
    lado = h("div.lado", null, [h("h3", { text: nome.toUpperCase() }), col]);
    lado._fechou = aoFechar || null;
    raiz.appendChild(lado);
    Foco.definir(foco || focaveis(col)[0]);
  };
  const painelCanais = (aoFechar) => {
    // lista enorme ("Todos"): os 80 de cada lado do canal de agora
    const ini = Math.max(0, P.idx - 80), t = Date.now();
    painel(nomeListaCanal(P.canalAtual), P.canais.slice(ini, P.idx + 81).map((c, j) => {
      const i = ini + j, cur = Cat.programas(c).filter((p) => p.ini <= t && t < p.fim)[0];
      return { t: (i + 1) + "   " + c.n, d: cur && cur.t, sel: i === P.idx, ok: () => { if (i !== P.idx || cartaoErro) P.sintonizar(i); } };
    }), aoFechar);
  };
  const painelEpisodios = () => {
    const prog = Usuario.progresso(), vistos = Usuario.vistos();
    painel(P.item.titulo, P.fila.map((it, i) => {
      const p = prog[it.chave];
      return { t: [it.ep, it.nome].filter(Boolean).join("  "), d: vistos[it.chave] ? "Visto" : p && p.dur ? "Parou em " + Math.round(100 * p.pos / p.dur) + "%" : null, sel: i === P.filaIdx, ok: () => { if (i !== P.filaIdx) P.irPara(i); } };
    }));
  };
  const painelVersao = () => painel("Versão", ["dub", "leg"].map((v) => ({ t: nomeVersao(v), sel: P.versao() === v, ok: () => { if (P.versao() !== v) { P.trocarVersao(); botoes(); } } })));
  const painelFontes = () => {
    const l = P.tentativas;
    if (!l.length) { toast("Ainda procurando onde tocar este item."); return; }
    painel("Fonte", l.map((t, i) => ({
      t: "Fonte " + (i + 1) + " de " + l.length + (i === P.tentIdx ? "  (tocando)" : ""), d: [t.q, t.tipo, (Saude.host(t.orig || t.url) || "").replace(/^www\./, "")].filter(Boolean).join(" · "), sel: i === P.tentIdx,
      ok: () => { if (i === P.tentIdx) return; if (!P.aoVivo && t.f.v && t.f.v !== P.versao()) P.guardarVersao(t.f.v); const pos = P.aoVivo ? 0 : P._retomar || P.video.currentTime; P.tentIdx = i; P.reconexoes = 0; if (pos > 5) P._retomar = pos; P.tentar(); },
    })));
  };
  const painelTela = () => { const a = P.video.style.objectFit || "contain"; painel("Formato da tela", TELAS.map((x) => ({ t: x[1], sel: x[0] === a, ok: () => { P.video.style.objectFit = x[0]; } }))); };
  const painelVelocidade = () => painel("Velocidade", VELOCIDADES.map((x) => ({ t: nomeVelocidade(x), sel: x === P.velocidade, ok: () => { P.velocidade = x; P.aplicarVelocidade(); } })));
  const nomeFaixa = (f, i) => f.label || { por: "Português", pt: "Português", eng: "Inglês", en: "Inglês", spa: "Espanhol", es: "Espanhol" }[(f.language || "").slice(0, 3)] || f.language || "Faixa " + (i + 1);
  const painelLegendas = () => {
    const l = faixasDe("textTracks"), ligada = l.filter((f) => f.mode === "showing")[0];
    const por = (x) => l.forEach((f) => { f.mode = f === x ? "showing" : "disabled"; });
    painel("Legendas", [{ t: "Desligadas", sel: !ligada, ok: () => por(null) }].concat(l.map((f, i) => ({ t: nomeFaixa(f, i), sel: f === ligada, ok: () => por(f) }))));
  };
  const painelAudio = () => { const l = faixasDe("audioTracks"); painel("Áudio", l.map((f, i) => ({ t: nomeFaixa(f, i), sel: !!f.enabled, ok: () => l.forEach((x) => { x.enabled = x === f; }) }))); };

  // ---------- cartões ----------
  let cartaoErro = false;
  const tirarCartao = () => { clearInterval(cartaoT); if (cartao) { cartao.remove(); cartao = null; Foco.soltar(); } cartaoErro = false; };
  const btTexto = (t, ok) => { const el = h("div.bt.foc", { text: t }); el._ok = ok; return el; };

  const ui = {
    textos, botoes,
    atualizar() {
      if (P.aoVivo || !aberto) return;
      const v = P.video, d = v.duration, sabe = d && isFinite(d), cur = P.seekAlvo != null ? P.seekAlvo : P._retomar || v.currentTime || 0;
      const f = sabe ? Math.min(1, cur / d) : 0;
      posB.style.width = bola.style.left = (100 * f) + "%";
      try { if (sabe && v.buffered.length) bufB.style.width = (100 * v.buffered.end(v.buffered.length - 1) / d) + "%"; } catch (e) { /* ignore */ }
      tAtual.textContent = relogio(cur);
      tTotal.textContent = sabe ? relogio(d) : "--:--";
      const indo = P.seekAlvo != null;
      ir.style.visibility = indo ? "visible" : "hidden";
      if (indo) {
        ir.textContent = "Ir para " + relogio(cur);
        ir.style.marginLeft = Math.round(Math.max(0, Math.min(tempo.offsetWidth - ir.offsetWidth, trilho.offsetLeft + f * trilho.offsetWidth - ir.offsetWidth / 2))) + "px";
      }
    },
    /** Abrindo ou esperando dados: o círculo fica no meio, no lugar dos botões. */
    carregando(on) {
      centro.classList.toggle("hidden", !on);
      meio.style.visibility = on ? "hidden" : "";
      if (!on) return;
      const nome = P.aoVivo && P.canalAtual ? P.canalAtual.n : P.item ? P.item.titulo : "";
      centro.classList.toggle("mini", P.jaTocou && !P.reconexoes);
      $("p", centro).textContent = P.reconexoes ? "Reconectando…" : "Abrindo " + nome + "…";
    },
    zap(c, i) { mostrarFaixa(8000, c, i); },
    trocou() {
      tirarCartao(); fecharPainel();
      assinatura = "";
      if (P.aoVivo) mostrarFaixa(5000, null, null, true); else { if (aberto) { textos(); botoes(); contar(); } else mostrar(); }
    },
    desistiuZap() { esconderFaixa(); },
    /** Acabou o episódio: cartão do próximo, que começa sozinho em 10 s. */
    proximo() {
      esconder(); fecharPainel();
      const i = P.filaIdx + 1, n = P.fila[i];
      if (P.autoEps >= 7) { // 7 seguidos sem tocar no controle: pergunta antes de continuar
        painel("Ainda está assistindo?", [{ t: "Continuar assistindo", d: [n.ep, n.nome].filter(Boolean).join(" · "), sel: true, ok: () => { P.autoEps = 0; P.irPara(i); } }, { t: "Sair", ok: () => Telas.voltar() }], () => Telas.voltar());
        return;
      }
      let falta = 10;
      const relog = h("div", { text: "Começa em 10 s" }), auto = P.autoEps;
      const agora = btTexto("Assistir agora", () => { P.autoEps = 0; P.irPara(i); });
      cartao = h("div.cartao-prox", null, [h("small", { text: "PRÓXIMO EPISÓDIO" }), h("b", { text: [n.ep, n.nome].filter(Boolean).join(" · ") }), relog,
        h("div.btns.linha", null, [agora, btTexto("Cancelar", () => { tirarCartao(); mostrar(); })])]);
      raiz.appendChild(cartao);
      Foco.definir(agora);
      cartaoT = setInterval(() => { if (--falta > 0) { relog.textContent = "Começa em " + falta + " s"; return; } P.autoEps = auto + 1; P.irPara(i); }, 1000);
    },
    erro() {
      ui.carregando(false);
      esconder(); esconderFaixa(); fecharPainel(); tirarCartao();
      cartaoErro = true;
      const de = btTexto("Tentar de novo", () => { tirarCartao(); if (P.aoVivo) P.comecar(P.canalAtual.f || [], true); else P.carregarItem(P.item, P._retomar || 0); });
      const bs = [de];
      if (P.aoVivo && P.canais.length > 1) bs.push(btTexto("Outro canal", () => { cartao.remove(); cartao = null; painelCanais(() => ui.erro()); }));
      if (filme() && P.fila[P.filaIdx + 1]) bs.push(btTexto("Próximo episódio", () => P.irPara(P.filaIdx + 1)));
      bs.push(btTexto("Voltar", () => Telas.voltar()));
      cartao = h("div.erro", null, [h("h4", { text: "Este conteúdo não está abrindo agora" }), h("p", { text: "Tente de novo ou escolha outro." }), h("div.btns.linha", null, bs)]);
      raiz.appendChild(cartao);
      Foco.definir(de);
    },
  };
  return {
    player: true,
    montar() {
      $("#ui").classList.add("hidden");
      logoBox = h("div"); cima = h("div.cima"); titulo = h("h2.corta"); agl = h("div.agl.corta");
      meio = h("div.meio.linha.lembra");
      ir = h("div.ir");
      trilho = h("div.trilho", null, [h("i.todo"), bufB = h("i.pronto"), posB = h("i"), bola = h("b", { style: { left: "0" } })]);
      tempo = h("div.tempo.foc.linha", { "aria-label": "Barra de tempo" }, [tAtual = h("span", { text: "00:00" }), trilho, tTotal = h("span", { text: "--:--" })]);
      tempo._ok = () => { if (P.seekAlvo != null) P.confirmarPulo(); else pausar(); };
      pils = rola("x", "", { folga: 24 }); dir = h("div.dir");
      const pe = h("div.pe", null, [P.aoVivo ? null : ir, P.aoVivo ? null : tempo, h("div.botoes.linha.lembra", null, [pils, dir])]);
      ctl = h("div.linhas.hidden", null, [h("div.sup", null, [logoBox, cima, titulo, agl]), meio, pe]);
      ctl._sai = { up: () => null, down: () => null };
      faixa = h("div.faixa.hidden");
      centro = h("div.centro.hidden", null, [h("div.spinner"), h("p")]);
      raiz = h("div.pl", null, [centro, faixa, ctl]);
      const ov = $("#overlay");
      ov.insertBefore(raiz, ov.firstChild);
      P.ui = ui;
      P.autoEps = 0;
      montarMeio();
      ui.carregando(!(P.ativo && P.tocouUmaVez));
      if (P.aoVivo) mostrarFaixa(5000, null, null, true); else mostrar();
      return null;
    },
    /** Controle com ponteiro (LG): mexer mostra os botões; clicar fora deles também. */
    ponteiro() { if (!aberto) mostrar(); else contar(); },
    tecla(e) {
      const k = e.keyCode, esq = k === KEY.LEFT, di = k === KEY.RIGHT, cimaT = k === KEY.UP, baixo = k === KEY.DOWN;
      P.autoEps = 0;
      if (k === KEY.STOP) { Telas.voltar(); return true; }
      // o painel e os cartões ficam com o foco: as setas que sairiam deles não fazem nada
      if (lado) return esq || di;
      if (cartao) return cimaT || baixo;
      if (k === KEY.PLAY || k === KEY.PAUSE || k === KEY.PLAYPAUSE) { if (k === KEY.PLAYPAUSE || (k === KEY.PLAY) === P.video.paused) pausar(); mostrar(); return true; }
      if ((k === KEY.RW || k === KEY.FF) && !P.aoVivo) { P.pular(k === KEY.FF ? 1 : -1, 30); mostrar(tempo); return true; }
      const mais = KEY.CH_UP.indexOf(k) >= 0, menos = KEY.CH_DOWN.indexOf(k) >= 0;
      if (mais || menos) { if (P.aoVivo) P.zap(mais ? 1 : -1); else P.irPara(P.filaIdx + (mais ? 1 : -1)); return true; }
      // escolhendo o canal com ▲▼: OK sintoniza já
      if (P.zapIdx >= 0 && !aberto) {
        if (k === KEY.OK) { if (!e.repeat) P.sintonizar(P.zapIdx); return true; }
        if (esq || di) return true;
      }
      if (aberto) {
        contar();
        if (Foco.atual === tempo) {
          if (esq || di) { P.pular(di ? 1 : -1, 0, 1200); return true; }
          if ((cimaT || baixo) && P.seekAlvo != null) P.confirmarPulo();
        }
        if (cimaT && Foco.atual && Foco.atual.closest(".botoes") && P.aoVivo && !focaveis(meio).length) return true;
        return false;
      }
      if (k === KEY.OK) { if (!e.repeat) mostrar(); return true; }
      if (cimaT || baixo) {
        if (P.aoVivo) { if (Usuario.liga("setas_canal", true) && P.canais.length > 1) P.zap(baixo ? 1 : -1); else mostrar(); }
        else if (baixo && P.fila.length > 1) painelEpisodios(); else mostrar();
        return true;
      }
      if (esq || di) { if (P.aoVivo) mostrarFaixa(8000); else { P.pular(di ? 1 : -1); mostrar(tempo); } return true; }
      return false;
    },
    voltar() {
      if (lado) { fecharPainel(true); return true; }
      if (cartao) return false;
      if (P.zapIdx >= 0) { P.desistirZap(); return true; }
      if (aberto) { if (P.seekAlvo != null) { P.desistirPulo(); return true; } esconder(); return true; }
      if (faixaManual) { esconderFaixa(); return true; }
      return false;
    },
    sair() {
      P.ui = null;
      clearTimeout(escT); clearTimeout(faixaT); clearInterval(cartaoT);
      P.desistirZap();
      if (raiz && raiz.parentNode) raiz.parentNode.removeChild(raiz);
      raiz = null;
      P.video.style.objectFit = "";
      $("#ui").classList.remove("hidden");
      // ao vivo aberto pela lista de canais: o vídeo volta para a prévia, sem recarregar
      if (P.aoVivo && P.ativo && P.tentIdx < P.tentativas.length && anterior && anterior.atualizarPainel && Telas.pilha.indexOf(anterior) >= 0) { P.modo = "previa"; P.video.classList.remove("full"); P.esconderVideo(); }
      else P.parar();
    },
  };
}

// ======================= teclado / controle =======================

let okDesde = 0, okLongoFeito = false;

function aoTeclar(e) {
  const k = e.keyCode;
  const input = document.activeElement && document.activeElement.tagName === "INPUT";
  if (input && (k === KEY.LEFT || k === KEY.RIGHT || (k === KEY.BACKSPACE))) return; // editando o texto
  if (KEY.BACK.indexOf(k) >= 0 || (k === KEY.BACKSPACE && !input)) {
    e.preventDefault();
    if (input && Foco.atual !== document.activeElement) { document.activeElement.blur(); return; } // fecha o teclado da TV
    if (Dialogo.aberto) { Dialogo.aberto(); return; }
    Telas.voltar();
    return;
  }
  if (Dialogo.aberto) {
    if (k === KEY.OK) { e.preventDefault(); if (Foco.atual && Foco.atual._ok) Foco.atual._ok(); return; }
    const dir = { 37: "left", 38: "up", 39: "right", 40: "down" }[k];
    if (dir) { e.preventDefault(); Foco.mover(dir); }
    return;
  }
  const tela = Telas.topo();
  if (tela && tela.tecla && tela.tecla(e)) { e.preventDefault(); return; }
  if (k === KEY.OK) {
    e.preventDefault();
    if (input) { const era = Foco.atual === document.activeElement; document.activeElement.blur(); if (era) Foco.mover("down"); return; }
    // segurar OK (canal): Minha lista
    if (!e.repeat) { okDesde = Date.now(); okLongoFeito = false; return; }
    if (!okLongoFeito && Date.now() - okDesde > 800 && Foco.atual && Foco.atual._longo) { okLongoFeito = true; Foco.atual._longo(); }
    return;
  }
  const dir = { 37: "left", 38: "up", 39: "right", 40: "down" }[k];
  if (dir) {
    e.preventDefault();
    if (input && (dir === "up" || dir === "down")) document.activeElement.blur();
    Foco.mover(dir);
  }
}

function aoSoltar(e) {
  if (e.keyCode !== KEY.OK) return;
  if (okLongoFeito) { okLongoFeito = false; okDesde = 0; return; }
  if (okDesde && Foco.atual && Foco.atual._ok) { okDesde = 0; Foco.atual._ok(); }
}

/** Controle com ponteiro (Magic Remote da LG, mouse): passar por cima põe o foco, clicar é o OK, a rodinha rola. */
function ligarPonteiro() {
  let x = null, y = null;
  const alvo = (e) => { const el = e.target && e.target.closest && e.target.closest(".foc"); return el && Foco.raiz().contains(el) ? el : null; };
  document.addEventListener("mousemove", (e) => {
    const mexeu = x !== null && (e.clientX !== x || e.clientY !== y); // a lista rolou embaixo do ponteiro parado: não conta
    x = e.clientX; y = e.clientY;
    if (!mexeu) return;
    const t = Telas.topo();
    if (t && t.ponteiro && !Dialogo.aberto) t.ponteiro();
    const el = alvo(e);
    if (el && el !== Foco.atual) Foco.definir(el);
  });
  document.addEventListener("click", (e) => {
    const el = alvo(e), t = Telas.topo();
    if (!el) { if (t && t.ponteiro && !Dialogo.aberto) t.ponteiro(); return; }
    if (el !== Foco.atual) Foco.definir(el);
    if (el._ok) el._ok();
  });
  let roda = 0;
  document.addEventListener("wheel", (e) => { if (Date.now() - roda < 120) return; roda = Date.now(); const t = Telas.topo(); if (!(t && t.player && !focaveis($("#overlay")).length)) Foco.mover(e.deltaY > 0 ? "down" : "up"); });
}

// ======================= início do app =======================

async function iniciar() {
  Plataforma.iniciar();
  Player.iniciar();
  document.addEventListener("keydown", aoTeclar, true);
  document.addEventListener("keyup", aoSoltar, true);
  ligarPonteiro();
  // foi para o segundo plano: pausa o vídeo; voltou: segue de onde estava (se não estava pausado antes)
  let tocava = false;
  document.addEventListener("visibilitychange", () => {
    if (document.hidden) setTimeout(() => Nuvem.agora(), 0); else if (Nav.el) Nuvem.sincronizar();
    if (!Player.ativo) return;
    if (document.hidden) { tocava = !Player.video.paused; Player.salvar(true); try { Player.video.pause(); } catch (e) { /* ignore */ } }
    else if (tocava) { const p = Player.video.play(); if (p && p.catch) p.catch(() => {}); }
  });
  await Cache.abrir();
  if (!Cat.token()) { pedirChave(); return; }
  abrirApp();
}

/** Tela de abertura (logo, texto e, se for o caso, campo e botões). */
function splash(texto, botoes, comInput) {
  const ui = $("#ui");
  $$(".splash", ui).forEach((s) => s.remove());
  const p = h("p", { text: texto || "" });
  const input = comInput ? h("input.foc", { type: "text", placeholder: "Chave de acesso" }) : null;
  const s = h("div.splash", null, [h("img", { src: "logo.png" }), h("h1", { text: "BAD WOLF" }), p, input,
    botoes ? h("div.btns", null, botoes.map((b, i) => botao(b.t, { pri: !i, ok: b.f }))) : h("div.spinner")]);
  ui.appendChild(s);
  Telas.pilha = [{ montar: () => null, voltar: () => { perguntarSair(); return true; }, _caixa: s }];
  Foco.atual = null;
  const f = $(".foc", s);
  if (f) Foco.definir(f);
  return { p, input };
}

function pedirChave(erro) {
  const s = splash(erro || "Digite a chave de acesso do Bad Wolf TV (a mesma usada como senha no modo Xtream).", [
    { t: "Entrar", f: () => { const v = s.input.value.trim(); if (!v) return; store("token", v); abrirApp(); } },
  ], true);
  s.input._ok = () => s.input.focus();
}

async function abrirApp() {
  const s = splash("Abrindo…");
  try {
    await Cat.carregar((feitas, total) => { s.p.textContent = "Carregando o catálogo… " + Math.round(100 * feitas / total) + "%"; });
  } catch (e) {
    if (e.message === "chave") { store("token", null); pedirChave("Chave de acesso não aceita pelo servidor. Confira e digite de novo."); return; }
    splash("Não consegui carregar o catálogo (" + e.message + "). Confira a internet da TV.", [
      { t: "Tentar de novo", f: abrirApp }, { t: "Trocar a chave", f: () => { store("token", null); pedirChave(); } },
    ]);
    return;
  }
  try {
    Nav.montar();
    Nav.abrir("inicio");
    Foco.definir(Nav.item("inicio"));
  } catch (e) { // sem isto, a abertura ficaria girando em 100% para sempre, sem dizer o motivo
    splash("O app não conseguiu abrir nesta TV (" + e.message + ").", [{ t: "Tentar de novo", f: () => location.reload() }]);
    return;
  }
  if (!Conta.conectado() && !store("viu_conta")) {
    store("viu_conta", 1);
    abrirEntrar(() => setTimeout(() => { if (Nav.noMenu()) Nav.entrar(); }, 0));
  }
  Nuvem.sincronizar(true);
  setInterval(() => { if (!Player.ativo && !document.hidden) Nuvem.sincronizar(); }, 5 * 60 * 1000);
  // Ajustes: "Abrir no último canal"
  const ult = Usuario.liga("abre_canal", false) && !Dialogo.aberto && Usuario.canaisRecentes()[0];
  if (ult) { const l = Cat.canaisDe(ult.c); Player.abrirCanal(l, Math.max(0, l.indexOf(ult)), ult.c); }
  setTimeout(() => Atualizador.verificar(), 3000);
  // confere o catálogo de novo a cada 3 h, só se não tiver vídeo tocando
  setInterval(() => { if (!Player.ativo) recarregarCatalogo(false); }, 3 * 3600 * 1000);
}

/** Baixa o que mudou no catálogo; as telas guardadas são refeitas na próxima visita. */
async function recarregarCatalogo(avisar) {
  const antes = Cat.manifesto && Cat.manifesto.versao;
  try {
    const m = JSON.parse(await Cat.baixar("manifesto.json", 15000));
    if (m.versao === antes) { if (avisar) toast("O catálogo já está atualizado"); return; }
    await Cat.carregar(() => {});
    Nav.esquecer();
    toast("Catálogo atualizado");
  } catch (e) { if (avisar) toast("Não consegui atualizar agora. Confira a internet da TV."); }
}

/**
 * Avisa quando sai versão nova no GitHub (mesmo contrato do :core UpdaterCore). A LG com Homebrew Channel instala
 * sozinha; nas outras (e na Samsung) é instalar de novo pelo computador.
 */
const Atualizador = {
  LATEST: "https://api.github.com/repos/guisousaoliveira/minha-tv/releases/latest",
  comparar(a, b) {
    const n = (v) => String(v || "").replace(/^v/, "").split("-")[0].split(".").map((x) => parseInt(x, 10) || 0);
    const pa = n(a), pb = n(b);
    for (let i = 0; i < Math.max(pa.length, pb.length); i++) { const d = (pa[i] || 0) - (pb[i] || 0); if (d) return d; }
    return 0;
  },
  // versão deste app dentro da publicação (as notas trazem a de cada arquivo; ver scripts/publicar.py)
  versaoDe(o, arquivo) {
    try { const v = JSON.parse(/<!-- versoes (\{.*?\}) -->/.exec(o.body)[1])[arquivo]; if (v) return v; } catch (e) { /* publicação antiga */ }
    return String(o.tag_name || "").replace(/^v/, "");
  },
  async verificar(avisar) {
    if (VERSAO_APP === "dev") { if (avisar) toast("Esta é uma versão de teste"); return; }
    try {
      const r = await comTempo(fetch(this.LATEST, { headers: { Accept: "application/vnd.github+json" } }), 12000);
      if (!r.ok) throw new Error(String(r.status));
      const o = await r.json();
      const versao = this.versaoDe(o, Plataforma.pacote);
      const asset = (o.assets || []).filter((x) => x.name === Plataforma.pacote)[0];
      if (!versao || !asset || this.comparar(versao, VERSAO_APP) <= 0) { if (avisar) toast("Você já está na versão mais nova"); return; }
      this.oferecer(versao, asset.browser_download_url);
    } catch (e) { if (avisar) toast("Não consegui procurar agora. Tente mais tarde."); }
  },
  oferecer(versao, url) {
    if (Player.ativo) { toast("Nova versão " + versao + " disponível"); return; }
    if (!Plataforma.samsung && (window.WebOSServiceBridge || window.PalmServiceBridge)) {
      const manual = () => toast("Nova versão " + versao + " disponível (a sua é a " + VERSAO_APP + "). Instale pelo computador.", 6000);
      Plataforma.luna("luna://org.webosbrew.hbchannel.service/install", { ipkUrl: url }, () => toast("Atualizado! Abra o aplicativo de novo."), manual);
      return;
    }
    toast("Nova versão " + versao + " disponível (a sua é a " + VERSAO_APP + "). Instale pelo computador.", 6000);
  },
};

window.BadWolf = { abrirItem, itemDoCard, Cat, Player, Telas, Foco, Nav, Usuario, Conta, Nuvem, Ultimas, Plataforma, Eventos, Atualizador, versao: VERSAO_APP };
if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", iniciar); else iniciar();
