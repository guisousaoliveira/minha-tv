using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using Renci.SshNet;

namespace BadWolf.Instalador
{
    /// <summary>
    /// Instala o app numa TV LG (webOS) pela rede, do mesmo jeito das ferramentas da própria LG (ares):
    /// pega a chave na TV (porta 9991, "Key Server"), conecta por SSH (porta 9922), envia o .ipk e pede para instalar.
    /// </summary>
    public sealed class FluxoLg
    {
        const string AppId = "dev.guisousa.badwolftv";
        const string Temp = "/media/developer/temp";
        const int PortaSsh = 9922;

        readonly ITela tela;
        string app;
        bool pronta;

        public FluxoLg(ITela t) { tela = t; t.Passos = 4; }

        sealed class Tv { public string Ip, Nome; public bool Liberada; }

        public async Task Rodar()
        {
            await tela.Mostrar(new Pagina
            {
                Titulo = "Bad Wolf TV na sua LG",
                Texto = "Funciona em TVs LG com webOS, de 2018 em diante. Deixe a TV ligada e na mesma internet deste computador.",
                Botao = "Procurar minha TV",
            });
            while (true)
            {
                try
                {
                    app = Op.Demo ? "demo" : await Arquivos.AppDaTv(tela, 1, "BadWolfTV-LG.ipk");
                    var tv = await Escolher();
                    await Conectar(tv);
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
                Texto = "O Bad Wolf TV está instalado e já deve ter aberto na sua TV.\n\nDe vez em quando, abra o Developer Mode na TV e aperte EXTEND: se o prazo acabar, a LG remove o app. " + (Arquivos.AppDeDentro
                    ? "Para atualizar, baixe este instalador de novo em w4lle-tv.vercel.app/lg."
                    : "Para atualizar, é só abrir este instalador de novo."),
                Botao = "Fechar",
            });
        }

        // ---------- escolher a TV ----------

        async Task<Tv> Escolher()
        {
            var ip = Op.Valor("ip");
            string erro = null;
            while (true)
            {
                tela.Andamento(1, "Procurando a sua TV", ip == null ? "Olhando a sua rede, leva uns segundos" : "Falando com " + ip, null);
                var tvs = Op.Demo ? await DemoTvs() : ip == null ? await Procurar() : await Uma(ip);
                if (tvs.Count == 0)
                {
                    if (ip != null) erro = $"Nenhuma TV LG respondeu em {ip}.";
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
                    var p = await tela.Mostrar(new Pagina { Passo = 1, Titulo = "Em qual TV?", Opcoes = tvs.Select(t => t.Nome + " · " + t.Ip).ToArray(), Link = "Procurar de novo" });
                    if (p.Acao != Acao.Opcao) { ip = null; continue; }
                    tv = tvs[p.Indice];
                }
                if (tv.Liberada) return tv;
                ip = tv.Ip;
                while ((await tela.Mostrar(new Pagina
                {
                    Passo = 1,
                    Titulo = "Libere a sua TV",
                    Texto = "Só na primeira vez:",
                    Itens = new[]
                    {
                        "Crie uma conta de desenvolvedor LG (grátis) no site da LG",
                        "Na loja de apps da TV, instale o Developer Mode e entre com essa conta",
                        "Ligue o Dev Mode Status; a TV reinicia",
                        "Abra o Developer Mode de novo e ligue o Key Server",
                    },
                    Botao = "Já fiz, continuar",
                    Link = "Criar conta LG",
                })).Acao == Acao.Link)
                    Abrir("https://webostv.developer.lge.com/login");
            }
        }

        static void Abrir(string url) => System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo(url) { UseShellExecute = true });

        static async Task<List<Tv>> Uma(string ip)
        {
            if (!IPAddress.TryParse(ip, out _)) return new List<Tv>();
            if (await Rede.Aberta(ip, PortaSsh, 3000)) return new List<Tv> { new Tv { Ip = ip, Nome = "TV LG", Liberada = true } };
            return await Rede.Aberta(ip, 3000, 3000) || await Rede.Aberta(ip, 3001, 3000) ? new List<Tv> { new Tv { Ip = ip, Nome = "TV LG" } } : new List<Tv>();
        }

        /// <summary>As que já estão no modo desenvolvedor atendem na porta 9922; as outras se apresentam por SSDP.</summary>
        static async Task<List<Tv>> Procurar()
        {
            var ssdp = Apresentadas();
            var tvs = (await Rede.Procurar(PortaSsh)).Select(ip => new Tv { Ip = ip, Nome = "TV LG", Liberada = true }).ToList();
            foreach (var a in await ssdp)
            {
                var ja = tvs.FirstOrDefault(t => t.Ip == a.Key);
                if (ja != null) ja.Nome = a.Value;
                else tvs.Add(new Tv { Ip = a.Key, Nome = a.Value });
            }
            return tvs.OrderByDescending(t => t.Liberada).ToList();
        }

