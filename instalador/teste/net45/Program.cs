using System;
using System.IO;
using System.Linq;
using System.Reflection;
using Mono.Cecil;

// Tudo que os instaladores chamam tem que existir no .NET 4.5. Só o FluxoLg fica de fora: ele roda depois do Componente.
var pasta = typeof(Program).Assembly.GetCustomAttributes<AssemblyMetadataAttribute>().First(a => a.Key == "net45").Value!;
var ruins = 0;
foreach (var exe in args)
{
    var busca = new DefaultAssemblyResolver();
    foreach (var d in busca.GetSearchDirectories()) busca.RemoveSearchDirectory(d);
    busca.AddSearchDirectory(pasta);
    var m = ModuleDefinition.ReadModule(exe, new ReaderParameters { AssemblyResolver = busca });
    if (m.GetType("BadWolf.Instalador.FluxoLg") != null && m.GetType("BadWolf.Instalador.Componente") == null) throw new Exception("sem a checagem do .NET: " + exe);
    var metodos = 0;
    foreach (var t in m.GetTypes())
    {
        var fora = t; while (fora.DeclaringType != null) fora = fora.DeclaringType;
        if (fora.Name == "FluxoLg") continue;
        foreach (var x in t.Methods.Where(x => x.HasBody))
        {
            metodos++;
            foreach (var i in x.Body.Instructions)
            {
                bool falta;
                try
                {
                    falta = i.Operand switch
                    {
                        MethodReference r when r.DeclaringType is not ArrayType => r.Resolve() == null,
                        FieldReference r => r.Resolve() == null,
                        TypeReference r when r is not GenericParameter => r.Resolve() == null && r.GetElementType() is not GenericParameter,
                        _ => false,
                    };
                }
                catch (AssemblyResolutionException) { falta = true; }
                if (!falta) continue;
                ruins++;
                Console.WriteLine($"  não existe no .NET 4.5: {i.Operand}  (em {t.Name}.{x.Name})");
            }
        }
    }
    Console.WriteLine($"{Path.GetFileName(exe)}: {metodos} métodos conferidos");
}
Console.WriteLine(ruins == 0 ? "Tudo certo." : $"{ruins} problema(s).");
return ruins == 0 ? 0 : 1;
