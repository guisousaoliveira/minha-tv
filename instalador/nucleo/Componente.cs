using System;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Threading.Tasks;
using Microsoft.Win32;

namespace BadWolf.Instalador
{
    /// <summary>
    /// A conexão com a TV LG (SSH.NET) precisa do .NET Framework 4.6.2, que já vem no Windows 10 e 11. Em PC mais antigo
    /// quebrava no meio ("Method not found: System.Array.Empty"). Aqui ele confere antes e instala o 4.8 da Microsoft.
    /// Este arquivo (e o que ele chama) roda no .NET antigo: nada de método novo, nem chamada `params` sem argumento
    /// (o compilador troca por Array.Empty). Quem confere é o teste/net45.
    /// </summary>
    public static class Componente
    {
        const int Net462 = 394802;
        const string Url = "https://download.microsoft.com/download/f/3/a/f3a6af84-da23-40a5-8d1c-49cc10c8e76f/NDP48-x86-x64-AllOS-ENU.exe";
        const string Sha = "0a3a390c47e639d0f7fc65b21195fee6b7f65b066f80f70c60fab191d14b7e40";

        /// <summary>Verdadeiro quando dá para seguir; falso quando o instalador vai fechar (reabre sozinho ou depois de reiniciar).</summary>
        public static async Task<bool> Conferir(ITela tela)
        {
            var tem = Versao();
            if (tem >= Net462) return true;
            Registro.Escrever("net antigo: " + tem);
            string erro = null;
            while (true)
            {
                await tela.Mostrar(new Pagina
                {
                    Titulo = "Falta uma peça do Windows",
                    Texto = "Este computador tem uma versão antiga do .NET, da Microsoft, que o instalador usa. Ele baixa e instala para você: são 116 MB e leva alguns minutos.\n\nQuando o Windows pedir permissão, clique em Sim.",
                    Erro = erro,
                    Botao = "Instalar e continuar",
                });
                try
                {
                    var arquivo = Path.Combine(Arquivos.Pasta, "dotnet48.exe");
                    await Arquivos.Baixar(tela, 0, "Baixando o .NET da Microsoft", Url, arquivo, Sha);
                    tela.Andamento(0, "Instalando o .NET", "Leva alguns minutos. Não desligue o computador", null);
                    var codigo = await Instalar(arquivo);
                    Registro.Escrever("net instalado: " + codigo);
                    if (codigo == 0) { Abrir(Eu, null); return false; }
                    if (codigo == 3010 || codigo == 1641) { await Reiniciar(tela); return false; }
                    erro = codigo == 1602 || codigo == 1223 ? "A instalação foi cancelada. Para continuar, clique em Sim quando o Windows perguntar."
                        : "O Windows não deixou instalar (código " + codigo + "). Abra o Windows Update, instale as atualizações e tente de novo.";
                }
                catch (Aviso e) { erro = e.Message; }
            }
        }

        static string Eu { get { return Process.GetCurrentProcess().MainModule.FileName; } }

        static int Versao()
        {
            int n;
            if (int.TryParse(Op.Valor("net"), out n)) return n;      // só para os testes
            using (var k = Registry.LocalMachine.OpenSubKey(@"SOFTWARE\Microsoft\NET Framework Setup\NDP\v4\Full"))
                return k == null ? 0 : k.GetValue("Release") as int? ?? 0;
        }

        static Task<int> Instalar(string arquivo)
        {
            return Task.Run(() =>
            {
                try
                {
                    using (var p = Process.Start(new ProcessStartInfo(arquivo, "/passive /norestart") { UseShellExecute = true, Verb = "runas" }))
                    {
                        p.WaitForExit();
                        return p.ExitCode;
                    }
                }
                catch (Win32Exception e) { return e.NativeErrorCode; }   // 1223: a pessoa disse Não
            });
        }

        static async Task Reiniciar(ITela tela)
        {
            // ao ligar de novo, o Windows abre este instalador uma vez
            using (var k = Registry.CurrentUser.CreateSubKey(@"Software\Microsoft\Windows\CurrentVersion\RunOnce"))
                k.SetValue("BadWolfTV-Instalador", "\"" + Eu + "\"");
            var r = await tela.Mostrar(new Pagina
            {
                Titulo = "Reinicie o computador",
                Texto = "O .NET foi instalado e só falta reiniciar. Salve o que estiver aberto antes.\n\nQuando o computador ligar, este instalador abre de novo sozinho.",
                Botao = "Reiniciar agora",
                Link = "Reinicio depois",
            });
            if (r.Acao == Acao.Botao) Abrir("shutdown", "/r /t 3");
        }

        static void Abrir(string programa, string opcoes)
        {
            Process.Start(new ProcessStartInfo(programa, opcoes ?? "") { UseShellExecute = false, CreateNoWindow = true });
        }
    }
}