        static async Task<Dictionary<string, string>> Apresentadas()
        {
            var achadas = new Dictionary<string, string>();
            var pedido = Encoding.ASCII.GetBytes("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:lge-com:service:webos-second-screen:1\r\n\r\n");
            await Task.WhenAll(Rede.Meus().Select(async meu =>
            {
                try
                {
                    using (var u = new UdpClient(new IPEndPoint(meu, 0)))
                    {
                        var fim = Task.Delay(3500);
                        for (var i = 0; i < 2; i++) await u.SendAsync(pedido, pedido.Length, new IPEndPoint(IPAddress.Parse("239.255.255.250"), 1900));
                        while (true)
                        {
                            var chega = u.ReceiveAsync();
                            if (await Task.WhenAny(chega, fim) == fim) { _ = chega.ContinueWith(t => t.Exception, TaskContinuationOptions.OnlyOnFaulted); return; }
                            var r = await chega;
                            var texto = Encoding.UTF8.GetString(r.Buffer);
                            var nome = Regex.Match(texto, @"DLNADeviceName\.lge\.com:\s*(.+)", RegexOptions.IgnoreCase);
                            lock (achadas) achadas[r.RemoteEndPoint.Address.ToString()] = nome.Success ? Uri.UnescapeDataString(nome.Groups[1].Value.Trim()) : "TV LG";
                        }
                    }
                }
                catch (Exception) { /* esta placa de rede não faz busca */ }
            }));
            return achadas;
        }

        // ---------- instalar ----------

        async Task Conectar(Tv tv)
        {
            // a chave e a senha ficam guardadas (cifradas pelo Windows) para atualizar com um clique
            var guardado = Path.Combine(Arquivos.Pasta, "lg-" + tv.Ip.Replace('.', '-') + ".bin");
            var (senha, chave) = Lembrar(guardado);
            string erro = null;
            while (true)
            {
                var usouGuardada = senha != null && erro == null;
                if (!usouGuardada)
                {
                    var p = await tela.Mostrar(new Pagina
                    {
                        Passo = 2,
                        Titulo = "Senha da TV",
                        Texto = "No app Developer Mode da TV, com o Key Server ligado, copie a Passphrase: são 6 letras e números. Maiúsculas e minúsculas contam.",
                        Campo = "Passphrase",
                        Erro = erro,
                        Botao = "Instalar",
                    });
                    senha = p.Texto.Trim();
                    if (senha == "") { erro = "Digite a Passphrase que aparece na TV."; continue; }
                    chave = null;
                }
                tela.Andamento(2, "Instalando na TV", "Conectando", null);
                if (Op.Demo) { await Demo(); return; }
                try
                {
                    if (chave == null) chave = await BaixarChave(tv.Ip);
                    PrivateKeyFile k;
                    try { k = new PrivateKeyFile(new MemoryStream(Encoding.ASCII.GetBytes(chave)), senha); }
                    catch (Exception e) { Registro.Escrever("chave: " + e.Message); throw new SenhaErrada("A Passphrase não confere. Olhe de novo na TV."); }
                    using (k) await Task.Run(() => Enviar(tv.Ip, k));
                    Guardar(guardado, senha, chave);
                    return;
                }
                catch (SenhaErrada e) { erro = e.Message; senha = null; }
            }
        }

        sealed class SenhaErrada : Exception { public SenhaErrada(string m) : base(m) { } }

        static async Task<string> BaixarChave(string ip)
        {
            using (var h = new HttpClient { Timeout = TimeSpan.FromSeconds(8) })
                try { return await h.GetStringAsync("http://" + ip + ":9991/webos_rsa"); }
                catch (Exception e)
                {
                    Registro.Escrever("chave: " + e.Message);
                    throw new SenhaErrada("A TV não entregou a chave. Ligue o Key Server no Developer Mode e tente de novo.");
                }
        }

