using System;
using System.Windows;
using System.Windows.Media;

namespace BadWolf.Instalador
{
    /// <summary>Riscos de luz girando para fora em volta do lobo. Desenhado na hora, sem vídeo dentro do instalador.</summary>
    sealed class Redemoinho : FrameworkElement
    {
        struct Risco { public double Angulo, Raio, Tamanho, Vel, Forca; public int Grossura; public bool Ciano; }

        const int Niveis = 32, Partes = 9;
        const double Dentro = 58, Fora = 430, Torcao = 0.62;

        readonly DrawingVisual fundo = new DrawingVisual(), luz = new DrawingVisual();
        readonly Random sorte = new Random(7);
        readonly Risco[] riscos = new Risco[120];
        readonly Pen[,] branco = new Pen[3, Niveis], ciano = new Pen[3, Niveis], brilho = new Pen[3, Niveis];
        readonly bool parado = !SystemParameters.ClientAreaAnimation && Op.Valor("fotos") == null; // quem desligou as animações do Windows vê parado
        readonly double intervalo = (RenderCapability.Tier >> 16) == 0 ? 40 : 15; // sem placa de vídeo: menos quadros
        TimeSpan ultimo;
        double ritmo = 1;

        /// <summary>1 = calmo; durante a instalação acelera.</summary>
        public double Ritmo = 1;

        public Redemoinho()
        {
            AddVisualChild(fundo);
            AddVisualChild(luz);
            IsHitTestVisible = false;
            double[] g = { 1.0, 1.7, 2.7 };
            for (var i = 0; i < 3; i++)
                for (var n = 0; n < Niveis; n++)
                {
                    var a = (byte)(255 * (n + 1) / Niveis);
                    branco[i, n] = Caneta(Color.FromArgb(a, 245, 245, 247), g[i]);
                    ciano[i, n] = Caneta(Color.FromArgb(a, 0, 229, 255), g[i]);
                    brilho[i, n] = Caneta(Color.FromArgb((byte)(a / 7), 255, 255, 255), g[i] * 4);
                }
            for (var i = 0; i < riscos.Length; i++) { riscos[i] = Novo(i); riscos[i].Raio = Dentro + sorte.NextDouble() * (Fora - Dentro); }
            Loaded += (s, e) => { DesenharFundo(); Quadro(0); if (!parado) CompositionTarget.Rendering += Passo; };
            Unloaded += (s, e) => CompositionTarget.Rendering -= Passo;
        }

        static Pen Caneta(Color c, double g)
        {
            var p = new Pen(new SolidColorBrush(c), g);
            p.Freeze();
            return p;
        }

        Risco Novo(int i) => new Risco
        {
            Angulo = sorte.NextDouble() * Math.PI * 2,
            Raio = Dentro + sorte.NextDouble() * 30,
            Tamanho = 0.10 + sorte.NextDouble() * 0.22,
            Vel = 0.16 + sorte.NextDouble() * 0.30,
            Forca = i % 16 == 5 ? 0.8 : Math.Pow(sorte.NextDouble(), 1.2) * 0.85 + 0.15,
            Grossura = sorte.Next(10) < 6 ? 0 : sorte.Next(10) < 7 ? 1 : 2,
            Ciano = i % 16 == 5,
        };

        protected override int VisualChildrenCount => 2;
        protected override Visual GetVisualChild(int i) => i == 0 ? fundo : luz;

        Point Meio => new Point(ActualWidth / 2, ActualHeight / 2);

        /// <summary>Todos seguem a mesma espiral: quanto mais longe, mais virado.</summary>
        static Point Na(Point m, double angulo, double raio)
        {
            var a = angulo + Math.Log(raio / Dentro) * Torcao;
            return new Point(m.X + Math.Cos(a) * raio, m.Y + Math.Sin(a) * raio);
        }

        void DesenharFundo()
        {
            using (var d = fundo.RenderOpen())
            {
                var m = Meio;
                var halo = new RadialGradientBrush();
                halo.GradientStops.Add(new GradientStop(Color.FromArgb(46, 255, 255, 255), 0));
                halo.GradientStops.Add(new GradientStop(Color.FromArgb(16, 255, 255, 255), 0.35));
                halo.GradientStops.Add(new GradientStop(Colors.Transparent, 1));
                d.DrawEllipse(halo, null, m, 230, 230);
                var linha = Caneta(Color.FromArgb(13, 255, 255, 255), 1);
                for (var i = 0; i < 80; i++)
                {
                    var g = new StreamGeometry();
                    using (var c = g.Open())
                    {
                        var a = i * Math.PI * 2 / 80;
                        c.BeginFigure(Na(m, a, 80 + i * 37 % 60), false, false);
                        for (double r = 150; r <= Fora; r += 40) c.LineTo(Na(m, a, r), true, true);
                    }
                    g.Freeze();
                    d.DrawGeometry(null, linha, g);
                }
            }
        }

        void Passo(object s, EventArgs e)
        {
            var agora = ((RenderingEventArgs)e).RenderingTime;
            var ms = (agora - ultimo).TotalMilliseconds;
            if (ms < intervalo) return;
            ultimo = agora;
            Quadro(Math.Min(ms, 60) / 1000);
        }

        void Quadro(double seg)
        {
            ritmo += (Ritmo - ritmo) * Math.Min(1, seg * 1.5);
            var m = Meio;
            using (var d = luz.RenderOpen())
                for (var i = 0; i < riscos.Length; i++)
                {
                    ref var r = ref riscos[i];
                    r.Raio *= Math.Exp(r.Vel * ritmo * seg);
                    r.Angulo += 0.05 * ritmo * seg;
                    var cauda = r.Raio * (1 - r.Tamanho);
                    if (cauda > Fora) { r = Novo(i); continue; }
                    // nasce apagado perto do lobo, brilha no meio e some na borda
                    var vida = Math.Min(1, (r.Raio - Dentro) / 70) * Math.Min(1, Math.Max(0, (Fora - cauda) / 160));
                    var canetas = r.Ciano ? ciano : branco;
                    var antes = Na(m, r.Angulo, Math.Max(Dentro, cauda));
                    for (var p = 1; p <= Partes; p++)
                    {
                        var ponto = Na(m, r.Angulo, Math.Max(Dentro, cauda + (r.Raio - cauda) * p / Partes));
                        var n = (int)(vida * r.Forca * p / Partes * Niveis) - 1;
                        if (n >= 0)
                        {
                            if (r.Forca > 0.55 && n > 8) d.DrawLine(brilho[r.Grossura, n], antes, ponto);
                            d.DrawLine(canetas[r.Grossura, n], antes, ponto);
                        }
                        antes = ponto;
                    }
                }
        }
    }
}
