/*
 * Dados do TMDB (fileiras, logo, elenco, episódios), com as mesmas regras do :core (TmdbCore.kt) dos outros apps.
 * O que dá para assistir continua vindo do nosso catálogo. Sem chave (build caseiro) tudo devolve vazio e as telas
 * usam só o catálogo.
 */
const CHAVE = (window.BW_CONFIG || {}).tmdb || "";
const BASE = "https://api.themoviedb.org/3";
const IMG = "https://image.tmdb.org/t/p/";
const MIN = 60000, HORA = 60 * MIN;

/** Telejornal e talk show: entulham as listas de séries (o celular e o site também tiram). */
export const SEM_TV = "10763,10767";

export const GENEROS = {
  28: "Ação", 12: "Aventura", 16: "Animação", 35: "Comédia", 80: "Crime", 99: "Documentário", 18: "Drama",
  10751: "Família", 14: "Fantasia", 36: "História", 27: "Terror", 10402: "Música", 9648: "Mistério", 10749: "Romance",
  878: "Ficção científica", 10770: "Filme de TV", 53: "Suspense", 10752: "Guerra", 37: "Faroeste",
  10759: "Ação e Aventura", 10762: "Kids", 10763: "Notícias", 10764: "Reality", 10765: "Sci-Fi e Fantasia",
  10766: "Novela", 10767: "Talk Show", 10768: "Guerra e Política",
};

/** Endereço da imagem; aceita o caminho do TMDB ("/abc.jpg" ou "abc.jpg") ou um endereço inteiro. */
export function img(c, tam) {
  if (!c) return null;
  if (c.indexOf("http") === 0) return c;
  return IMG + tam + (c.charAt(0) === "/" ? c : "/" + c);
}

/** 131 -> "2h 11min", 48 -> "48min". */
export function duracaoTexto(m) {
  if (!m || m <= 0) return null;
  const h = Math.floor(m / 60), r = m % 60;
  return h === 0 ? r + "min" : r === 0 ? h + "h" : h + "h " + r + "min";
}

const CLASSIND = ["L", "10", "12", "14", "16", "18"];
function normalizarClassificacao(b) {
  let v = String(b || "").trim().toUpperCase();
  if (v.length > 1 && v[0] === "A" && (v[1] === "L" || /\d/.test(v[1]))) v = v.slice(1);
  if (v === "LIVRE") v = "L";
  return CLASSIND.indexOf(v) >= 0 ? v : null;
}
function classificacaoBr(o) {
  const br = ((o.release_dates && o.release_dates.results) || []).filter((x) => x.iso_3166_1 === "BR")[0];
  if (br) {
    const d = br.release_dates || [];
    const ordem = d.filter((x) => x.type === 3).concat(d.filter((x) => x.type !== 3));
    for (let i = 0; i < ordem.length; i++) { const c = normalizarClassificacao(ordem[i].certification); if (c) return c; }
  }
  const cr = ((o.content_ratings && o.content_ratings.results) || []).filter((x) => x.iso_3166_1 === "BR")[0];
  return cr ? normalizarClassificacao(cr.rating) : null;
}

/** Logo oficial: português, depois inglês, depois qualquer (o pickLogo do site). */
function escolherLogo(logos) {
  const l = logos || [];
  const x = l.filter((i) => i.iso_639_1 === "pt")[0] || l.filter((i) => i.iso_639_1 === "en")[0] || l[0];
  return x ? x.file_path : null;
}

function itens(arr, tipoPadrao) {
  const out = [];
  (arr || []).forEach((o) => {
    const tipo = o.media_type || tipoPadrao;
    if ((tipo !== "movie" && tipo !== "tv") || !o.id || !(o.title || o.name)) return;
    const data = o.release_date || o.first_air_date || null;
    out.push({
      id: o.id, tipo, titulo: o.title || o.name, poster: o.poster_path || null, fundo: o.backdrop_path || null,
      nota: o.vote_average || 0, data, ano: data ? data.slice(0, 4) : null, generos: o.genre_ids || [], sinopse: o.overview || "",
    });
  });
  return out;
}
function unicos(l) {
  const v = {};
  return l.filter((x) => (v[x.tipo + x.id] ? false : (v[x.tipo + x.id] = 1)));
}

function pedir(caminho) {
  const u = BASE + caminho + (caminho.indexOf("?") >= 0 ? "&" : "?") + "api_key=" + CHAVE +
    (/[?&]language=/.test(caminho) ? "" : "&language=pt-BR");
  return Promise.race([
    fetch(u).then((r) => { if (!r.ok) throw new Error("TMDB " + r.status); return r.json(); }),
    new Promise((_, rej) => setTimeout(() => rej(new Error("TMDB demorou")), 15000)),
  ]);
}

