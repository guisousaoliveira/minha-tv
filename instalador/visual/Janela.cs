using System;
using System.ComponentModel;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using System.Windows.Threading;

namespace BadWolf.Instalador
{
    /// <summary>A janela: redemoinho com o lobo à esquerda e o passo atual à direita.</summary>
    sealed class Janela : Window, ITela
    {
        const double Largura = 900, Altura = 520, ColunaX = 536, ColunaL = 324;

        static readonly Brush Branco = Cor("#F5F5F7"), Cinza = Cor("#B5B5BA"), Apagado = Cor("#77777D"), Escuro = Cor("#0B0B0E"),
            Trilha = Cor("#2A2A2E"), Fraco = Cor("#3A3A3F"), Vermelho = Cor("#FF6961"), Caixa = Cor("#141418");
        static readonly FontFamily Letra = new FontFamily("Segoe UI Variable Text, Segoe UI"), LetraTitulo = new FontFamily("Segoe UI Variable Display, Segoe UI");

        readonly Redemoinho redemoinho = new Redemoinho { Width = Largura, Height = 1000 };
        readonly StackPanel coluna = new StackPanel { Width = ColunaL, VerticalAlignment = VerticalAlignment.Center };
        readonly StackPanel passos = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(1, 0, 0, 14) };
        readonly StackPanel conteudo = new StackPanel();
        TaskCompletionSource<Resposta> espera;
        Func<string> lerCampo = () => "";
        Action<double?> encher;
        TextBlock detalheAtual, porcentoAtual;
        string andamentoTitulo;
        int totalPassos = 3, fotos;
        bool trancada;

        public event Action Fechando;

        public Janela(string titulo)
        {
            Title = titulo;
            Width = Largura; Height = Altura;
            WindowStyle = WindowStyle.None;
            ResizeMode = ResizeMode.CanMinimize;
            WindowStartupLocation = WindowStartupLocation.CenterScreen;
            Background = Brushes.Black;
            FontFamily = Letra;
            UseLayoutRounding = true;
            TextOptions.SetTextFormattingMode(this, TextFormattingMode.Ideal);
            Icon = Figura("icone.ico");

            var tudo = new Canvas { ClipToBounds = true, Width = Largura, Height = Altura, Background = Brushes.Black };
            Por(tudo, redemoinho, 270 - Largura / 2, Altura / 2 - 500);
            // o lado do texto escurece aos poucos, para os riscos nunca atrapalharem a leitura
            var sombra = new LinearGradientBrush { StartPoint = new Point(0, 0), EndPoint = new Point(1, 0) };
            sombra.GradientStops.Add(new GradientStop(Color.FromArgb(0, 0, 0, 0), 0));
            sombra.GradientStops.Add(new GradientStop(Color.FromArgb(225, 0, 0, 0), 0.38));
            sombra.GradientStops.Add(new GradientStop(Color.FromArgb(240, 0, 0, 0), 1));
            Por(tudo, new Rectangle { Width = Largura - 400, Height = Altura, Fill = sombra, IsHitTestVisible = false }, 400, 0);
            var lobo = new Image { Source = Figura("lobo.png"), Width = 92, Height = 92 * 552.0 / 532, IsHitTestVisible = false };
            RenderOptions.SetBitmapScalingMode(lobo, BitmapScalingMode.HighQuality);
            Por(tudo, lobo, 270 - 46, Altura / 2 - 48);

            var lado = new Grid { Width = ColunaL, Height = Altura };
            coluna.Children.Add(passos);
            coluna.Children.Add(conteudo);
            lado.Children.Add(coluna);
            Por(tudo, lado, ColunaX, 0);

            Por(tudo, BotaoDeJanela("M0,5 L10,5", "Minimizar", () => WindowState = WindowState.Minimized), Largura - 88, 8);
            Por(tudo, BotaoDeJanela("M0,0 L10,10 M10,0 L0,10", "Fechar", Close), Largura - 48, 8);
            if (Op.Demo) Por(tudo, Texto("DEMONSTRAÇÃO", 10.5, Apagado, FontWeights.SemiBold), 20, 18);
            Content = tudo;

            MouseLeftButtonDown += (s, e) => { if (e.ButtonState == MouseButtonState.Pressed) DragMove(); };
            if (Op.Valor("filme") != null) Loaded += (s, e) => Filmar(Op.Valor("filme"));
            SourceInitialized += (s, e) =>
            {
                var redondo = 2; // cantos arredondados do Windows 11; no 10 não faz nada
                try { DwmSetWindowAttribute(new WindowInteropHelper(this).Handle, 33, ref redondo, 4); } catch (Exception) { }
            };
        }

        [DllImport("dwmapi.dll")] static extern int DwmSetWindowAttribute(IntPtr h, int a, ref int v, int t);

