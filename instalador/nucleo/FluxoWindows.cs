#if WINDOWS
using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.Win32;

namespace BadWolf.Instalador
{
    /// <summary>
    /// Instala o app no computador. Estas são só as telas: quem copia os arquivos, cria os atalhos e o "desinstalar"
    /// é o instalador interno (Inno Setup, desktop\instalador\BadWolfTV.iss), que vai aqui dentro e roda escondido.
    /// O atualizador do app chama com /SILENT: aí não pergunta nada, instala e abre o app de novo.
    /// </summary>
    sealed class FluxoWindows
    {
        const string Nome = "Bad Wolf TV", Exe = Nome + ".exe";
        const string Chave = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\{B7D3E0A2-5C41-4E8F-9A6B-2F1D7C0E4B93}_is1";

        readonly Janela tela;
        string pasta, instalada;
        int modo; // 0 = por cima, 1 = do zero, 2 = do zero e apagar lista e configurações

        public FluxoWindows(Janela t) { tela = t; t.Passos = 3; Descobrir(); }

        static string Versao => typeof(FluxoWindows).Assembly.GetName().Version.ToString(3);

        void Descobrir()
        {
            using (var k = Registry.CurrentUser.OpenSubKey(Chave))
            {
                instalada = k?.GetValue("DisplayVersion") as string;
                pasta = Op.Valor("dir") ?? (k?.GetValue("InstallLocation") as string)?.TrimEnd('\\');
            }
            if (string.IsNullOrEmpty(pasta)) pasta = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), Nome);
            if (instalada == null && File.Exists(Path.Combine(pasta, Exe))) instalada = "?"; // instalador antigo (MSI)
        }

        public async Task Rodar()
        {
            var direto = Op.Tem("silent");
            while (true)
            {
                try
                {
                    if (!direto) await Perguntar();
                    if (!await FecharApp(direto)) { direto = false; continue; }
                    await Instalar();
                    break;
                }
                catch (Exception e)
                {
                    Registro.Escrever("falha: " + e);
                    direto = false;
                    await tela.Mostrar(new Pagina { Passo = 1, Titulo = "Não deu certo", Texto = e is Aviso ? e.Message : "Algo falhou no meio do caminho.\n\nDetalhe: " + e.Message, Botao = "Tentar de novo" });
                }
            }
            if (Op.Tem("silent")) { Abrir(); return; }
            var r = await tela.Mostrar(new Pagina
            {
                Passo = 2,
                Titulo = "Tudo pronto",
                Texto = "O Bad Wolf TV está instalado. Você encontra o atalho na sua área de trabalho.",
                Botao = "Abrir Bad Wolf TV",
            });
            if (r.Acao == Acao.Botao) Abrir();
        }

        async Task Perguntar()
        {
            while (true)
            {
                modo = 0;
                var r = await tela.Mostrar(new Pagina
                {
                    Titulo = "Bad Wolf TV",
                    Texto = instalada == null ? "Canais ao vivo, filmes e séries no seu computador. Instala em menos de um minuto."
                        : instalada == "?" || instalada == Versao ? "O Bad Wolf TV já está neste computador. Dá para instalar por cima sem perder nada."
                        : $"Você tem a versão {instalada}. Vamos atualizar para a {Versao} sem perder nada.",
                    Botao = instalada == null ? "Instalar Bad Wolf TV" : instalada == "?" || instalada == Versao ? "Instalar por cima" : "Atualizar Bad Wolf TV",
                    Link = instalada == null ? "Escolher a pasta" : "Reinstalar do zero",
                });
                if (r.Acao == Acao.Botao) return;
                if (instalada == null) { EscolherPasta(); continue; }
                r = await tela.Mostrar(new Pagina
                {
                    Titulo = "Reinstalar do zero",
                    Texto = "O app é apagado e instalado de novo. Quer manter sua lista, favoritos e configurações deste computador?",
                    Botao = "Manter minha lista",
                    Link = "Apagar tudo",
                    Link2 = "Voltar",
                });
                if (r.Acao == Acao.Link2) continue;
                modo = r.Acao == Acao.Botao ? 1 : 2;
                return;
            }
        }

        void EscolherPasta()
        {
            using (var d = new System.Windows.Forms.FolderBrowserDialog { Description = "Escolha onde instalar o Bad Wolf TV", SelectedPath = Path.GetDirectoryName(pasta) })
                if (d.ShowDialog() == System.Windows.Forms.DialogResult.OK)
                    // sempre numa pasta só dele: desinstalar apaga a pasta inteira
                    pasta = Path.GetFileName(d.SelectedPath.TrimEnd('\\')).Equals(Nome, StringComparison.OrdinalIgnoreCase) ? d.SelectedPath : Path.Combine(d.SelectedPath, Nome);
        }

        // ---------- app aberto ----------

        Process[] Abertos() => Process.GetProcessesByName(Nome).Where(p =>
        {
            try { return p.MainModule.FileName.StartsWith(pasta, StringComparison.OrdinalIgnoreCase); }
            catch (Exception) { return !Saiu(p); }
        }).ToArray();

        /// <summary>Um processo terminando ainda aparece na lista por um instante.</summary>
        static bool Saiu(Process p) { try { return p.HasExited; } catch (Exception) { return false; } }

        /// <summary>O app aberto prende os arquivos. No atualizador ele já está fechando sozinho: só espera um pouco.</summary>
        async Task<bool> FecharApp(bool direto)
        {
            if (Op.Demo) return true;
            if (direto)
            {
                tela.Andamento(1, "Atualizando", "Fechando o app", null);
                for (var i = 0; i < 40 && Abertos().Length > 0; i++) await Task.Delay(200);
            }
            else if (Abertos().Length > 0)
            {
                var r = await tela.Mostrar(new Pagina
                {
                    Passo = 1,
                    Titulo = "O app está aberto",
                    Texto = "Para instalar, o Bad Wolf TV precisa ser fechado. Se estiver assistindo algo, o vídeo vai parar.",
                    Botao = "Fechar e instalar",
                    Link = "Cancelar",
                });
                if (r.Acao != Acao.Botao) return false;
            }
            // são dois processos (o lançador e o app) e o Windows demora um pouco para soltar os dois
            for (var i = 0; i < 50 && Abertos().Length > 0; i++)
            {
                foreach (var p in Abertos()) try { p.Kill(); } catch (Exception e) { Registro.Escrever($"fechar {p.Id}: {e.Message}"); }
                await Task.Delay(200);
            }
            if (Abertos().Length > 0) throw new Aviso("Não deu para fechar o Bad Wolf TV. Feche o app e tente de novo.");
            return true;
        }

        void Abrir()
        {
            var exe = Path.Combine(pasta, Exe);
            if (!Op.Demo && !Op.Tem("naoabrir") && File.Exists(exe)) Process.Start(new ProcessStartInfo(exe) { UseShellExecute = true, WorkingDirectory = pasta });
        }

        // ---------- instalar ----------

        async Task Instalar()
        {
            var titulo = instalada == null ? "Instalando" : "Atualizando";
            if (Op.Demo) { await Arquivos.DemoAndamento(tela, 1, titulo, "Copiando os arquivos", 100); return; }
            tela.Trancada = true;
            try
            {
                tela.Andamento(1, titulo, "Preparando", null);
                var progresso = Path.Combine(Arquivos.Pasta, "progresso.txt");
                File.WriteAllText(progresso, "");
                var fim = Interno($"/MODO={modo} \"/PROGRESSO={progresso}\" \"/DIR={pasta}\"");
                while (await Task.WhenAny(fim, Task.Delay(100)) != fim)
                    if (int.TryParse(Ler(progresso), out var p)) tela.Andamento(1, titulo, p >= 100 ? "Criando os atalhos" : "Copiando os arquivos", p);
                if (await fim != 0) throw new Aviso($"O Windows não deixou terminar a instalação (código {await fim}). Reinicie o computador e tente de novo.");
            }
            finally { tela.Trancada = false; }
        }

        static string Ler(string arq)
        {
            try { using (var f = new FileStream(arq, FileMode.Open, FileAccess.Read, FileShare.ReadWrite | FileShare.Delete)) using (var r = new StreamReader(f)) return r.ReadToEnd().Trim(); }
            catch (IOException) { return ""; }
        }

        /// <summary>Roda o instalador interno escondido e devolve o código dele.</summary>
        static async Task<int> Interno(string mais)
        {
            var exe = Path.Combine(Arquivos.Pasta, "instalar-" + Guid.NewGuid().ToString("N").Substring(0, 8) + ".exe");
            try
            {
                await Task.Run(() =>
                {
                    using (var de = typeof(FluxoWindows).Assembly.GetManifestResourceStream("setup.exe") ?? throw new Aviso("Este instalador veio incompleto. Baixe de novo."))
                    using (var para = File.Create(exe)) de.CopyTo(para);
                });
                using (var p = Process.Start(new ProcessStartInfo(exe, "/VERYSILENT /SUPPRESSMSGBOXES /NORESTART /SP- " + mais) { UseShellExecute = false }))
                {
                    await Task.Run(() => p.WaitForExit());
                    Registro.Escrever("instalador interno: " + p.ExitCode);
                    return p.ExitCode;
                }
            }
            finally { try { File.Delete(exe); } catch (Exception) { } }
        }

        /// <summary>/VERYSILENT: sem janela nenhuma.</summary>
        public static Task<int> Calado() => Interno(Op.Valor("dir") == null ? "" : "\"/DIR=" + Op.Valor("dir") + "\"");
    }
}
#endif
