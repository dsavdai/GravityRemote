[CmdletBinding()]
param(
    [Alias('NoAutoStart')][switch]$SkipAutoStart,
    [switch]$NoLaunch,
    [switch]$Silent,
    [switch]$AllowBrowserFallback
)
$ErrorActionPreference = 'Stop'
$dir = Join-Path $PSScriptRoot 'WinBridge'
$exe = Join-Path $dir 'GravityRemoteWin.exe'
try {
    $python = & "$dir\start_bridge.ps1" -CheckPython
    Write-Output "Python: $python"
    try {
        & "$dir\build_win_app.ps1" -IfNeeded
    } catch {
        if (!$AllowBrowserFallback -or $NoLaunch -or $Silent) { throw }
        Write-Warning "托盘构建失败，改用浏览器启动，本次不设置自启。$($_.Exception.Message)"
        & "$dir\start_bridge.ps1" -Background -OpenConsole
        exit 0
    }
    if ($NoLaunch) {
        Write-Output 'Build OK. Skipped launch and login registration.'
        exit 0
    }
    & "$dir\start_bridge.ps1" -Background
    if (!$SkipAutoStart) { & "$dir\install_service.ps1" install }
    else { Write-Output 'Login registration skipped.' }
    $options = @{}
    if ($Silent) { $options.ArgumentList = '--silent' }
    Start-Process -FilePath $exe -WorkingDirectory $dir -WindowStyle Hidden @options
    Write-Output 'Bridge online. Tray launch requested.'
    exit 0
} catch {
    [Console]::Error.WriteLine("GravityRemote setup failed: $($_.Exception.Message)")
    exit 1
}