        protected override void OnClosing(CancelEventArgs e)
        {
            if (trancada) e.Cancel = true;
            else Fechando?.Invoke();
            base.OnClosing(e);
        }

        // ---------- ITela ----------

        public int Passos { set => totalPassos = value; }
        public bool Trancada { set => Dispatcher.Invoke(() => { trancada = value; }); }

        public Task<Resposta> Mostrar(Pagina p) => Dispatcher.Invoke(() =>
        {
            andamentoTitulo = null;
            redemoinho.Ritmo = 1;
            espera = new TaskCompletionSource<Resposta>();
            Trocar(p.Passo, () => Montar(p));
            Robo(p);
            return espera.Task;
        });

        public void Andamento(int passo, string titulo, string detalhe, double? porcento) => Dispatcher.BeginInvoke(DispatcherPriority.Normal, new Action(() =>
        {
            if (andamentoTitulo != titulo)
            {
                andamentoTitulo = titulo;
                redemoinho.Ritmo = 2.4;
                Trocar(passo, () => MontarAndamento(titulo));
                if (Op.Valor("fotos") != null) _ = Task.Delay(1300).ContinueWith(t => Dispatcher.Invoke(Fotografar));
            }
            detalheAtual.Text = detalhe;
            porcentoAtual.Text = porcento == null ? "" : Math.Round(porcento.Value) + "%";
            encher(porcento);
        }));

        void Responder(Acao a, int i = 0)
        {
            var e = espera;
            espera = null;
            e?.TrySetResult(new Resposta { Acao = a, Indice = i, Texto = lerCampo() });
        }

        // ---------- montar cada tela ----------

