# Run in Windows PowerShell or PowerShell 7 as the current desktop user.
& {
    $ErrorActionPreference = 'Stop'
    if (-not [Environment]::Is64BitOperatingSystem) { throw 'Windows x64 is required.' }
    $url = 'https://github.com/12Tall/robotou_mobile/releases/download/android-v0.7.0/robotou-clipboard-windows-x86_64-setup.exe'
    $expected = 'c4942b64df6f10a3437452e803474a577407bc5519ec2436df01f8b5da038160'
    $setup = Join-Path ([IO.Path]::GetTempPath()) ("robotou-" + [guid]::NewGuid() + ".exe")
    try {
        Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $setup
        if ((Get-FileHash -Algorithm SHA256 -LiteralPath $setup).Hash -ne $expected) { throw 'SHA-256 mismatch.' }
        $process = Start-Process -FilePath $setup -ArgumentList '/S' -PassThru -Wait
        if ($process.ExitCode -ne 0) { throw "Setup failed ($($process.ExitCode))." }
        $client = Join-Path $env:LOCALAPPDATA 'Programs\robotou Clipboard\robotou-clipboard.exe'
        & $client --version
        if ($LASTEXITCODE -ne 0) { throw 'Helper verification failed.' }
        Write-Host "Installed $client"
    } finally {
        if (Test-Path -LiteralPath $setup) { Remove-Item -LiteralPath $setup }
    }
}
