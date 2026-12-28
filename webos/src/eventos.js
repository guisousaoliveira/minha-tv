/*
 * Aba Eventos: jogos de futebol (placar público da ESPN) e onde assistir (guia + transmissões do catálogo).
 * Mesmas regras do :core (EventosCore.kt), para TV, celular e Windows mostrarem a mesma coisa.
 */
const API = "https://site.api.espn.com/apis/site/v2/sports/soccer/";
const MIN = 60000, HORA = 60 * MIN, DIA = 24 * HORA;
const LIGAS = [
  ["bra.1", "Brasileirão"], ["conmebol.libertadores", "Libertadores"], ["conmebol.sudamericana", "Sul-Americana"],
  ["bra.copa_do_brazil", "Copa do Brasil"], ["uefa.champions", "Champions League"], ["eng.1", "Premier League"],
  ["esp.1", "La Liga"], ["ita.1", "Serie A (Itália)"], ["ger.1", "Bundesliga"], ["fra.1", "Ligue 1"],
  ["uefa.europa", "Europa League"], ["bra.2", "Brasileirão Série B"],
];
const p2 = (n) => (n < 10 ? "0" : "") + n;
const horaDe = (ms) => { const d = new Date(ms); return p2(d.getHours()) + ":" + p2(d.getMinutes()); };

/** Data da ESPN: o dia vira à meia-noite de Nova York (UTC-5, ou -4 no verão; a diferença não muda o dia dos jogos). */
function dataEspn(ms, soMes) {
  const d = new Date(ms - 5 * HORA);
  return d.getUTCFullYear() + p2(d.getUTCMonth() + 1) + (soMes ? "" : p2(d.getUTCDate()));
}

/** Escudo de fundo escuro e já reduzido pela própria ESPN (~6 KB). */
function logoLeve(u) {
  return u ? u.replace(/^https?:\/\/[^/]*espncdn\.com(\/i\/(?:team|league)logos\/soccer\/)500(\/\d+\.png)$/,
    (_, a, b) => "https://a.espncdn.com/combiner/i?img=" + a + "500-dark" + b + "&w=160&h=160") : null;
}

function situacao(estado, nome, completo, relogio) {
  if (estado === "pre") return "";
  if (estado === "in") {
    if (nome.indexOf("HALFTIME") >= 0) return "Intervalo";
    if (/SHOOTOUT|PENALT/.test(nome)) return "Pênaltis";
    return relogio && relogio !== "0'" ? relogio : "Ao vivo";
  }
  return nome.indexOf("POSTPONED") >= 0 ? "Adiado" : nome.indexOf("CANCEL") >= 0 ? "Cancelado" : !completo ? "Suspenso" : "Fim";
}

function lerPlacar(o, liga) {
  const lg = o.leagues && o.leagues[0] && o.leagues[0].logos && o.leagues[0].logos[0];
  const out = [];
  (o.events || []).forEach((e) => {
    const c = e.competitions && e.competitions[0];
    const lado = (q) => ((c && c.competitors) || []).filter((x) => x.homeAway === q)[0];
    const a = lado("home"), b = lado("away"), ini = Date.parse(e.date);
    if (!a || !b || !ini) return;
    const st = e.status || c.status || {}, tp = st.type || {};
    const estado = tp.state === "in" ? "in" : tp.state === "post" ? "post" : "pre";
    const tem = estado === "in" || (estado === "post" && tp.completed);
    const time = (l) => {
      const t = l.team || {};
      return { nome: t.shortDisplayName || t.displayName || "?", completo: (t.displayName || "") + " " + (t.location || ""), logo: logoLeve(t.logo) };
    };
    out.push({
      id: e.id, liga: LIGAS[liga][1], ligaLogo: logoLeve(lg && lg.href), ordem: liga, ini, estado,
      situacao: situacao(estado, tp.name || "", !!tp.completed, st.displayClock),
      casa: time(a), fora: time(b), placar: tem ? a.score + " - " + b.score : "x",
    });
  });
  return out;
}