        void Trocar(int passo, Action montar)
        {
            passos.Children.Clear();
            for (var i = 0; i < totalPassos; i++)
                passos.Children.Add(new Rectangle { Width = i == passo ? 18 : 4, Height = 4, RadiusX = 2, RadiusY = 2, Fill = i == passo ? Branco : Fraco, Margin = new Thickness(0, 0, 5, 0) });
            conteudo.Children.Clear();
            lerCampo = () => "";
            montar();
            conteudo.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(420)) { BeginTime = TimeSpan.FromMilliseconds(60) });
        }

        void Montar(Pagina p)
        {
            conteudo.Children.Add(Titulo(p.Titulo));
            if (p.Texto != null) conteudo.Children.Add(Texto(p.Texto, 14, Cinza, null, new Thickness(0, 10, 0, 0)));
            if (p.Itens != null)
                for (var i = 0; i < p.Itens.Length; i++)
                {
                    var linha = new DockPanel { Margin = new Thickness(0, i == 0 ? 12 : 9, 0, 0) };
                    var n = Texto((i + 1).ToString(), 13, Branco, FontWeights.SemiBold);
                    n.Width = 20;
                    DockPanel.SetDock(n, Dock.Left);
                    linha.Children.Add(n);
                    linha.Children.Add(Texto(p.Itens[i], 13, Cinza));
                    conteudo.Children.Add(linha);
                }
            if (p.Destaque != null)
            {
                var d = new StackPanel();
                d.Children.Add(Texto(p.DestaqueNome, 11.5, Apagado, FontWeights.SemiBold));
                d.Children.Add(new TextBlock { Text = p.Destaque, FontSize = 25, FontWeight = FontWeights.SemiBold, Foreground = Branco, FontFamily = LetraTitulo });
                conteudo.Children.Add(new Border { Background = Caixa, CornerRadius = new CornerRadius(8), Padding = new Thickness(14, 9, 14, 10), Margin = new Thickness(0, 14, 0, 0), Child = d });
            }
            if (p.Erro != null) conteudo.Children.Add(Texto(p.Erro, 13, Vermelho, null, new Thickness(0, 10, 0, 0)));
            TextBox campo = null;
            if (p.Campo != null)
            {
                campo = new TextBox { Background = Brushes.Transparent, BorderThickness = new Thickness(0), Foreground = Branco, CaretBrush = Branco, FontSize = 15, VerticalAlignment = VerticalAlignment.Center };
                AutomationProperties.SetName(campo, p.Campo);
                var ajuda = Texto(p.Campo, 15, Apagado);
                ajuda.IsHitTestVisible = false;
                ajuda.VerticalAlignment = VerticalAlignment.Center;
                ajuda.Margin = new Thickness(2, 0, 0, 0);
                campo.TextChanged += (s, e) => ajuda.Visibility = campo.Text == "" ? Visibility.Visible : Visibility.Hidden;
                var g = new Grid { Height = 40 };
                g.Children.Add(ajuda);
                g.Children.Add(campo);
                conteudo.Children.Add(new Border { Background = Caixa, BorderBrush = Fraco, BorderThickness = new Thickness(1), CornerRadius = new CornerRadius(6), Padding = new Thickness(12, 0, 12, 0), Margin = new Thickness(0, 16, 0, 0), Child = g });
                lerCampo = () => campo.Text;
            }
            if (p.Opcoes != null)
            {
                var lista = new StackPanel();
                for (var i = 0; i < p.Opcoes.Length; i++)
                {
                    var n = i;
                    var b = Botao(p.Opcoes[i], false, () => Responder(Acao.Opcao, n));
                    b.Margin = new Thickness(0, 8, 0, 0);
                    lista.Children.Add(b);
                }
                conteudo.Children.Add(new ScrollViewer { Content = lista, MaxHeight = 210, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Margin = new Thickness(0, 8, 0, 0) });
            }
            if (p.Botao != null)
            {
                var b = Botao(p.Botao, true, () => Responder(Acao.Botao));
                b.IsDefault = true;
                b.Margin = new Thickness(0, campo != null ? 10 : 22, 0, 0);
                conteudo.Children.Add(b);
                if (campo == null) b.Loaded += (s, e) => b.Focus();
            }
            if (campo != null) campo.Loaded += (s, e) => campo.Focus();
            if (p.Link != null || p.Link2 != null)
            {
                var l = new StackPanel { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Center, Margin = new Thickness(0, 14, 0, 0) };
                if (p.Link != null) l.Children.Add(Link(p.Link, () => Responder(Acao.Link)));
                if (p.Link2 != null) l.Children.Add(Link(p.Link2, () => Responder(Acao.Link2)));
                conteudo.Children.Add(l);
            }
        }

        void MontarAndamento(string titulo)
        {
            conteudo.Children.Add(Titulo(titulo));
            var linha = new DockPanel { Margin = new Thickness(0, 12, 0, 10) };
            porcentoAtual = Texto("", 13, Cinza);
            DockPanel.SetDock(porcentoAtual, Dock.Right);
            detalheAtual = Texto("", 13, Cinza);
            linha.Children.Add(porcentoAtual);
            linha.Children.Add(detalheAtual);
            conteudo.Children.Add(linha);

            var trilha = new Canvas { Width = ColunaL, Height = 4, ClipToBounds = true, Background = Trilha, Clip = new RectangleGeometry(new Rect(0, 0, ColunaL, 4), 2, 2) };
            var cheio = new Rectangle { Width = 0, Height = 4, Fill = Branco, RadiusX = 2, RadiusY = 2 };
            trilha.Children.Add(cheio);
            conteudo.Children.Add(trilha);
            var correndo = false;
            encher = p =>
            {
                if (p == null)
                {
                    if (correndo) return;
                    correndo = true;
                    cheio.BeginAnimation(WidthProperty, null);
                    cheio.Width = 90;
                    cheio.BeginAnimation(Canvas.LeftProperty, new DoubleAnimation(-90, ColunaL, TimeSpan.FromSeconds(1.5)) { RepeatBehavior = RepeatBehavior.Forever, EasingFunction = new SineEase { EasingMode = EasingMode.EaseInOut } });
                    return;
                }
                if (correndo) { correndo = false; cheio.BeginAnimation(Canvas.LeftProperty, null); Canvas.SetLeft(cheio, 0); cheio.Width = 0; }
                cheio.BeginAnimation(WidthProperty, new DoubleAnimation(ColunaL * Math.Max(0, Math.Min(100, p.Value)) / 100, TimeSpan.FromMilliseconds(160)));
            };
        }

        // ---------- peças ----------

        static Brush Cor(string h) { var b = new SolidColorBrush((Color)ColorConverter.ConvertFromString(h)); b.Freeze(); return b; }

        static void Por(Canvas c, UIElement e, double x, double y) { Canvas.SetLeft(e, x); Canvas.SetTop(e, y); c.Children.Add(e); }

        static BitmapFrame Figura(string nome) => BitmapFrame.Create(typeof(Janela).Assembly.GetManifestResourceStream(nome), BitmapCreateOptions.None, BitmapCacheOption.OnLoad);

        static TextBlock Titulo(string t) => new TextBlock { Text = t, FontSize = 32, FontWeight = FontWeights.Bold, Foreground = Branco, FontFamily = LetraTitulo, TextWrapping = TextWrapping.Wrap, LineHeight = 38 };

        static TextBlock Texto(string t, double tamanho, Brush cor, FontWeight? peso = null, Thickness margem = default(Thickness)) =>
            new TextBlock { Text = t, FontSize = tamanho, Foreground = cor, FontWeight = peso ?? FontWeights.Normal, TextWrapping = TextWrapping.Wrap, LineHeight = Math.Round(tamanho * 1.5), Margin = margem };

        // desenho dos botões (o do Windows é cinza com borda)
        static readonly ControlTemplate Molde = (ControlTemplate)XamlReader.Parse(
            "<ControlTemplate TargetType='Button' xmlns='http://schemas.microsoft.com/winfx/2006/xaml/presentation' xmlns:x='http://schemas.microsoft.com/winfx/2006/xaml'>" +
            "<Border x:Name='f' Background='{TemplateBinding Background}' CornerRadius='6' Padding='{TemplateBinding Padding}' >" +
            "<ContentPresenter HorizontalAlignment='{TemplateBinding HorizontalContentAlignment}' VerticalAlignment='Center'/></Border>" +
            "<ControlTemplate.Triggers><Trigger Property='IsMouseOver' Value='True'><Setter TargetName='f' Property='Opacity' Value='0.82'/></Trigger>" +
            "<Trigger Property='IsPressed' Value='True'><Setter TargetName='f' Property='Opacity' Value='0.6'/></Trigger></ControlTemplate.Triggers></ControlTemplate>");

        static Button Botao(string t, bool principal, Action clique)
        {
            var b = new Button
            {
                Template = Molde, Background = principal ? Branco : Caixa, Foreground = principal ? Escuro : Branco, Height = 42, Padding = new Thickness(14, 0, 14, 0),
                HorizontalContentAlignment = principal ? HorizontalAlignment.Center : HorizontalAlignment.Left, Cursor = Cursors.Hand,
                Content = new TextBlock { Text = t, FontSize = 14, FontWeight = FontWeights.SemiBold, TextTrimming = TextTrimming.CharacterEllipsis },
            };
            AutomationProperties.SetName(b, t);
            b.Click += (s, e) => clique();
            return b;
        }

        static Button Link(string t, Action clique)
        {
            var b = Botao(t, false, clique);
            b.Background = Brushes.Transparent;
            b.Foreground = Cinza;
            b.Height = 30;
            ((TextBlock)b.Content).FontSize = 13;
            ((TextBlock)b.Content).FontWeight = FontWeights.Normal;
            return b;
        }

        static Button BotaoDeJanela(string desenho, string nome, Action clique)
        {
            var b = Botao("", false, clique);
            b.Background = Brushes.Transparent;
            b.Width = 40; b.Height = 34; b.Padding = new Thickness(0);
            b.HorizontalContentAlignment = HorizontalAlignment.Center;
            b.IsTabStop = false;
            b.Content = new System.Windows.Shapes.Path { Data = Geometry.Parse(desenho), Stroke = Cinza, StrokeThickness = 1.2, Width = 11, Height = 11 };
            AutomationProperties.SetName(b, nome);
            return b;
        }

        // ---------- teste automático: /robo aperta os botões, /fotos=pasta guarda cada tela ----------

        async void Robo(Pagina p)
        {
            Registro.Escrever($"tela: {p.Titulo}" + (p.Erro == null ? "" : " [" + p.Erro + "]"));
            if (Op.Valor("fotos") == null && !Op.Tem("robo")) return;
            await Task.Delay(900);
            Fotografar();
            if (!Op.Tem("robo")) return;
            if (++telas > int.Parse(Op.Valor("paradas") ?? "12")) { Environment.ExitCode = 3; trancada = false; Close(); return; }
            if (p.Campo != null) lerCampo = () => Op.Valor("responder") ?? "";
            Responder(p.Botao == null ? Acao.Opcao : Acao.Botao);
        }
        int telas;

        /// <summary>/filme=pasta: a janela quadro a quadro, com a hora no nome, para montar um vídeo.</summary>
        void Filmar(string pasta)
        {
            Directory.CreateDirectory(pasta);
            var relogio = System.Diagnostics.Stopwatch.StartNew();
            var t = new System.Windows.Threading.DispatcherTimer(System.Windows.Threading.DispatcherPriority.Render) { Interval = TimeSpan.FromMilliseconds(33) };
            t.Tick += (s, e) =>
            {
                var foto = new RenderTargetBitmap((int)Largura, (int)Altura, 96, 96, PixelFormats.Pbgra32);
                foto.Render((Visual)Content);
                var j = new JpegBitmapEncoder { QualityLevel = 92 };
                j.Frames.Add(BitmapFrame.Create(foto));
                using (var f = File.Create(System.IO.Path.Combine(pasta, $"{relogio.ElapsedMilliseconds:000000}.jpg"))) j.Save(f);
            };
            t.Start();
        }

        void Fotografar()
        {
            var pasta = Op.Valor("fotos");
            if (pasta == null) return;
            Directory.CreateDirectory(pasta);
            var foto = new RenderTargetBitmap((int)Largura * 2, (int)Altura * 2, 192, 192, PixelFormats.Pbgra32);
            foto.Render((Visual)Content);
            var png = new PngBitmapEncoder();
            png.Frames.Add(BitmapFrame.Create(foto));
            using (var f = File.Create(System.IO.Path.Combine(pasta, $"{++fotos:00}.png"))) png.Save(f);
        }
    }
}
