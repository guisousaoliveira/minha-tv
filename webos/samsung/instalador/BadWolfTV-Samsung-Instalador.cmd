<# :
@echo off
chcp 65001 >nul
title Bad Wolf TV - instalador para TV Samsung
set "BW_ARQ=%~f0"
powershell -NoProfile -ExecutionPolicy Bypass -Command "iex ([IO.File]::ReadAllText($env:BW_ARQ, [Text.Encoding]::UTF8))"
exit /b %errorlevel%
#>
# Instala o Bad Wolf TV numa TV Samsung (2018 ou mais nova) pelo computador, com dois cliques.
# Quem conversa com a TV é o Apps2Samsung (programa livre, GPL-3.0): github.com/Apps2Samsung/Apps2Samsung
# Aqui só baixamos a versão testada dele, achamos a TV e explicamos em português o que falta.
# BW_TESTE=1: usado no GitHub, confere tudo o que dá sem uma TV (download, busca e assinatura do app).

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Console]::OutputEncoding = New-Object Text.UTF8Encoding $false
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$Versao = '3.3.1'
$Zip = "https://github.com/Apps2Samsung/Apps2Samsung/releases/download/v$Versao/Apps2Samsung.Cli-v$Versao-win-x64.zip"
$ZipSha = '286fc1fcd3c82a3f39a0cff90c5699818300add981bbc44b77e2d1a04289b351'
$AppUrl = 'https://github.com/guisousaoliveira/minha-tv/releases/latest/download/BadWolfTV-Samsung.wgt'
$Pasta = Join-Path $env:LOCALAPPDATA 'BadWolfTV-Samsung'
$Teste = $env:BW_TESTE -eq '1'

function Titulo($t) { Write-Host ''; Write-Host "  $t" -ForegroundColor White }
function Linha($t) { Write-Host "  $t" -ForegroundColor Gray }
function Certo($t) { Write-Host "  $t" -ForegroundColor Green }
function Aviso($t) { Write-Host "  $t" -ForegroundColor Yellow }
function Pergunta($t) { Write-Host ''; Write-Host "  $t " -ForegroundColor White -NoNewline; return (Read-Host).Trim() }

# Roda a ferramenta e devolve a resposta dela (JSON) já lida.
function Ferramenta([string[]]$a) {
  $ErrorActionPreference = 'Continue'
  $txt = (& $script:Cli @a --json 2>$null) -join "`n"
  $script:Codigo = $LASTEXITCODE
  try { return ($txt | ConvertFrom-Json) } catch { return $null }
}

function Preparar {
  New-Item -ItemType Directory -Force -Path $Pasta | Out-Null
  $dir = Join-Path $Pasta "ferramenta-$Versao"
  $achar = { Get-ChildItem $dir -Recurse -Filter 'apps2samsung-cli.exe' -ErrorAction SilentlyContinue | Select-Object -First 1 }
  $exe = & $achar
  if (-not $exe) {
    Linha 'Baixando a ferramenta de instalação (só na primeira vez, 34 MB)...'
    $z = Join-Path $Pasta 'ferramenta.zip'
    (New-Object Net.WebClient).DownloadFile($Zip, $z)
    if ((Get-FileHash $z -Algorithm SHA256).Hash -ne $ZipSha) { Remove-Item $z; throw 'O arquivo baixado não confere. Tente de novo.' }
    Expand-Archive $z $dir -Force
    Remove-Item $z
    $exe = & $achar
    if (-not $exe) { throw 'A ferramenta não veio no pacote baixado.' }
  }
  $script:Cli = $exe.FullName
  # o app: o que estiver ao lado deste arquivo ou, normalmente, a versão mais nova publicada
  $script:App = Join-Path (Split-Path $env:BW_ARQ) 'BadWolfTV-Samsung.wgt'
  if (-not (Test-Path $script:App)) {
    Linha 'Baixando o Bad Wolf TV mais novo...'
    $script:App = Join-Path $Pasta 'BadWolfTV-Samsung.wgt'
    (New-Object Net.WebClient).DownloadFile($AppUrl, $script:App)
  }
}

function Passos($ip) {
  Titulo 'Faça isto na TV (só na primeira vez):'
  Linha '1. Aperte Início (Home) no controle e entre em Apps.'
  Linha '2. Digite 1 2 3 4 5. Sem números no controle? Aperte o botão 123.'
  Linha '   Não abriu nada? Entre em Configurações dos Apps e digite lá.'
  Linha '3. Na janela que abrir, ligue o Developer mode (On).'
  Write-Host '  4. Em "Host PC IP", digite: ' -ForegroundColor Gray -NoNewline
  Write-Host $ip -ForegroundColor Cyan
  Linha '5. Aperte OK e reinicie a TV: segure o botão de desligar até aparecer a marca Samsung.'
}

