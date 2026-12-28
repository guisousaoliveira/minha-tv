using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using System.Xml.Linq;

namespace BadWolf.Instalador
{
    /// <summary>
    /// Instala o app numa TV Samsung (2018 ou mais nova) pela rede.
    /// Quem conversa com a TV é o Apps2Samsung (programa livre, GPL-3.0): github.com/Apps2Samsung/Apps2Samsung.
    /// Aqui baixamos a versão testada dele e explicamos em português o que falta fazer.
    /// </summary>
    public sealed class FluxoSamsung
    {
        const string Versao = "3.3.1";
        const string Zip = "https://github.com/Apps2Samsung/Apps2Samsung/releases/download/v" + Versao + "/Apps2Samsung.Cli-v" + Versao + "-win-x64.zip";
        const string ZipSha = "286fc1fcd3c82a3f39a0cff90c5699818300add981bbc44b77e2d1a04289b351";

        readonly ITela tela;
        string cli, app;
        int buscasDemo;
        Process rodando;

        public FluxoSamsung(ITela t) { tela = t; t.Passos = 4; }

        /// <summary>Fecharam a janela: não deixa a ferramenta rodando escondida.</summary>
        public void Parar() { try { if (rodando != null && !rodando.HasExited) rodando.Kill(); } catch (Exception) { } }

        public async Task Rodar()
        {
            await tela.Mostrar(new Pagina
            {
                Titulo = "Bad Wolf TV na sua Samsung",
                Texto = "Funciona em TVs Samsung de 2018 em diante. Deixe a TV ligada e na mesma internet deste computador.",
                Botao = "Procurar minha TV",
            });
            while (true)
            {
                try
                {
                    await Preparar();
                    var tv = await Escolher();
                    if (!await Instalar(tv)) continue;
                    break;
                }
                catch (Exception e)
                {
                    Registro.Escrever("falha: " + e);
                    var frase = e is Aviso ? e.Message : "Algo falhou no meio do caminho. Confira se a TV está ligada e tente de novo.\n\nDetalhe: " + e.Message;
                    await tela.Mostrar(new Pagina { Passo = 2, Titulo = "Não deu certo", Texto = frase, Botao = "Tentar de novo" });
                }
            }
            await tela.Mostrar(new Pagina
            {
                Passo = 3,
                Titulo = "Tudo pronto",
                Texto = "O Bad Wolf TV está instalado e já deve ter aberto na sua TV. Para atualizar depois, é só abrir este instalador de novo.",
                Botao = "Fechar",
            });
        }

        async Task Preparar()
        {
            var dir = Path.Combine(Arquivos.Pasta, "samsung-" + Versao);
            cli = Op.Valor("ferramenta") ?? Achar(dir);
            if (cli == null)
            {
                var zip = Path.Combine(Arquivos.Pasta, "ferramenta.zip");
                await Arquivos.Baixar(tela, 1, "Preparando", Zip, zip, ZipSha);
                if (!Op.Demo)
                {
                    if (Directory.Exists(dir)) Directory.Delete(dir, true);
                    await Task.Run(() => ZipFile.ExtractToDirectory(zip, dir));
                    File.Delete(zip);
                    cli = Achar(dir) ?? throw new Aviso("A ferramenta de instalação veio incompleta. Tente de novo.");
                }
                else cli = "demo";
            }
            app = Op.Demo ? "demo" : await Arquivos.AppDaTv(tela, 1, "BadWolfTV-Samsung.wgt");
        }

        static string Achar(string dir) => Directory.Exists(dir) ? Directory.GetFiles(dir, "apps2samsung-cli.exe", SearchOption.AllDirectories).FirstOrDefault() : null;

        // ---------- escolher a TV ----------

