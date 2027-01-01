using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Runtime.Serialization.Json;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Xml;
using System.Xml.Linq;

namespace BadWolf.Instalador
{
    public static class Json
    {
        public static XElement Ler(string texto)
        {
            try
            {
                using (var r = JsonReaderWriterFactory.CreateJsonReader(Encoding.UTF8.GetBytes(texto), XmlDictionaryReaderQuotas.Max))
                    return XElement.Load(r);
            }
            catch (Exception) { return null; }
        }
        public static string Texto(this XElement e, string nome) => e?.Element(nome)?.Value ?? "";
        public static bool Sim(this XElement e, string nome) => e.Texto(nome) == "true";
    }

    public static class Arquivos
    {
        public const string Release = "https://github.com/guisousaoliveira/minha-tv/releases/latest/download/";

        public static readonly string Pasta = Directory.CreateDirectory(Op.Valor("pasta")
            ?? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "BadWolfTV-Instalador")).FullName;

        static readonly HttpClient Http = new HttpClient { Timeout = Timeout.InfiniteTimeSpan };

        static Arquivos()
        {
            ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
        }

        /// <summary>Baixa mostrando quanto falta. Com `sha256`, recusa um arquivo diferente do esperado.</summary>
        public static async Task Baixar(ITela tela, int passo, string titulo, string url, string destino, string sha256 = null)
        {
            if (Op.Demo) { await DemoAndamento(tela, passo, titulo, "MB", 34); return; }
            tela.Andamento(passo, titulo, "Conectando...", null);
            var parcial = destino + ".parcial";
            try
            {
                if (Op.Tem("semrede")) throw new IOException("teste");
                using (var r = await Http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead))
                {
                    r.EnsureSuccessStatusCode();
                    var total = r.Content.Headers.ContentLength;
                    using (var de = await r.Content.ReadAsStreamAsync())
                    using (var para = File.Create(parcial))
                    {
                        var b = new byte[81920];
                        long feito = 0;
                        var ultimo = DateTime.MinValue;
                        while (true)
                        {
                            // internet que cai no meio: desiste em vez de ficar parado para sempre
                            var leitura = de.ReadAsync(b, 0, b.Length);
                            if (await Task.WhenAny(leitura, Task.Delay(30000)) != leitura) throw new IOException("parou no meio");
                            var n = await leitura;
                            if (n == 0) break;
                            await para.WriteAsync(b, 0, n);
                            feito += n;
                            if ((DateTime.UtcNow - ultimo).TotalMilliseconds < 80) continue;
                            ultimo = DateTime.UtcNow;
                            tela.Andamento(passo, titulo, total > 0 ? $"{Mega(feito)} de {Mega(total.Value)}" : Mega(feito), total > 0 ? feito * 100.0 / total : (double?)null);
                        }
                        if (total > 0 && feito != total) throw new IOException("veio incompleto");
                    }
                }
            }
            catch (Exception e) when (!(e is Aviso))
            {
                Registro.Escrever("baixar " + url + ": " + e);
                // o Windows 7 e o 8 não têm a criptografia que o GitHub exige: com internet boa, falha igual
                throw new Aviso(Environment.OSVersion.Version.Major < 10
                    ? "Este Windows é antigo e não conseguiu baixar. Confira a internet ou use um computador com Windows 10 ou 11."
                    : "Não deu para baixar. Confira a internet deste computador e tente de novo.");
            }
            if (sha256 != null)
                using (var h = SHA256.Create())
                using (var f = File.OpenRead(parcial))
                    if (!BitConverter.ToString(h.ComputeHash(f)).Replace("-", "").Equals(sha256, StringComparison.OrdinalIgnoreCase))
                        throw new Aviso("O arquivo baixado veio diferente do esperado. Tente de novo.");
            if (File.Exists(destino)) File.Delete(destino);
            File.Move(parcial, destino);
        }

        /// <summary>Verdadeiro quando não deu para baixar e foi o app que veio dentro do instalador.</summary>
        public static bool AppDeDentro;

        /// <summary>O app da TV: o que estiver ao lado do instalador ou, normalmente, o mais novo publicado. Sem conseguir baixar, o que veio dentro.</summary>
        public static async Task<string> AppDaTv(ITela tela, int passo, string nome)
        {
            var aoLado = Op.Valor("app") ?? Path.Combine(AppDomain.CurrentDomain.BaseDirectory, nome);
            if (File.Exists(aoLado)) return aoLado;
            var destino = Path.Combine(Pasta, nome);
            try { await Baixar(tela, passo, "Baixando o Bad Wolf TV", Release + nome, destino); AppDeDentro = false; }
            catch (Aviso)
            {
                using (var de = typeof(Arquivos).Assembly.GetManifestResourceStream("app-da-tv"))
                {
                    if (de == null) throw;
                    using (var para = File.Create(destino)) de.CopyTo(para);
                }
                AppDeDentro = true;
                Registro.Escrever("usando o app de dentro do instalador");
            }
            return destino;
        }

        static string Mega(long b) => (b / 1048576.0).ToString("0.0") + " MB";

        public static async Task DemoAndamento(ITela tela, int passo, string titulo, string unidade, double total)
        {
            for (var p = 0; p <= 100; p += 2)
            {
                tela.Andamento(passo, titulo, unidade == "MB" ? $"{total * p / 100:0.0} MB de {total:0.0} MB" : unidade, p);
                await Task.Delay(35);
            }
        }
    }

    public static class Rede
    {
        /// <summary>Os endereços deste computador nas redes de casa (sem VPN nem placa virtual sem saída).</summary>
        public static List<IPAddress> Meus()
        {
            var l = new List<IPAddress>();
            foreach (var n in NetworkInterface.GetAllNetworkInterfaces())
            {
                if (n.OperationalStatus != OperationalStatus.Up || n.NetworkInterfaceType == NetworkInterfaceType.Loopback) continue;
                var p = n.GetIPProperties();
                foreach (var u in p.UnicastAddresses)
                    if (u.Address.AddressFamily == AddressFamily.InterNetwork && !u.Address.ToString().StartsWith("169.254.")) l.Add(u.Address);
            }
            return l;
        }

        public static async Task<bool> Aberta(string ip, int porta, int ms = 900)
        {
            using (var c = new TcpClient())
            {
                try
                {
                    var t = c.ConnectAsync(ip, porta);
                    if (await Task.WhenAny(t, Task.Delay(ms)) != t) { _ = t.ContinueWith(x => x.Exception, TaskContinuationOptions.OnlyOnFaulted); return false; }
                    await t;
                    return true;
                }
                catch (Exception) { return false; }
            }
        }

        /// <summary>Quem, na rede de casa, atende nesta porta.</summary>
        public static async Task<List<string>> Procurar(int porta)
        {
            var ips = Meus().Select(m => m.ToString()).Select(m => m.Substring(0, m.LastIndexOf('.') + 1)).Distinct()
                .SelectMany(b => Enumerable.Range(1, 254).Select(i => b + i)).ToList();
            var vaga = new SemaphoreSlim(128);
            var achados = await Task.WhenAll(ips.Select(async ip =>
            {
                await vaga.WaitAsync();
                try { return await Aberta(ip, porta) ? ip : null; }
                finally { vaga.Release(); }
            }));
            return achados.Where(a => a != null).ToList();
        }
    }
}
