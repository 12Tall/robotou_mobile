Unicode true
Name "robotou Clipboard"
OutFile "build/robotou-clipboard-windows-x86_64-setup.exe"
RequestExecutionLevel user
InstallDir "$LOCALAPPDATA\Programs\robotou Clipboard"
Page instfiles
UninstPage uninstConfirm
UninstPage instfiles
Section
  SetShellVarContext current
  SetOutPath "$INSTDIR"
  ClearErrors
  File "build\robotou-clipboard.exe"
  IfErrors 0 +3
    SetErrorLevel 1
    Abort
  CreateShortCut "$SMPROGRAMS\robotou Clipboard.lnk" "$INSTDIR\robotou-clipboard.exe"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\robotouClipboard" "DisplayName" "robotou Clipboard"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\robotouClipboard" "DisplayVersion" "0.7.0"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\robotouClipboard" "UninstallString" '"$INSTDIR\Uninstall.exe"'
SectionEnd
Section "Uninstall"
  SetShellVarContext current
  Delete "$SMPROGRAMS\robotou Clipboard.lnk"
  Delete "$INSTDIR\robotou-clipboard.exe"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\robotouClipboard"
SectionEnd
