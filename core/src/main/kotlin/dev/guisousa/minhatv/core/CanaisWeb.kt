package dev.guisousa.minhatv.core

import java.text.Normalizer

/**
 * Canais ao vivo nos players de outros sites, os mesmos da TV do W4LLE (`src/data/tvPlayerSources.js` de lá). Cada player
 * é uma página pronta por canal; o app abre igual às [FontesWeb] dos filmes.
 *
 * A [TABELA] diz como cada site chama os canais do nosso catálogo. Canal que não está nela não tem fonte da web.
 */
object CanaisWeb {
    private class Site(val letra: Char, val id: String, val nome: String, val endereco: String, val instavel: Boolean = false)

    /** Na ordem de tentar: os que tocaram no teste primeiro. O StreamBetter pede "confirme que é humano". */
    private val sites = listOf(
        Site('e', "canal-embedtv", "EmbedTV", "https://w7.embedtv.lat/{c}"),
        Site('r', "canal-redeflix", "RedeFlix", "https://redeflixapi.autos/canal/{c}"),
        Site('k', "canal-reidosembeds", "Rei dos Embeds", "https://v1.rdembed.online/{c}"),
        Site('n', "canal-nossoplayer", "Nosso Player", "https://nossoplayeronlinehd.ink/tv/{c}"),
        Site('c', "canal-cdnembed", "CDN Embed", "https://1709.cdnembedcanais.xyz/{c}/"),
        Site('s', "canal-streambetter", "StreamBetter", "https://streambetter.homes/canal/{c}", instavel = true),
    )

    private val ACENTOS = Regex("\\p{Mn}+")
    private val CODEC = Regex("h\\.?26[45]")
    private val QUALIDADE = Regex("\\b(fhd|uhd|hd|sd|4k)\\b")
    private val SEPARADOR = Regex("[^a-z0-9]+")

    /** "SporTV 2 FHD" -> "sportv 2": o nome sem acento, qualidade e pontuação. */
    fun chave(canal: String): String =
        Normalizer.normalize(canal, Normalizer.Form.NFD).replace(ACENTOS, "").lowercase()
            .replace(CODEC, " ").replace("&", " e ").replace("+", " plus ")
            .replace(SEPARADOR, " ").replace(QUALIDADE, " ").trim().replace(Regex(" +"), " ")

