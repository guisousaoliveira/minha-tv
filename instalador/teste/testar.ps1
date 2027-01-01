# Testa os instaladores prontos num Windows, contra TVs de mentira, e guarda uma foto de cada tela.
# Uso: testar.ps1 -Quais Samsung,LG,Windows -Fotos pasta [-App pasta-do-app-de-teste]
param([string[]]$Quais = @('Samsung', 'LG', 'Windows'), [string]$Fotos = 'fotos')
$ErrorActionPreference = 'Stop'
$aqui = $PSScriptRoot; $saida = Join-Path $aqui '..\saida'
$tmp = Join-Path $env:TEMP ('bw' + (Get-Random)); New-Item -ItemType Directory $tmp, $Fotos -Force | Out-Null
$Fotos = (Resolve-Path $Fotos).Path
$meuIp = (Get-NetIPConfiguration | Where-Object { $_.IPv4DefaultGateway } | Select-Object -First 1).IPv4Address.IPAddress
$falhas = 0

function Conferir($nome, $ok) { if ($ok) { Write-Host "  ok     $nome" } else { Write-Host "  FALHOU $nome"; $script:falhas++ } }

function Rodar($exe, $nome, [string[]]$opcoes, $limite = 120) {
  Write-Host "== $nome"
  $reg = "$tmp\$nome.txt"
  $p = Start-Process $exe -ArgumentList (@('/robo', "/registro=$reg", "/fotos=$Fotos\$nome") + $opcoes) -PassThru
  $null = $p.Handle
  if (-not $p.WaitForExit($limite * 1000)) { $p.Kill(); Write-Host '  passou do tempo'; $cod = -1 } else { $cod = $p.ExitCode }
  $texto = if (Test-Path $reg) { Get-Content $reg -Raw -Encoding utf8 } else { '' }
  Write-Host ($texto -replace '(?m)^(.{260}).*$', '$1...')
  return @{ codigo = $cod; texto = $texto }
}

