using System;
using System.Threading.Tasks;
using BadWolf.Instalador;

/// <summary>Aperta sempre o botão principal. /responder=texto preenche os campos; /paradas=N desiste depois de N telas.</summary>
sealed class TelaDeTexto : ITela
{
    int telas; string ultimo;
    public int Passos { set { } }
    public void Andamento(int passo, string titulo, string detalhe, double? p)
    {
        var t = titulo + " / " + detalhe.Split(new[] { " de " }, StringSplitOptions.None)[^1];
        if (t != ultimo) Console.WriteLine("... " + (ultimo = t));
    }
    public Task<Resposta> Mostrar(Pagina p)
    {
        Console.WriteLine($"[{p.Passo}] {p.Titulo} | {p.Texto} {(p.Erro == null ? "" : "| ERRO: " + p.Erro)} {(p.Destaque == null ? "" : "| " + p.Destaque)} -> {p.Botao}");
        if (++telas >= int.Parse(Op.Valor("paradas") ?? "8")) { Console.WriteLine("PAROU"); Environment.Exit(3); }
        return Task.FromResult(new Resposta { Acao = p.Botao == null ? Acao.Opcao : Acao.Botao, Texto = p.Campo == null ? "" : Op.Valor("responder") ?? "" });
    }
}

static class Programa
{
    static async Task Main(string[] a)
    {
        Op.Ler(a); Op.Demo = Op.Tem("demo");
        if (Op.Tem("lg")) await new FluxoLg(new TelaDeTexto()).Rodar(); else await new FluxoSamsung(new TelaDeTexto()).Rodar();
        Console.WriteLine("FIM");
    }
}