// ---- casar o jogo com o guia ----
const palavras = (s) => (s || "").normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase().split(/[^a-z0-9]+/).filter(Boolean);
const FRACAS = {};
("fc sc ec cf ac cr afc rb sv vfb vfl tsg fsv club clube de da do del la le los las real sport sporting futebol city united utd red " +
  "bull sao santa saint new west and the town").split(" ").forEach((w) => { FRACAS[w] = 1; });
const EM_PORTUGUES = {
  sevilla: "sevilha", marseille: "marselha", cologne: "colonia", koln: "colonia", bologna: "bolonha", copenhagen: "copenhague",
  mallorca: "maiorca", strasbourg: "estrasburgo", genoa: "genova", wolves: "wolverhampton",
};
/** Palavras que identificam cada lado, sem as que os dois têm ("Manchester" num City x United). */
function chaves(j) {
  const todas = (t) => {
    const m = {};
    palavras(t.nome + " " + t.completo).forEach((w) => { if (w.length >= 2) { m[w] = 1; if (EM_PORTUGUES[w]) m[EM_PORTUGUES[w]] = 1; } });
    return Object.keys(m);
  };
  const c = todas(j.casa), f = todas(j.fora);
  const fortes = (meu, outro) => {
    const so = meu.filter((w) => outro.indexOf(w) < 0);
    const x = so.filter((w) => w.length >= 3 && !FRACAS[w]);
    return x.length ? x : so;
  };
  return [fortes(c, f), fortes(f, c)];
}
const tem = (texto, ks) => texto.some((p) => ks.some((k) => p === k || (Math.min(p.length, k.length) >= 5 && (p.indexOf(k) === 0 || k.indexOf(p) === 0))));
function ehOJogo(a, b, k) {
  const x = palavras(a), y = palavras(b);
  return (tem(x, k[0]) && tem(y, k[1])) || (tem(x, k[1]) && tem(y, k[0]));
}
function tituloDoJogo(t, k) {
  if (/^\s*(vt|reprise)\b/i.test(t)) return false;
  const m = /^(.*?)\s(?:x|vs\.?|v)\s(.*)$/i.exec(t);
  if (m) return ehOJogo(m[1], m[2], k);
  const w = palavras(t);
  return tem(w, k[0]) && tem(w, k[1]);
}

const RX_CAT = /sportv|premiere|espn|combate|ufc|esporte|campeonato|ppv|nba|nfl|liga/i;
const RX_ABERTO = /^(globo sp|globo rj|band sp|record sp|sbt sp|redetv!?|tv cultura)$/i;
const ORDEM_Q = { FHD: 0, HD: 1, SD: 2, "4K": 3 };
export const qualidade = (c) => { const m = / (4K|FHD|HD|SD)$/.exec(c.n); return m ? m[1] : ""; };

function agrupar(canais) {
  const m = {}, ordem = [], vistos = {};
  canais.forEach((c) => {
    if (vistos[c.id]) return;
    vistos[c.id] = 1;
    const b = c.b || c.n;
    if (!m[b]) { m[b] = []; ordem.push(b); }
    m[b].push(c);
  });
  return ordem.map((b) => ({
    nome: b, logo: (m[b].filter((c) => c.l)[0] || {}).l || null,
    opcoes: m[b].slice().sort((x, y) => (ORDEM_Q[qualidade(x)] || 0) - (ORDEM_Q[qualidade(y)] || 0)),
  }));
}

/** Emissora oficial -> canais da lista (textos sem acento, minúsculos). */
const REGRAS = [
  [/prime\s*video|amazon/, /\b(prime\s*video|amazon\s*prime)\b/], [/premiere/, /\bpremiere\b/], [/sportv/, /\bsportv\b/],
  [/\bespn\b/, /\bespn\b/], [/\btnt\b/, /\btnt(\s*sports)?\b/], [/\bcaze/, /\bcaze/], [/paramount/, /\bparamount/],
  [/disney/, /\bdisney\b/], [/hbo\s*max|\bmax\b/, /\b(hbo\s*max|max\s*\d+)\b/], [/\bglobo\b/, /\bglobo\s*(sp|rj)\b/],
  [/\brecord\b/, /\brecord\s*(sp|tv)\b/], [/\bsbt\b/, /\bsbt\b/], [/\bband\b/, /\bband\b/],
];

