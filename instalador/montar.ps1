# Monta os instaladores no Windows. Uso: montar.ps1 -Versao 1.0.200 [-Setup caminho\instalador-interno.exe]
param([string]$Versao = '1.0.0', [string]$Setup = '')
$ErrorActionPreference = 'Stop'
$proj = Join-Path $PSScriptRoot 'Instalador.csproj'
$alvos = if ($Setup) { @('Windows') } else { @('Samsung', 'LG') }
foreach ($a in $alvos) {
  $mais = if ($Setup) { "-p:Setup=$((Resolve-Path $Setup).Path)" } else { '-p:Setup=' }
  dotnet build $proj -c Release -nologo -v q "-p:Alvo=$a" "-p:Version=$Versao" $mais
  if ($LASTEXITCODE -ne 0) { throw "não montou: $a" }
}
