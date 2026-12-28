# Baixa o Inno Setup (conferido) e monta desktop\build\instalador\instalador-interno.exe
param([string]$Versao = '1.0.0', [string]$App = '')
$ErrorActionPreference = 'Stop'; $ProgressPreference = 'SilentlyContinue'
$tmp = if ($env:RUNNER_TEMP) { $env:RUNNER_TEMP } else { $env:TEMP }
$is = "$tmp\innosetup.exe"
Invoke-WebRequest 'https://github.com/jrsoftware/issrc/releases/download/is-6_7_3/innosetup-6.7.3.exe' -OutFile $is
if ((Get-FileHash $is -Algorithm SHA256).Hash -ne '9C73C3BAE7ED48D44112A0F48E66742C00090BDB5BEF71D9D3C056C66E97B732') { throw 'Inno Setup baixado não confere' }
Start-Process $is -ArgumentList '/VERYSILENT', '/SUPPRESSMSGBOXES', '/NORESTART', '/SP-', '/CURRENTUSER', "/DIR=$tmp\inno" -Wait
$op = @('/Q', "/DAppVersion=$Versao"); if ($App) { $op += "/DSourceDir=$App" }
& "$tmp\inno\ISCC.exe" @op "$PSScriptRoot\BadWolfTV.iss"
if ($LASTEXITCODE -ne 0) { throw 'o instalador interno não montou' }