const DIAS = ["Domingo", "Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado"];
function inicioDoDia(ms, mais) { const d = new Date(ms); d.setHours(0, 0, 0, 0); if (mais) d.setDate(d.getDate() + mais); return d.getTime(); }

export const Eventos = {
  jogos: {},
  baixado: {}, // "liga|data" -> quando
  quando: (j) => (j.estado === "pre" ? horaDe(j.ini) : j.situacao),

  async baixar(pedidos, agora) {
    if (!pedidos.length) return true;
    let ok = 0;
    const fila = pedidos.slice().sort((a, b) => a[1].length - b[1].length);
    const um = async () => {
      while (fila.length) {
        const p = fila.shift();
        try {
          const r = await Promise.race([
            fetch(API + LIGAS[p[0]][0] + "/scoreboard?dates=" + p[1]).then((x) => { if (!x.ok) throw new Error(String(x.status)); return x.json(); }),
            new Promise((_, rej) => setTimeout(() => rej(new Error("demorou")), 12000)),
          ]);
          ok++;
          this.baixado[p[0] + "|" + p[1]] = agora;
          lerPlacar(r, p[0]).forEach((j) => { this.jogos[j.id] = j; });
        } catch (e) { /* pede de novo na próxima volta */ }
      }
    };
    await Promise.all([um(), um(), um(), um()]);
    Object.keys(this.jogos).forEach((id) => { if (this.jogos[id].ini < agora - 4 * DIA) delete this.jogos[id]; });
    return ok > 0;
  },
  /** Volta completa de 10 em 10 min; entre uma e outra, só as ligas com jogo rolando ou começando. */
  atualizarHoje() {
    const agora = Date.now(), hoje = dataEspn(agora), m = {};
    LIGAS.forEach((_, i) => { if (agora - (this.baixado[i + "|" + hoje] || 0) >= 10 * MIN) m[i + "|" + hoje] = [i, hoje]; });
    Object.keys(this.jogos).forEach((id) => {
      const j = this.jogos[id];
      if (j.estado === "in" || (j.estado === "pre" && j.ini >= agora - 3 * HORA && j.ini <= agora + 15 * MIN)) { const d = dataEspn(j.ini); m[j.ordem + "|" + d] = [j.ordem, d]; }
    });
    return this.baixar(Object.keys(m).map((k) => m[k]), agora);
  },
  /** Próximos 6 dias e encerrados: um pedido por liga para o mês inteiro, de meia em meia hora. */
  atualizarSemana() {
    const agora = Date.now(), m = {};
    [dataEspn(agora - 2 * DIA, true), dataEspn(agora + 6 * DIA, true)].forEach((mes) => LIGAS.forEach((_, i) => {
      if (agora - (this.baixado[i + "|" + mes] || 0) >= 30 * MIN) m[i + "|" + mes] = [i, mes];
    }));
    return this.baixar(Object.keys(m).map((k) => m[k]), agora);
  },

  nomeDoDia(ms) {
    const agora = Date.now(), d = inicioDoDia(ms);
    if (d === inicioDoDia(agora)) return "Hoje";
    if (d === inicioDoDia(agora, 1)) return "Amanhã";
    if (d === inicioDoDia(agora, -1)) return "Ontem";
    const x = new Date(ms);
    return DIAS[x.getDay()] + ", " + p2(x.getDate()) + "/" + p2(x.getMonth() + 1);
  },
  legenda(j) {
    if (j.estado === "in") return j.situacao === "Ao vivo" ? "AO VIVO" : "AO VIVO · " + j.situacao;
    if (j.estado === "post") return (j.situacao === "Fim" ? "Encerrado" : j.situacao) + " · " + this.nomeDoDia(j.ini);
    return this.nomeDoDia(j.ini) + " · " + horaDe(j.ini);
  },
  /** [{titulo, jogos}] da aba "hoje", "proximos" ou "encerrados". */
  secoes(aba) {
    const agora = Date.now(), amanha = inicioDoDia(agora, 1);
    const todos = Object.keys(this.jogos).map((k) => this.jogos[k]);
    const ordem = (a, b) => a.ini - b.ini || a.ordem - b.ordem || (a.id < b.id ? -1 : 1);
    if (aba === "hoje") {
      return [
        { titulo: "Ao vivo agora", jogos: todos.filter((j) => j.estado === "in").sort(ordem) },
        { titulo: "Mais tarde", jogos: todos.filter((j) => j.estado === "pre" && j.ini < amanha && j.ini > agora - 3 * HORA).sort(ordem) },
      ].filter((s) => s.jogos.length);
    }
    const l = aba === "proximos"
      ? todos.filter((j) => j.estado === "pre" && j.ini >= amanha && j.ini < agora + 7 * DIA).sort(ordem)
      : todos.filter((j) => j.estado === "post" && j.ini <= agora && agora - j.ini < 2 * DIA).sort((a, b) => b.ini - a.ini || a.ordem - b.ordem);
    const out = [];
    l.forEach((j) => {
      const n = this.nomeDoDia(j.ini), u = out[out.length - 1];
      if (u && u.titulo === n) u.jogos.push(j); else out.push({ titulo: n, jogos: [j] });
    });
    return out;
  },

  /** Quem transmite oficialmente: [{n, i}]. */
  oficiais(j, transmissoes) {
    if (!transmissoes || !transmissoes.length) return [];
    const k = chaves(j);
    const x = transmissoes.filter((t) => {
      const p = String(t.d || "").split("-");
      if (p.length !== 3 || Math.abs(new Date(+p[0], +p[1] - 1, +p[2], 12).getTime() - j.ini) > 36 * HORA) return false;
      return ehOJogo(t.c, t.f, k);
    })[0];
    return ((x && x.t) || []).filter((e) => e.n);
  },
  /** Onde passa: primeiro o que o guia traz naquele horário; se nada, os canais da emissora oficial. */
  onde(j, Cat) {
    const k = chaves(j), oficiais = this.oficiais(j, Cat.transmissoes), acabou = j.estado === "post";
    let canais = [], relacionados = false;
    if (!acabou) {
      const cats = {};
      Cat.categorias.canais.forEach((c) => { if (!c.ids && RX_CAT.test(c.nome)) cats[c.id] = 1; });
      canais = agrupar(Cat.canais.filter((c) => (cats[c.c] || RX_ABERTO.test(c.b || c.n)) &&
        Cat.programas(c).some((p) => p.ini <= j.ini + 40 * MIN && p.fim >= j.ini - 10 * MIN && tituloDoJogo(p.t, k))));
      if (!canais.length && oficiais.length) {
        const usadas = [];
        oficiais.forEach((e) => { const n = palavras(e.n).join(" "); const r = REGRAS.filter((x) => x[0].test(n))[0]; if (r && usadas.indexOf(r) < 0) usadas.push(r); });
        const nomes = usadas.length ? Cat.canais.map((c) => [c, palavras(c.b || c.n).join(" ")]) : [];
        const ja = {};
        usadas.forEach((r) => agrupar(nomes.filter((x) => r[1].test(x[1])).map((x) => x[0])).forEach((c) => { if (!ja[c.nome]) { ja[c.nome] = 1; canais.push(c); } }));
        canais = canais.slice(0, 6).map((c) => ({ nome: c.nome, logo: c.logo, opcoes: c.opcoes.slice(0, 2) }));
        relacionados = canais.length > 0;
      }
    }
    const aviso = canais.length ? null : acabou ? "Este jogo já acabou."
      : oficiais.length ? "A transmissão oficial não está entre os nossos canais."
        : j.ini - Date.now() > 20 * HORA ? "Os canais aparecem aqui mais perto do jogo, quando o guia trouxer a programação do dia."
          : "O guia dos canais não traz este jogo. Procure na aba Ao vivo.";
    return { oficiais, canais, relacionados, aviso };
  },
};