    /** As fontes da web deste canal (pelo nome do catálogo), as [favoritas] primeiro. Vazio = não tem. */
    fun fontes(canal: String, favoritas: List<String> = emptyList()): List<FontesWeb.Fonte> {
        val codigos = tabela[chave(canal)] ?: return emptyList()
        val lista = sites.mapNotNull { s ->
            codigos[s.letra]?.let { FontesWeb.fixa(s.id, s.nome, s.endereco.replace("{c}", it), s.instavel) }
        }
        return lista.sortedBy { f -> favoritas.indexOf(f.id).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    private val tabela: Map<String, Map<Char, String>> by lazy {
        TABELA.trim().lines().associate { linha ->
            val (canal, codigos) = linha.trim().split('|')
            canal to codigos.split(' ').associate { it[0] to it.substring(2) }
        }
    }

    // canal|letra do site=código do canal nele
    private const val TABELA = """
a e e|e=aee r=aee k=ae c=aee s=a-e
amazon sat|k=amazonsat
amc|e=amc r=amc k=amc c=amc s=amc
animal planet|e=animalplanet r=animal-planet k=animalplanet c=animalplanet s=animal-planet
arte 1|r=arte1 k=arte1
axn|e=axn r=axn k=axn n=axn c=axn s=axn
band ba|k=bandba
band belem|k=bandpa
band mg|k=bandmg
band pe|k=bandpe
band rj|r=band-rj
band sp|e=band r=band-sp k=bandsp n=band c=band s=band-sp
bandeirantes|e=band r=band-sp n=band c=band
bandnews|r=band-news k=bandnews s=band-news
bandsports|e=bandsports r=band-sports k=bandsports n=bandsports c=bandsports s=band-sports
bis|e=bis k=bis c=bis s=bis
bloomberg|e=bloomberg k=bloomberg c=bloomberg s=bloomberg
canal brasil|k=canalbrasil s=canal-brasil
canal goat 1|r=canal-goat k=canalgoat
canal goat 2|k=canalgoat2
canal goat 3|k=canalgoat3
canal gov|k=canalgov
canal off|r=canal-off-2 k=canaloff s=canal-off
canal uol|k=canaluol
cartoon network|r=cartoon-network k=cartoonnetwork s=cartoon-network
cartoonito|e=cartoonito r=cartoonito k=cartoonito c=cartoonito s=cartoonito
cazetv|e=cazetv r=caze-tv k=cazetv c=cazetv s=caze-tv
cazetv 2|e=cazetv2 r=caze-tv-2 k=cazetv2 n=caze2 c=cazetv2 s=caze-tv-2
cazetv 3|e=cazetv3 k=cazetv3 n=caze3 c=cazetv3 s=caze-tv-3
cinemax|e=cinemax r=cinemax k=cinemax c=cinemax s=cinemax
cnn brasil|e=cnnbrasil r=cnn-brasil k=cnnbrasil c=cnnbrasil s=cnn-brasil
cnn brasil money|k=cnnbrasilmoney
combate|e=combate r=combate k=combate n=combate c=combate s=combate
comedy central|r=comedy-central
curta|e=curta! k=curta c=curta!
dazn|k=dazn s=dazn
desimpedidos|r=desimpedidos
discovery channel|e=discoverychannel r=discovery-channel k=discoverychannel n=discovery_channel_hd c=discoverychannel s=discovery-channel
discovery home e health|r=discovery-h-h k=discoveryheh s=discovery-home-e-health
discovery kids|e=discoverykids r=discovery-kids k=discoverykids n=discoverykids c=discoverykids s=discovery-kids
discovery science|r=discovery-science k=discoveryscience s=discovery-science
discovery theater|r=discovery-theater k=discoverytheater s=discovery-theater
discovery turbo|r=discovery-turbo k=discoveryturbo s=discovery-turbo
discovery world|r=discovery-world k=discoveryworld s=discovery-world
disney plus esportes 1|e=ds1 n=disneyplus1 c=ds1
disney plus esportes 2|e=ds2 k=disneyplus2 n=disneyplus2 c=ds2
disney plus esportes 3|e=ds3 k=disneyplus3 n=disneyplus3 c=ds3
disney plus esportes 4|e=ds4 k=disneyplus4 n=disneyplus4 c=ds4
disney plus esportes 5|e=ds5 k=disneyplus5 n=disneyplus5 c=ds5
disney plus esportes 6|e=ds6 k=disneyplus6 n=disneyplus6 c=ds6
disney plus esportes 7|e=ds7 k=disneyplus7 c=ds7
disney plus esportes 8|e=ds8 k=disneyplus8 c=ds8
disney plus esportes 9|e=ds9 c=ds9
dreamworks|r=dreamworks k=dreamworks s=dreamworks
espn|e=espn r=espn-1 k=espn n=espn c=espn s=espn
espn 2|e=espn2 r=espn-2 k=espn2 n=espn2 c=espn2 s=espn-2
espn 3|e=espn3 r=espn-3 k=espn3 n=espn3 c=espn3 s=espn-3
espn 4|e=espn4 r=espn-4 k=espn4 n=espn4 c=espn4 s=espn-4
espn 5|e=espn5 r=espn-5 k=espn5 n=espn5 c=espn5 s=espn-5
espn 6|e=espn6 r=espn-6 k=espn6 n=espn6 c=espn6 s=espn-6
fashiontv|e=fashiontv r=fashion-tv k=fashiontv c=fashiontv s=fashiontv
fifa plus|k=fifa
film e arts|k=filmarts
fish tv|e=fishtv r=fishtv k=fishtv c=fishtv s=fish-tv
food network|r=food-network k=foodnetwork
fuel tv|k=fueltv
futura|e=futura k=futura c=futura s=futura
ge tv|e=getv r=getv k=getv c=getv s=getv
geekdot|k=geekdot
globo alagoas|k=globoal
globo am|k=globoam
globo ba|k=globoba
globo df|k=globodf
globo go|k=globogo
globo mg|k=globomg
globo ms|k=globoms
globo rj|e=globorj r=globo-rj k=globorj n=globorj c=globorj s=globo-rj
globo rs|k=globors
globo sp|e=globosp r=globo-sp k=globosp n=globosp c=globosp s=globo-sp
globonews|e=globonews k=globonews c=globonews s=globo-news
globoplay novelas|k=globoplaynovelas s=globoplay-novelas
gloob|e=gloob k=gloob c=gloob s=gloob
gloobinho|e=gloobinho k=gloobinho c=gloobinho s=gloobinho
gnt|e=gnt k=gnt c=gnt s=gnt
hallo anime|r=hallo-anime
hallo classic|r=hallo-classic
hallo doc|r=hallo-doc
hallo movies|r=hallo-movies
hallo series|r=hallo-series
hbo|r=hbo k=hbo s=hbo
hbo 2|r=hbo-2 k=hbo2 s=hbo-2
hbo family|r=hbo-family k=hbofamily s=hbo-family
hbo mundi|r=hbo-mundi k=hbomundi s=hbo-mundi
hbo plus|r=hbo-100062 k=hboplus s=hbo-plus
hbo pop|r=hbo-pop k=hbopop s=hbo-pop
hbo signature|r=hbo-signature k=hbosignature s=hbo-signature
hbo xtreme|k=hboxtreme s=hbo-xtreme
hgtv|r=hgtv k=hgtv s=hgtv
history|r=history-1 k=history s=history
history 2|r=history-2 k=history2 s=history-2
hto kids|r=hto-kids
investigation discovery|e=investigacaodiscovery r=discovery-id k=discoveryid c=investigacaodiscovery s=discovery-id
jovem pan news|r=jp-news k=jovempannews s=jovem-pan-news
kuriakos cine|r=kuriakos-cine
kuriakos kids|r=kuriakos-kids
kuriakos tv|r=kuriakos-tv
lifetime|r=lifetime k=lifetime
loading|k=loading
max esportes 1|e=max1 k=max1 n=max1 c=max1
max esportes 2|e=max2 k=max2 n=max2 c=max2
max esportes 3|e=max3 k=max3 n=max3 c=max3
max esportes 4|e=max4 k=max4 n=max4 c=max4
max esportes 5|e=max5 k=max5 n=max5 c=max5
max esportes 6|k=max6
max esportes 7|k=max7
megapix|k=megapix s=megapix
modo viagem|k=modoviagem s=modo-viagem
multishow|e=multishow k=multishow n=multishow c=multishow s=multishow
mytime movie network|k=mytimemovienetwork
nba league pass 1|k=nbaleaguepass
nba league pass 2|k=nbaleaguepass2
nba league pass 3|k=nbaleaguepass3
nba league pass 4|k=nbaleaguepass4
nba league pass 5|k=nbaleaguepass5
nba league pass 6|k=nbaleaguepass6
nba tv|k=nbatv
nickonline|k=nickonline
nsports|e=nsports r=nsports k=nsports c=nsports s=n-sports
paramount plus 1|e=paramount1 r=paramount-plus-1 n=paramountplus c=paramount1
paramount plus 2|e=paramount2 r=paramount-plus-2 k=paramount2 c=paramount2 s=paramount-2
paramount plus 3|e=paramount3 r=paramount-plus-3 k=paramount3 c=paramount3 s=paramount-3
paramount plus 4|e=paramount4 r=paramount-plus-4 k=paramount4 c=paramount4 s=paramount-4
premiere 2|e=premiere2 r=premiere-2 k=premiere-2 n=premiere2 c=premiere2
premiere 3|e=premiere3 r=premiere-3 k=premiere-3 n=premiere3 c=premiere3
premiere 4|e=premiere4 r=premiere-4 k=premiere-4 n=premiere4 c=premiere4
premiere 5|e=premiere5 r=premiere-5 k=premiere-5 n=premiere5 c=premiere5
premiere 6|e=premiere6 r=premiere-6 k=premiere-6 n=premiere6 c=premiere6 s=premiere-6
premiere 7|e=premiere7 r=premiere-7 k=premiere-7 n=premiere7 c=premiere7 s=premiere-7
premiere 8|e=premiere8 r=premiere-8 k=premiere-8 n=premiere8 c=premiere8
premiere clubes|e=premiere r=premiere-1 k=premiere n=premiere c=premiere s=premiere
prime video 1|e=primevideo r=primevideo-1 k=primevideo n=primevideo c=primevideo
prime video 2|e=primevideo2 k=primevideo2 n=primevideo2 c=primevideo2
prime video 3|e=primevideo3 k=primevideo3 n=primevideo3 c=primevideo3
prime video 4|e=primevideo4 k=primevideo4 n=primevideo4 c=primevideo4
record go|r=recordtv-goias
record mt|k=recordmt
record news|r=record-news k=recordnews s=record-news
record pb correio|k=recordpb
record rj|r=record-rj
record rn tropical|k=recordrn
record sp|e=record r=record-sp k=recordsp n=record c=record s=record-sp
red bull tv|k=redbulltv
rede brasil|r=rede-brasil k=redebrasil
rede minas|k=redeminas
redetv|e=redetv!saopaulo r=redetv-plus k=redetv n=redetv c=redetv!saopaulo s=redetv
retro cartoon|k=retrocartoon
runtime|k=runtime
sabor e arte|r=sabor-arte
sbt ba aratu|r=sbt-tv-aratu
sbt interior|r=sbt-interior
sbt kids|k=sbtkids
sbt news|r=sbt-news k=sbtnews s=sbt-news
sbt pi cidade verde|k=sbtpi
sbt rj|r=sbt-rj
sbt sp|e=sbt r=sbt-sp k=sbt n=sbt c=sbt s=sbt
sony channel|r=canal-sony k=sony s=sony
sony movies|r=sony-movies k=sonymovies s=sony-movies
space|r=space k=space s=space
sport tv plus|k=sporttvplus
sportv|e=sportv r=sportv k=sportv n=sportv c=sportv s=sportv
sportv 2|e=sportv2 r=sportv-2 k=sportv2 n=sportv2 c=sportv2 s=sportv-2
sportv 3|e=sportv3 r=sportv-3 k=sportv3 n=sportv3 c=sportv3 s=sportv-3
sportv 4|k=sportv4
sportynet|e=sportynet k=sportynet c=sportynet s=sportynet
studio universal|e=studiouniversal k=studiouniversal c=studiouniversal s=studio-universal
tcm|e=tcm r=tcm k=tcm c=tcm s=tcm
telecine action|k=telecineaction s=telecine-action
telecine cult|k=telecinecult s=telecine-cult
telecine fun|k=telecinefun s=telecine-fun
telecine pipoca|k=telecinepipoca s=telecine-pipoca
telecine premium|k=telecinepremium s=telecine-premium
telecine touch|k=telecinetouch s=telecine-touch
tlc|e=tlc r=tlc k=tlc n=tlc c=tlc s=tlc
tnt|e=tnt r=tnt k=tnt n=tnt c=tnt s=tnt
tnt novelas|r=tnt-novelas k=tntnovelas s=tnt-novelas
tnt series|e=tntseries r=tnt-series k=tntseries n=tntseries c=tntseries s=tnt-series
tooncast|r=tooncast k=tooncast s=tooncast
travel box brazil|e=travelboxbrazil k=travelbox c=travelboxbrazil
tv brasil|e=tvbrasil r=tv-brasil k=tvbrasil c=tvbrasil s=tv-brasil
tv camara|k=tvcamara s=tv-camara
tv cultura|e=culturahd r=tv-cultura k=tvcultura n=cultura c=culturahd s=tv-cultura
tv gazeta|e=gazeta r=tv-gazeta k=gazeta c=gazeta
tv gazeta sp|e=gazeta r=tv-gazeta k=gazeta c=gazeta
tv justica|r=tv-justica
tv kidmais|k=tvkidmais s=tv-kidmais
tv maanaim|k=tvmaanaim
tv ra tim bum|e=tvratimbum r=tv-ratimbum k=tvratimbum c=tvratimbum s=tv-ra-tim-bum
tve|e=tve c=tve
ufc fight pass 1|k=ufcfightpass
universal tv|e=universal k=universaltv c=universal s=universal-tv
usa network|e=usa k=usa c=usa s=usa
warner channel|e=warner r=warner-tv k=warner c=warner s=warner
woohoo|e=woohoo k=woohoo c=woohoo
x sports|e=xsports r=xsports k=xsports c=xsports s=xsports
xtreme tv|k=xtremetv
"""
}
