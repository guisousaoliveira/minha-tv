using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace BadWolf.Instalador
{
    /// <summary>O que uma tela mostra. Só preenche o que usar.</summary>
    public sealed class Pagina
    {
        public int Passo;                 // qual tracinho fica aceso
        public string Titulo = "";
        public string Texto;
        public string[] Itens;            // lista numerada
        public string Destaque;           // texto grande para copiar na TV (o IP)
        public string DestaqueNome;
        public string Campo;              // campo de digitar: o texto de ajuda dele
        public string[] Opcoes;           // lista para escolher uma
        public string Erro;               // aviso embaixo do texto
        public string Botao;
        public string Link, Link2;
    }

    public enum Acao { Botao, Link, Link2, Opcao }

    public sealed class Resposta
    {
        public Acao Acao;
        public int Indice;
        public string Texto = "";
    }

    /// <summary>A janela, vista por quem instala. Nos testes sem Windows é uma tela de texto.</summary>
    public interface ITela
    {
        Task<Resposta> Mostrar(Pagina p);
        /// <summary>Tela de andamento; porcentagem nula = não dá para saber quanto falta.</summary>
        void Andamento(int passo, string titulo, string detalhe, double? porcento);
        int Passos { set; }
    }

    /// <summary>Erro com uma frase pronta para a pessoa ler.</summary>
    public sealed class Aviso : Exception
    {
        public Aviso(string m) : base(m) { }
    }

    /// <summary>Opções da linha de comando (usadas pelo atualizador do app e pelos testes).</summary>
    public static class Op
    {
        static readonly Dictionary<string, string> Lista = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        public static bool Demo;
        public static void Ler(string[] args)
        {
            foreach (var a in args)
            {
                var t = a.TrimStart('/', '-');
                var i = t.IndexOf('=');
                Lista[i < 0 ? t : t.Substring(0, i)] = i < 0 ? "" : t.Substring(i + 1);
            }
        }
        public static bool Tem(string n) => Lista.ContainsKey(n);
        public static string Valor(string n) => Lista.TryGetValue(n, out var v) && v != "" ? v : null;
    }
}