        void Enviar(string ip, PrivateKeyFile chave)
        {
            var dados = File.ReadAllBytes(app);
            using (var ssh = new SshClient(new ConnectionInfo(ip, PortaSsh, "prisoner", new PrivateKeyAuthenticationMethod("prisoner", chave)) { Timeout = TimeSpan.FromSeconds(20) }))
            {
                try { ssh.Connect(); }
                catch (Renci.SshNet.Common.SshAuthenticationException) { throw new SenhaErrada("A TV não aceitou a chave. Desligue e ligue o Key Server na TV e digite a Passphrase de novo."); }
                catch (Exception e) { Registro.Escrever("ssh: " + e); throw new Aviso("A TV parou de responder. Confira se ela está ligada e com o Developer Mode ativo."); }

                var destino = Temp + "/BadWolfTV-LG.ipk";
                using (var c = ssh.CreateCommand("/usr/bin/test -d " + Temp + " || /bin/mkdir -p " + Temp)) c.Execute();
                using (var c = ssh.CreateCommand("/bin/cat > \"" + destino + "\""))
                {
                    var fim = c.BeginExecute();
                    using (var s = c.CreateInputStream())
                        for (var i = 0; i < dados.Length; i += 16384)
                        {
                            s.Write(dados, i, Math.Min(16384, dados.Length - i));
                            tela.Andamento(2, "Instalando na TV", "Enviando o app", i * 100.0 / dados.Length);
                        }
                    c.EndExecute(fim);
                }
                using (var c = ssh.CreateCommand("/bin/ls -l \"" + destino + "\""))
                    if (!c.Execute().Contains(" " + dados.Length + " ")) throw new Aviso("O app não chegou inteiro na TV. Pode faltar espaço nela.");

                tela.Andamento(2, "Instalando na TV", "A TV está instalando", null);
                PedirInstalacao(ssh, destino);
                using (var c = ssh.CreateCommand("/bin/rm -f \"" + destino + "\"")) c.Execute();
                tela.Andamento(2, "Instalando na TV", "Abrindo na TV", 100);
                using (var c = ssh.CreateCommand("/usr/bin/luna-send-pub -n 1 'luna://com.webos.applicationManager/launch' '{\"id\":\"" + AppId + "\"}'"))
                {
                    c.CommandTimeout = TimeSpan.FromSeconds(15);
                    try { Registro.Escrever("abrir: " + c.Execute()); } catch (Exception e) { Registro.Escrever("abrir: " + e.Message); }
                }
            }
        }

        /// <summary>A TV vai contando o andamento, um JSON por vez, até dizer "installed" ou "FAILED".</summary>
        void PedirInstalacao(SshClient ssh, string ipk)
        {
            pronta = false;
            using (var c = ssh.CreateCommand("/usr/bin/luna-send-pub -i 'luna://com.webos.appInstallService/dev/install' '{\"id\":\"com.ares.defaultName\",\"ipkUrl\":\"" + ipk + "\",\"subscribe\":true}'"))
            {
                var r = c.BeginExecute();
                var entrada = c.CreateInputStream(); // fechar a entrada encerra o luna-send
                var limite = DateTime.UtcNow.AddSeconds(150);
                var tudo = new StringBuilder();
                var b = new byte[4096];
                try
                {
                    while (DateTime.UtcNow < limite)
                    {
                        var leitura = c.OutputStream.ReadAsync(b, 0, b.Length);
                        if (!leitura.Wait(limite - DateTime.UtcNow)) break;
                        if (leitura.Result == 0) break;
                        tudo.Append(Encoding.UTF8.GetString(b, 0, leitura.Result));
                        var t = tudo.ToString();
                        if (Regex.IsMatch(t, "\"state\"\\s*:\\s*\"[^\"]*FAILED", RegexOptions.IgnoreCase) || Regex.IsMatch(t, "\"returnValue\"\\s*:\\s*false"))
                        {
                            var m = Regex.Match(t, "\"(?:reason|errorText)\"\\s*:\\s*\"([^\"]+)\"");
                            throw new Aviso("A TV não aceitou a instalação." + (m.Success ? "\n\nDetalhe: " + m.Groups[1].Value : ""));
                        }
                        if (Regex.IsMatch(t, "\"state\"\\s*:\\s*\"(installed|SUCCESS)", RegexOptions.IgnoreCase)) { pronta = true; break; }
                    }
                }
                finally
                {
                    Registro.Escrever("instalar: " + Regex.Replace(tudo.ToString(), @"\s+", " "));
                    entrada.Dispose();
                    try { r.AsyncWaitHandle.WaitOne(3000); } catch (Exception) { }
                }
                if (!pronta) throw new Aviso("A TV demorou demais para instalar. Reinicie a TV e tente de novo.");
            }
        }

        // ---------- lembrar a senha ----------

        static (string, string) Lembrar(string arq)
        {
            try
            {
                var t = Encoding.UTF8.GetString(ProtectedData.Unprotect(File.ReadAllBytes(arq), null, DataProtectionScope.CurrentUser));
                var i = t.IndexOf('\n');
                return (t.Substring(0, i), t.Substring(i + 1));
            }
            catch (Exception) { return (null, null); }
        }

        static void Guardar(string arq, string senha, string chave)
        {
            try { File.WriteAllBytes(arq, ProtectedData.Protect(Encoding.UTF8.GetBytes(senha + "\n" + chave), null, DataProtectionScope.CurrentUser)); }
            catch (Exception e) { Registro.Escrever("guardar: " + e.Message); }
        }

        // ---------- demonstração ----------

        int buscasDemo;
        async Task<List<Tv>> DemoTvs()
        {
            await Task.Delay(2600);
            return new List<Tv> { new Tv { Ip = "192.168.0.23", Nome = "TV LG da Sala", Liberada = ++buscasDemo > 1 } };
        }

        async Task Demo()
        {
            await Task.Delay(900);
            for (var p = 0; p <= 100; p += 4) { tela.Andamento(2, "Instalando na TV", "Enviando o app", p); await Task.Delay(60); }
            tela.Andamento(2, "Instalando na TV", "A TV está instalando", null);
            await Task.Delay(2200);
        }
    }
}
