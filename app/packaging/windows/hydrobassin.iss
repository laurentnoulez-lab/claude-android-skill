; Installeur Windows de HydroBassin (Inno Setup 6).
; Compilé par le workflow « Build Windows » :
;   iscc /DSourceDir=... /DExeName=... /DMaVersion=... /DOutputDir=... hydrobassin.iss

; Nom affiche (menu Demarrer, Panneau de configuration) et nom de fichier.
; L'espace ne passe pas partout : les chemins et le nom de l'installeur
; utilisent NomFichier, l'affichage utilise MonApp.
#ifndef MonApp
  #define MonApp "HydroBassin Pro 2.0"
#endif
#ifndef NomFichier
  #define NomFichier "HydroBassinPro"
#endif
#ifndef MaVersion
  #define MaVersion "2.0.0"
#endif
#ifndef ExeName
  #define ExeName "HydroBassin.exe"
#endif
#ifndef SourceDir
  #define SourceDir "..\..\build\windows"
#endif
#ifndef OutputDir
  #define OutputDir "..\..\..\livrables"
#endif

[Setup]
; GUID propre a HydroBassin Pro 2.0 : les versions precedentes gardent le leur, si bien que les
; deux versions s'installent et se desinstallent independamment.
AppId={{3C9A41D7-5B82-4E6F-9D15-7A20C4E8B6F1}
AppName={#MonApp}
AppVersion={#MaVersion}
AppVerName={#MonApp} ({#MaVersion})
AppPublisher=HydroBassin
AppComments=Dimensionnement de bassins d'orage - methode rationnelle, pluies GTI
DefaultDirName={autopf}\{#NomFichier}
DefaultGroupName={#MonApp}
DisableProgramGroupPage=yes
UninstallDisplayName={#MonApp}
UninstallDisplayIcon={app}\{#ExeName}
OutputDir={#OutputDir}
OutputBaseFilename={#NomFichier}-Setup-{#MaVersion}
SetupIconFile=..\..\src\assets\icon.ico
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
; Installation possible sans droits administrateur (dossier utilisateur),
; l'utilisateur peut choisir une installation pour tous les comptes.
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible

[Languages]
Name: "french"; MessagesFile: "compiler:Languages\French.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "raccourcibureau"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#MonApp}"; Filename: "{app}\{#ExeName}"
Name: "{group}\{cm:UninstallProgram,{#MonApp}}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#MonApp}"; Filename: "{app}\{#ExeName}"; Tasks: raccourcibureau

[Run]
Filename: "{app}\{#ExeName}"; Description: "{cm:LaunchProgram,{#MonApp}}"; Flags: nowait postinstall skipifsilent