function Tv($script, [string[]]$opcoes) {
  $log = "$tmp\tv$(Get-Random).txt"
  $p = Start-Process python -ArgumentList (@("`"$aqui\$script`"", '--registro', $log) + $opcoes) -PassThru -WindowStyle Hidden
  Start-Sleep 3
  return @{ p = $p; log = $log }
}

# PC com Windows antigo (.NET 4.5): nada pode depender de método mais novo
dotnet run --project "$aqui\net45\Net45.csproj" -- @($Quais | ForEach-Object { (Resolve-Path "$saida\$_\*.exe").Path })
Conferir 'roda no .NET 4.5' ($LASTEXITCODE -eq 0)

if ($Quais -contains 'Samsung') {
  $exe = Join-Path $saida 'Samsung\BadWolfTV-Samsung-Instalador.exe'; $app = Resolve-Path "$aqui\..\..\webos\BadWolfTV-Samsung.wgt" -ErrorAction SilentlyContinue
  $com = @("/pasta=$tmp\samsung"); if ($app) { $com += "/app=$app" }
  Copy-Item $exe "$tmp\Demo-Instalador-Samsung.exe"                # o nome "Demo" já basta
  $r = Rodar "$tmp\Demo-Instalador-Samsung.exe" 'samsung-demo' @('/x', "/filme=$Fotos\filme-samsung")
  Conferir 'demonstração vai até o fim' ($r.codigo -eq 0 -and $r.texto -match 'Tudo pronto')
  $tv = Tv 'tv_samsung_falsa.py' @('--ip', $meuIp, '--pc', $meuIp)
  $r = Rodar $exe 'samsung-pronta' $com                       # sem dizer o IP: tem que achar sozinho na rede
  Stop-Process $tv.p.Id; $l = Get-Content $tv.log -Raw
  Conferir 'achou a TV, instalou e abriu' ($r.codigo -eq 0 -and $l -match 'INSTALADO' -and $l -match 'ABERTO')
  $tv = Tv 'tv_samsung_falsa.py' @('--ip', $meuIp, '--pc', $meuIp, '--modo', 'desligado')
  $r = Rodar $exe 'samsung-desligado' ($com + "/ip=$meuIp" + '/paradas=2')
  Stop-Process $tv.p.Id
  Conferir 'TV sem modo desenvolvedor: ensina a liberar' ($r.codigo -eq 3 -and $r.texto -match 'Libere a sua TV')
  $r = Rodar $exe 'samsung-sem-tv' ($com + '/paradas=1')
  Conferir 'sem TV: diz que não achou' ($r.codigo -eq 3 -and $r.texto -match 'Não achei a sua TV')
}

if ($Quais -contains 'LG') {
  $exe = Join-Path $saida 'LG\BadWolfTV-LG-Instalador.exe'; $app = Resolve-Path "$aqui\..\..\webos\BadWolfTV-LG.ipk" -ErrorAction SilentlyContinue
  $com = @("/pasta=$tmp\lg"); if ($app) { $com += "/app=$app" }
  Copy-Item $exe "$tmp\Demo-Instalador-LG.exe"                # o nome "Demo" já basta
  $r = Rodar "$tmp\Demo-Instalador-LG.exe" 'lg-demo' @('/x', '/responder=A1b2C3')
  Conferir 'demonstração vai até o fim' ($r.codigo -eq 0 -and $r.texto -match 'Tudo pronto')
  $r = Rodar $exe 'lg-net-antigo' ($com + '/net=378389' + '/paradas=2') 600    # baixa e chama o .NET da Microsoft de verdade
  Conferir '.NET antigo: explica, baixa e instala' ($r.texto -match 'Falta uma peça do Windows' -and $r.texto -match 'net instalado: ')
  Get-Process BadWolfTV-LG-Instalador -ErrorAction SilentlyContinue | Stop-Process
  Remove-ItemProperty HKCU:\Software\Microsoft\Windows\CurrentVersion\RunOnce BadWolfTV-Instalador -ErrorAction SilentlyContinue
  $tv = Tv 'tv_lg_falsa.py' @('--ip', $meuIp)
  $r = Rodar $exe 'lg-pronta' ($com + '/responder=A1b2C3')
  $l = Get-Content $tv.log -Raw
  Conferir 'achou a TV, instalou e abriu' ($r.codigo -eq 0 -and $l -match 'INSTALADO' -and $l -match 'ABERTO')
  $r = Rodar $exe 'lg-de-novo' $com                            # segunda vez: não pode pedir a senha outra vez
  Conferir 'atualizar não pede a senha de novo' ($r.codigo -eq 0 -and $r.texto -notmatch 'Senha da TV')
  $r = Rodar $exe 'lg-sem-baixar' @("/pasta=$tmp\lg3", '/responder=A1b2C3', "/ip=$meuIp", '/semrede')   # Windows 7 não baixa do GitHub
  Conferir 'sem conseguir baixar: usa o app que veio dentro' ($r.codigo -eq 0 -and $r.texto -match 'app de dentro' -and $r.texto -match 'Tudo pronto')
  $r = Rodar $exe 'lg-senha-errada' @("/pasta=$tmp\lg2", '/responder=errada', '/paradas=2', "/ip=$meuIp", "/app=$app")
  Stop-Process $tv.p.Id
  Conferir 'senha errada: avisa' ($r.codigo -eq 3 -and $r.texto -match 'não confere')
}

if ($Quais -contains 'Windows') {
  $exe = Join-Path $saida 'Windows\BadWolfTV-Windows.exe'; $destino = "$env:LOCALAPPDATA\Bad Wolf TV"; $com = @("/pasta=$tmp\win", '/naoabrir')
  $chave = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\{B7D3E0A2-5C41-4E8F-9A6B-2F1D7C0E4B93}_is1'
  Copy-Item $exe "$tmp\Demo-Instalador-PC.exe"                # o nome "Demo" já basta
  $r = Rodar "$tmp\Demo-Instalador-PC.exe" 'windows-demo' @('/x', "/filme=$Fotos\filme-windows")
  Conferir 'demonstração não instala nada' ($r.codigo -eq 0 -and -not (Test-Path $destino))
  $r = Rodar $exe 'windows-novo' $com
  Conferir 'instalou os arquivos' ($r.codigo -eq 0 -and (Test-Path "$destino\Bad Wolf TV.exe"))
  Conferir 'atalhos e desinstalar' ((Test-Path "$([Environment]::GetFolderPath('Desktop'))\Bad Wolf TV.lnk") -and (Test-Path $chave))
  Set-Content "$destino\sobra.txt" 'x'
  $aberto = Start-Process "$destino\Bad Wolf TV.exe" -ArgumentList '-n', '100', '127.0.0.1' -PassThru -WindowStyle Hidden
  $r = Rodar $exe 'windows-por-cima' $com
  Conferir 'por cima, com o app aberto: pede para fechar e instala' ($r.codigo -eq 0 -and $r.texto -match 'O app está aberto' -and $aberto.HasExited -and (Test-Path "$destino\sobra.txt"))
  $aberto = Start-Process "$destino\Bad Wolf TV.exe" -ArgumentList '-n', '100', '127.0.0.1' -PassThru -WindowStyle Hidden
  $r = Rodar $exe 'windows-atualizador' ($com + '/SILENT' + '/CLOSEAPPLICATIONS')
  Conferir 'atualizador do app (/SILENT): instala sem perguntar' ($r.codigo -eq 0 -and $r.texto -notmatch 'tela:' -and $r.texto -match 'instalador interno: 0' -and $aberto.HasExited)
  Remove-Item "$destino\Bad Wolf TV.exe"
  $p = Start-Process $exe -ArgumentList '/VERYSILENT', "/pasta=$tmp\win" -PassThru; $null = $p.Handle; $p.WaitForExit(60000) | Out-Null
  Conferir 'sem janela (/VERYSILENT)' ($p.ExitCode -eq 0 -and (Test-Path "$destino\Bad Wolf TV.exe"))
  Start-Process (Get-ItemProperty $chave).UninstallString.Trim('"') -ArgumentList '/VERYSILENT' -Wait; Start-Sleep 3
  Conferir 'desinstala' (-not (Test-Path "$destino\Bad Wolf TV.exe"))
}

if ($falhas) { throw "$falhas teste(s) falharam" }
Write-Host 'Tudo certo.'