# Fica nesta tela até ter uma TV pronta; devolve a TV.
function EscolherTv {
  while ($true) {
    Titulo 'Procurando TVs Samsung na sua rede...'
    $r = Ferramenta @('scan')
    $tvs = @(); if ($r) { $tvs = @($r.tvs | Where-Object { $_ }) }
    if ($tvs.Count -eq 0) {
      Aviso 'Nenhuma TV Samsung encontrada.'
      Linha 'Confira se a TV está ligada e na mesma internet (Wi-Fi ou cabo) deste computador.'
      if ($r -and $r.blockedByOs) { Linha 'O Windows bloqueou a busca: libere este programa no aviso do firewall.' }
      $ip = Pergunta 'Aperte Enter para procurar de novo, ou digite o IP da TV:'
      if (-not $ip) { continue }
      $r = Ferramenta @('tv', $ip)
      if (-not $r -or -not $r.ok) { Aviso "Nenhuma TV Samsung respondeu em $ip."; continue }
      $tvs = @($r.tv)
    }
    $tv = $tvs[0]
    if ($tvs.Count -gt 1) {
      Titulo 'Em qual TV?'
      for ($i = 0; $i -lt $tvs.Count; $i++) { Linha ("{0}. {1} {2} ({3})" -f ($i + 1), $tvs[$i].name, $tvs[$i].model, $tvs[$i].ip) }
      $n = 0
      while ($n -lt 1 -or $n -gt $tvs.Count) { [void][int]::TryParse((Pergunta 'Digite o número:'), [ref]$n) }
      $tv = $tvs[$n - 1]
    }
    Certo ("TV: {0} {1} ({2})" -f $tv.name, $tv.model, $tv.ip)
    if ($tv.ready) { return $tv }
    switch ($tv.problem) {
      'DeveloperModeOff' { Aviso 'Falta liberar a TV para receber o app.'; Passos $r.localIp }
      'IpMismatch' { Aviso "A TV está liberada para outro computador ($($tv.developerIp))."; Passos $r.localIp }
      'IpReversed' { Aviso 'O IP foi digitado de trás para a frente na TV.'; Passos $r.localIp }
      default { Aviso 'A TV já está liberada, mas precisa reiniciar.'; Linha 'Segure o botão de desligar até aparecer a marca Samsung, ou tire da tomada por 1 minuto.' }
    }
    [void](Pergunta 'Quando a TV ligar de novo, aperte Enter:')
  }
}

function Instalar($tv) {
  Titulo 'Instalando...'
  Linha 'Na primeira vez abre uma página da Samsung no navegador: entre com a sua conta Samsung'
  Linha '(ou crie uma, é grátis). É ela que autoriza a instalação na sua TV.'
  $base = @('install', $script:App, '--tv', $tv.ip, '--launch', '--yes')
  $r = Ferramenta $base
  if ($r -and $r.ok) { return $true }
  $erro = 'sem resposta da ferramenta'; if ($r -and $r.error) { $erro = $r.error }
  Aviso 'Não deu para instalar.'
  Linha "Detalhe: $erro"
  if ($erro -match 'uninstall|remove|certificate') {
    Linha 'Se o Bad Wolf TV já estava na TV, dá para apagar a versão antiga e pôr a nova.'
    Linha 'Isso apaga a lista e o histórico salvos naquela TV.'
    if ((Pergunta 'Apagar a antiga e tentar de novo? (s/n)') -match '^[sS]') {
      $r = Ferramenta ($base + '--allow-remove')
      if ($r -and $r.ok) { return $true }
      if ($r -and $r.error) { Linha "Detalhe: $($r.error)" }
    }
  }
  return $false
}

try {
  Write-Host ''
  Write-Host '  BAD WOLF TV' -ForegroundColor White
  Linha 'Instalador para TV Samsung (2018 ou mais nova)'
  Write-Host ''
  Preparar
  if ($Teste) {
    $r = Ferramenta @('scan')
    if (-not $r -or -not $r.ok) { throw "a busca de TVs falhou (código $script:Codigo)" }
    Certo "Busca de TVs: ok, IP deste computador $($r.localIp), TVs: $(@($r.tvs | Where-Object { $_ }).Count)"
    $sai = Join-Path $Pasta 'assinado.wgt'
    $r = Ferramenta @('sign', $script:App, '-o', $sai, '--tizen-cert')
    if (-not $r -or -not $r.ok) { throw "a assinatura do app falhou: $($r.error)" }
    Certo "Assinatura do app: ok ($($r.appId), $((Get-Item $sai).Length) bytes)"
    exit 0
  }
  while ($true) {
    $tv = EscolherTv
    if (Instalar $tv) {
      Titulo 'Pronto!'
      Certo 'O Bad Wolf TV está instalado e já deve ter aberto na TV.'
      Linha 'Para atualizar depois, é só abrir este arquivo de novo.'
      break
    }
    if ((Pergunta 'Tentar de novo? (s/n)') -notmatch '^[sS]') { break }
  }
} catch {
  Write-Host ''
  Aviso "Algo deu errado: $($_.Exception.Message)"
  if ($Teste) { exit 1 }
}
[void](Pergunta 'Aperte Enter para fechar.')