        async Task<XElement> Escolher()
        {
            var ip = Op.Valor("ip");
            string erro = null;
            while (true)
            {
                tela.Andamento(1, "Procurando a sua TV", ip == null ? "Olhando a sua rede, leva uns segundos" : "Falando com " + ip, null);
                var r = await Ferramenta(null, ip == null ? new[] { "scan" } : new[] { "tv", ip });
                var tvs = ip == null ? r?.Element("tvs")?.Elements().ToList() ?? new List<XElement>()
                                     : r?.Element("tv") is XElement uma ? new List<XElement> { uma } : new List<XElement>();
                if (tvs.Count == 0)
                {
                    if (ip != null) erro = $"Nenhuma TV Samsung respondeu em {ip}.";
                    else if (r.Sim("blockedByOs")) erro = "O Windows bloqueou a busca. Libere este programa no aviso do firewall.";
                    var p = await tela.Mostrar(new Pagina
                    {
                        Passo = 1,
                        Titulo = "Não achei a sua TV",
                        Texto = "Confira se ela está ligada e na mesma internet (Wi-Fi ou cabo) deste computador. Se souber o IP da TV, pode digitar aqui.",
                        Campo = "IP da TV (opcional)",
                        Erro = erro,
                        Botao = "Procurar de novo",
                    });
                    ip = p.Texto.Trim() == "" ? null : p.Texto.Trim();
                    erro = null;
                    continue;
                }
                var tv = tvs[0];
                if (tvs.Count > 1)
                {
                    var p = await tela.Mostrar(new Pagina { Passo = 1, Titulo = "Em qual TV?", Opcoes = tvs.Select(Nome).ToArray(), Link = "Procurar de novo" });
                    if (p.Acao != Acao.Opcao) { ip = null; continue; }
                    tv = tvs[p.Indice];
                }
                if (tv.Sim("ready")) return tv;
                ip = tv.Texto("ip");
                await Liberar(tv, r.Texto("localIp"));
            }
        }

        static string Nome(XElement tv)
        {
            var n = string.Join(" · ", new[] { tv.Texto("name"), tv.Texto("model") }.Where(s => s != ""));
            return n == "" ? "TV Samsung · " + tv.Texto("ip") : n;
        }

        Task Liberar(XElement tv, string meuIp)
        {
            var p = new Pagina { Passo = 1, Botao = "Já fiz, continuar" };
            switch (tv.Texto("problem"))
            {
                case "DeveloperModeOff":
                case "IpMismatch":
                case "IpReversed":
                    p.Titulo = "Libere a sua TV";
                    p.Texto = tv.Texto("problem") == "DeveloperModeOff" ? "Só na primeira vez. No controle da TV:"
                        : tv.Texto("problem") == "IpReversed" ? "O número foi digitado de trás para a frente. Corrija na TV:"
                        : "A TV está liberada para outro computador. Troque o número na TV:";
                    p.Itens = new[]
                    {
                        "Abra Apps e digite 12345 (sem números no controle? use o botão 123)",
                        "Ligue o Developer mode",
                        "Em Host PC IP, digite o número abaixo e dê OK",
                        "Segure o botão de desligar até aparecer a marca Samsung",
                    };
                    p.DestaqueNome = "Host PC IP";
                    p.Destaque = meuIp;
                    break;
                default:
                    p.Titulo = "Reinicie a TV";
                    p.Texto = "Ela já está liberada, só falta reiniciar. Segure o botão de desligar até aparecer a marca Samsung, ou tire da tomada por 1 minuto.";
                    p.Botao = "Já reiniciei";
                    break;
            }
            return tela.Mostrar(p);
        }

        // ---------- instalar ----------

        /// <summary>
        /// Primeiro com o certificado livre do Tizen, que não pede conta nenhuma. A TV que não aceita
        /// (as mais novas) recebe o certificado da Samsung, feito com a conta da pessoa.
        /// O que funcionou fica anotado: atualizar com outro certificado obrigaria a apagar o app da TV.
        /// </summary>
        async Task<bool> Instalar(XElement tv)
        {
            var ip = tv.Texto("ip");
            var quem = Regex.Replace(tv.Texto("mac") == "" ? ip : tv.Texto("mac"), "[^A-Za-z0-9]", "");
            var nota = Path.Combine(Arquivos.Pasta, "samsung-" + quem + ".txt");
            var conta = File.Exists(nota) && File.ReadAllText(nota) == "conta";
            var apagar = false;
            while (true)
            {
                var args = new List<string> { "install", app, "--tv", ip, "--launch", "--yes", conta ? "--samsung-cert" : "--tizen-cert" };
                if (apagar) args.Add("--allow-remove");
                tela.Andamento(2, "Instalando na TV", "Conectando", null);
                var r = await Ferramenta(Acompanhar, args.ToArray());
                if (r.Sim("ok"))
                {
                    if (!Op.Demo) File.WriteAllText(nota, conta ? "conta" : "livre");
                    return true;
                }
                var erro = r.Texto("error");
                if (Regex.IsMatch(erro, "allow-remove|only a remove"))
                {
                    var p = await tela.Mostrar(new Pagina
                    {
                        Passo = 2,
                        Titulo = "Já tem um na TV",
                        Texto = "O Bad Wolf TV que está na TV é de outra instalação e precisa sair para entrar o novo. A lista e o histórico salvos só naquela TV são apagados; os da sua conta continuam.",
                        Botao = "Trocar pelo novo",
                        Link = "Cancelar",
                    });
                    if (p.Acao != Acao.Botao) return false;
                    apagar = true;
                    continue;
                }
                if (Regex.IsMatch(erro, "does not answer|No Samsung TV answers|Stopped before"))
                    throw new Aviso("A TV parou de responder. Confira se ela está ligada e tente de novo.");
                if (!conta)
                {
                    conta = true;
                    await tela.Mostrar(new Pagina
                    {
                        Passo = 2,
                        Titulo = "Entre na conta Samsung",
                        Texto = "A sua TV pede a autorização de uma conta Samsung (é grátis). Vai abrir o site da Samsung no navegador: entre lá e volte para esta janela.",
                        Botao = "Abrir o site da Samsung",
                    });
                    continue;
                }
                if (erro.Contains("email address")) throw new Aviso("A sua conta Samsung está sem e-mail. Cadastre um em account.samsung.com e tente de novo.");
                throw new Aviso("A TV não aceitou a instalação." + (erro == "" ? "" : "\n\nDetalhe: " + (erro.Length > 220 ? erro.Substring(0, 220) + "..." : erro)));
            }
        }