const guardado = {};
/** Guarda a promessa (dois pedidos iguais viram um); erro não fica guardado. */
function memo(chave, validade, f) {
  const g = guardado[chave];
  if (g && Date.now() - g.em < validade) return g.p;
  const ks = Object.keys(guardado);
  if (ks.length > 250) ks.slice(0, 80).forEach((k) => delete guardado[k]);
  const p = f();
  guardado[chave] = { em: Date.now(), p };
  p.catch(() => { if (guardado[chave] && guardado[chave].p === p) delete guardado[chave]; });
  return p;
}
const tipoDe = (c) => (c.indexOf("/tv") >= 0 ? "tv" : c.indexOf("/movie") >= 0 ? "movie" : null);

export const Tmdb = {
  temChave: !!CHAVE,

  lista(caminho) {
    return memo("l:" + caminho, 30 * MIN, () => pedir(caminho).then((o) => unicos(itens(o.results, tipoDe(caminho)))));
  },
  pagina(caminho, n) {
    return memo("p:" + caminho + ":" + n, 30 * MIN, () => pedir(caminho + (caminho.indexOf("?") >= 0 ? "&" : "?") + "page=" + n)
      .then((o) => ({ itens: itens(o.results, tipoDe(caminho)), paginas: Math.min(o.total_pages || 0, 500), total: o.total_results })));
  },
  logo(tipo, id) {
    return memo("logo:" + tipo + id, 24 * HORA, () => pedir("/" + tipo + "/" + id + "/images?include_image_language=pt,en,null&language=")
      .then((o) => escolherLogo(o.logos)));
  },
  buscar(q) {
    q = q.trim();
    return memo("b:" + q.toLowerCase(), 15 * MIN, () => pedir("/search/multi?include_adult=false&query=" + encodeURIComponent(q)).then((o) => {
      const r = o.results || [];
      // a busca bateu primeiro numa pessoa: os trabalhos conhecidos dela vêm antes
      const dela = r[0] && r[0].media_type === "person" ? itens(r[0].known_for, null) : [];
      return unicos(dela.concat(itens(r, null)));
    }));
  },
  detalhes(tipo, id) {
    return memo("d:" + tipo + id, 6 * HORA, async () => {
      const tv = tipo === "tv";
      const o = await pedir("/" + tipo + "/" + id + "?append_to_response=" +
        (tv ? "aggregate_credits,images,videos,content_ratings,recommendations" : "credits,images,videos,release_dates,recommendations") +
        "&include_image_language=pt,en,null&include_video_language=pt,en,null");
      let sinopse = o.overview || "", ingles = false;
      if (!sinopse) {
        try { sinopse = (await pedir("/" + tipo + "/" + id + "?language=en-US")).overview || ""; ingles = !!sinopse; } catch (e) { /* fica sem */ }
      }
      const im = o.images || {};
      const limpos = (im.backdrops || []).filter((x) => !x.iso_639_1);
      const fundo = o.backdrop_path && (!limpos.length || limpos.some((x) => x.file_path === o.backdrop_path))
        ? o.backdrop_path : (limpos[0] ? limpos[0].file_path : o.backdrop_path);
      const cast = ((tv ? o.aggregate_credits : o.credits) || {}).cast || [];
      const data = o.release_date || o.first_air_date || null;
      // trailer oficial; senão qualquer trailer, senão teaser
      const vids = ((o.videos && o.videos.results) || []).filter((v) => v.site === "YouTube" && v.key);
      const trailer = vids.filter((v) => v.type === "Trailer" && v.official)[0] || vids.filter((v) => v.type === "Trailer")[0] || vids.filter((v) => v.type === "Teaser")[0];
      const prox = o.next_episode_to_air;
      return {
        id, tipo, sinopse, ingles, fundo, logo: escolherLogo(im.logos), nota: o.vote_average || 0,
        data, ano: data ? data.slice(0, 4) : null, duracao: o.runtime || 0, temporadas: o.number_of_seasons || 0,
        generos: (o.genres || []).map((g) => g.name), classificacao: classificacaoBr(o),
        elenco: cast.slice(0, 20).map((p) => ({ nome: String(p.name || "").replace(/[\u0000-\u001f\u00a0\u115f\u1160\u2000-\u200f\u2028-\u202f\u205f-\u2064\u3000\u3164\ufeff]+/g, " ").trim() || p.original_name || "", papel: (tv ? (p.roles && p.roles[0] && p.roles[0].character) : p.character) || "", foto: p.profile_path })),
        trailer: trailer ? trailer.key : null,
        recomendacoes: itens(o.recommendations && o.recommendations.results, tipo).filter((x) => x.poster),
        emissora: o.networks && o.networks[0] ? o.networks[0].name : null,
        proximo: prox && prox.season_number ? "T" + prox.season_number + " E" + prox.episode_number : null,
      };
    });
  },
  /** Episódios de uma temporada: {número: {nome, sinopse, imagem, duracao}}. */
  temporada(id, n) {
    return memo("t:" + id + ":" + n, 6 * HORA, () => pedir("/tv/" + id + "/season/" + n).then((o) => {
      const m = {};
      (o.episodes || []).forEach((e) => { m[e.episode_number] = { nome: e.name, sinopse: e.overview, imagem: e.still_path, duracao: e.runtime }; });
      return m;
    }));
  },
};
