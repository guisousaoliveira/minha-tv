; Instalador interno do Bad Wolf TV para Windows (Inno Setup 6.7+): copia os arquivos, cria os atalhos e o "desinstalar".
; Não tem tela: quem a pessoa vê é o programa em instalador\ (C#), que leva este dentro e o roda escondido.
; Monta a partir do app gerado por `:desktop:createDistributable`:
;   iscc /DAppVersion=1.0.200 desktop\instalador\BadWolfTV.iss
; Sai em desktop\build\instalador\instalador-interno.exe
;
; Parâmetros:  /MODO=0 por cima | 1 do zero | 2 do zero, apagando também a lista e as configurações
;              /PROGRESSO=arquivo   onde ir anotando a porcentagem

#ifndef AppVersion
  #define AppVersion "1.0.0"
#endif
#ifndef SourceDir
  #define SourceDir "..\build\compose\binaries\main\app\Bad Wolf TV"
#endif
#define AppName "Bad Wolf TV"
#define AppExe "Bad Wolf TV.exe"

[Setup]
AppId={{B7D3E0A2-5C41-4E8F-9A6B-2F1D7C0E4B93}
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName} {#AppVersion}
AppPublisher={#AppName}
VersionInfoVersion={#AppVersion}
; mesma pasta das versões antigas (instalador MSI), assim nada fica duplicado
DefaultDirName={localappdata}\{#AppName}
UsePreviousAppDir=yes
DisableDirPage=yes
DisableWelcomePage=yes
DisableReadyPage=yes
DisableProgramGroupPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputDir=..\build\instalador
OutputBaseFilename=instalador-interno
SetupIconFile=..\src\main\resources\icone.ico
UninstallDisplayIcon={app}\{#AppExe}
UninstallDisplayName={#AppName}
Compression=lzma2/max
SolidCompression=yes
CloseApplications=no
RestartApplications=no

[Languages]
Name: "ptbr"; MessagesFile: "compiler:Languages\BrazilianPortuguese.isl"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\{#AppExe}"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#AppExe}"

[UninstallDelete]
Type: filesandordirs; Name: "{app}"

[Code]
const
  UninstRoot = 'Software\Microsoft\Windows\CurrentVersion\Uninstall';

var
  UltimoP: Integer;

// Procura o Bad Wolf TV antigo, instalado pelo instalador MSI (até a versão 1.0.134).
function AcharMsiAntigo(Root: Integer): String;
var
  Chaves: TArrayOfString;
  I: Integer;
  NomeApp, Desinst: String;
begin
  Result := '';
  if not RegGetSubkeyNames(Root, UninstRoot, Chaves) then exit;
  for I := 0 to GetArrayLength(Chaves) - 1 do
    if RegQueryStringValue(Root, UninstRoot + '\' + Chaves[I], 'DisplayName', NomeApp) and (NomeApp = '{#AppName}')
       and RegQueryStringValue(Root, UninstRoot + '\' + Chaves[I], 'UninstallString', Desinst)
       and (Pos('msiexec', Lowercase(Desinst)) > 0) then
    begin
      Result := Chaves[I];
      exit;
    end;
end;

procedure CurInstallProgressChanged(CurProgress, MaxProgress: Integer);
var
  P: Integer;
  Arquivo: String;
begin
  Arquivo := ExpandConstant('{param:PROGRESSO|}');
  if (Arquivo = '') or (MaxProgress <= 0) then exit;
  P := Round(CurProgress * 100.0 / MaxProgress);
  if P > 100 then P := 100;
  if P = UltimoP then exit;
  UltimoP := P;
  SaveStringToFile(Arquivo, IntToStr(P), False);
end;

function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  Codigo, Modo: Integer;
  Msi: String;
begin
  Result := '';
  Modo := StrToIntDef(ExpandConstant('{param:MODO|0}'), 0);
  // o instalador antigo (MSI) sai sempre: os arquivos novos vão para a mesma pasta
  Msi := AcharMsiAntigo(HKCU);
  if Msi = '' then Msi := AcharMsiAntigo(HKLM);
  if Msi <> '' then
    if not Exec(ExpandConstant('{sys}\msiexec.exe'), '/x ' + Msi + ' /qn /norestart', '',
                SW_HIDE, ewWaitUntilTerminated, Codigo) or ((Codigo <> 0) and (Codigo <> 1605) and (Codigo <> 3010)) then
      Log('msiexec /x terminou com ' + IntToStr(Codigo));
  if Modo >= 1 then
  begin
    // não chama o desinstalador antigo: ele continua rodando em segundo plano e apagaria arquivos novos
    DelTree(ExpandConstant('{app}'), True, True, True);
    if Modo = 2 then
    begin
      DelTree(ExpandConstant('{userappdata}\BadWolfTV'), True, True, True);
      DelTree(ExpandConstant('{localappdata}\BadWolfTV'), True, True, True);
    end;
  end;
end;
