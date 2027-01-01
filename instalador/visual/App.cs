using System;
using System.Collections.Concurrent;
using System.IO;
using System.Reflection;
using System.Runtime.CompilerServices;
using System.Threading.Tasks;
using System.Windows;

namespace BadWolf.Instalador
{
    static class App
    {
        [STAThread]
        static int Main(string[] args)
        {
            // as bibliotecas estão dentro deste .exe
            var prontas = new ConcurrentDictionary<string, Assembly>();
            AppDomain.CurrentDomain.AssemblyResolve += (s, e) => prontas.GetOrAdd(new AssemblyName(e.Name).Name, nome =>
            {
                using (var r = typeof(App).Assembly.GetManifestResourceStream("dll." + nome))
                {
                    if (r == null) return null;
                    var b = new MemoryStream();
                    r.CopyTo(b);
                    return Assembly.Load(b.ToArray());
                }
            });
            Op.Ler(args);
            // um arquivo com "Demo" no nome só mostra as telas, sem instalar nada
            Op.Demo = Op.Tem("demo") || Path.GetFileName(typeof(App).Assembly.Location).IndexOf("Demo", StringComparison.OrdinalIgnoreCase) >= 0;
#if WINDOWS
            if (Op.Tem("verysilent")) return FluxoWindows.Calado().GetAwaiter().GetResult();
#endif
            return Abrir();
        }

        [MethodImpl(MethodImplOptions.NoInlining)]
        static int Abrir()
        {
            var app = new Application { ShutdownMode = ShutdownMode.OnMainWindowClose };
            var j = new Janela("Instalar o Bad Wolf TV");
            app.DispatcherUnhandledException += (s, e) =>
            {
                Registro.Escrever("erro: " + e.Exception);
                MessageBox.Show("O instalador encontrou um erro e vai fechar.\n\n" + e.Exception.Message, "Bad Wolf TV", MessageBoxButton.OK, MessageBoxImage.Error);
                Environment.Exit(2);
            };
            j.Loaded += async (s, e) =>
            {
#if LG
                if (!await Componente.Conferir(j)) { j.Close(); return; }
#endif
                await Rodar(j);
                j.Close();
            };
            app.Run(j);
            return Environment.ExitCode;
        }

        [MethodImpl(MethodImplOptions.NoInlining)]      // no .NET antigo, nem chega a ser lido
        static Task Rodar(Janela j)
        {
#if WINDOWS
            return new FluxoWindows(j).Rodar();
#elif LG
            return new FluxoLg(j).Rodar();
#else
            var f = new FluxoSamsung(j);
            j.Fechando += f.Parar;
            return f.Rodar();
#endif
        }
    }
}