        /// <summary>O que a ferramenta vai contando, em português.</summary>
        void Acompanhar(string l)
        {
            var m = Regex.Match(l, @"^Installing on TV.*?(\d{1,3})%");
            if (m.Success) tela.Andamento(2, "Instalando na TV", "Enviando o app", int.Parse(m.Groups[1].Value));
            else if (Regex.IsMatch(l, "sign-in is needed|sign in there")) tela.Andamento(2, "Entre na conta Samsung", "Esperando você entrar pelo navegador", null);
            else if (Regex.IsMatch(l, "certificate|keypair|Re-signing", RegexOptions.IgnoreCase) && !l.StartsWith("warning")) tela.Andamento(2, "Instalando na TV", "Preparando o app para a sua TV", null);
            else if (l.StartsWith("Launching")) tela.Andamento(2, "Instalando na TV", "Abrindo na TV", 100);
        }

        /// <summary>Roda a ferramenta e devolve a resposta dela.</summary>
        async Task<XElement> Ferramenta(Action<string> linha, params string[] args)
        {
            if (Op.Demo) return await DemoFerramenta(linha, args);
            var i = new ProcessStartInfo(cli, string.Join(" ", args.Concat(new[] { "--json" }).Select(a => "\"" + a + "\"")))
            {
                UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true,
                StandardOutputEncoding = Encoding.UTF8, StandardErrorEncoding = Encoding.UTF8,
            };
            using (var p = rodando = Process.Start(i))
            {
                p.ErrorDataReceived += (s, e) => { if (e.Data != null) { Registro.Escrever("  ferramenta: " + e.Data); linha?.Invoke(e.Data); } };
                p.BeginErrorReadLine();
                var saida = await p.StandardOutput.ReadToEndAsync();
                await Task.Run(() => p.WaitForExit());
                rodando = null;
                Registro.Escrever("  resposta: " + Regex.Replace(saida, @"\s+", " "));
                return Json.Ler(saida) ?? new XElement("root");
            }
        }

        async Task<XElement> DemoFerramenta(Action<string> linha, string[] args)
        {
            if (args[0] == "scan" || args[0] == "tv")
            {
                await Task.Delay(2600);
                buscasDemo++;
                var tv = "{\"ip\":\"192.168.0.23\",\"name\":\"TV da Sala\",\"model\":\"QN55Q60\",\"ready\":" + (buscasDemo > 1 ? "true" : "false") + ",\"problem\":\"DeveloperModeOff\"}";
                return Json.Ler("{\"ok\":true,\"localIp\":\"192.168.0.10\",\"tvs\":[" + tv + "],\"tv\":" + tv + "}");
            }
            if (args.Contains("--tizen-cert"))
            {
                linha("Making a certificate");
                await Task.Delay(1800);
                return Json.Ler("{\"ok\":false,\"error\":\"The TV rejected the Tizen certificate\"}");
            }
            linha("sign in there");
            await Task.Delay(3000);
            for (var p = 0; p <= 100; p += 4) { linha("Installing on TV… " + p + "%"); await Task.Delay(90); }
            linha("Launching");
            await Task.Delay(900);
            return Json.Ler("{\"ok\":true}");
        }
    }

    /// <summary>Anotações para os testes e para descobrir o que houve quando algo falha.</summary>
    public static class Registro
    {
        static readonly object Trava = new object();
        public static void Escrever(string t)
        {
            try { lock (Trava) File.AppendAllText(Op.Valor("registro") ?? Path.Combine(Arquivos.Pasta, "registro.txt"), $"{DateTime.Now:HH:mm:ss} {t}{Environment.NewLine}"); }
            catch (Exception) { }
        }
    }
}
