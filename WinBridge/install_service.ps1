[CmdletBinding()]
param([ValidateSet('install','uninstall','status')][string]$Action = 'install')
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
$name = 'GravityRemoteBridge'
$key = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$user = [Security.Principal.WindowsIdentity]::GetCurrent().Name
$task = $null
if (Get-Command Get-ScheduledTask -ErrorAction SilentlyContinue) {
    $task = Get-ScheduledTask -TaskName $name -TaskPath '\' -ErrorAction SilentlyContinue
}
$run = (Get-ItemProperty -LiteralPath $key -ErrorAction SilentlyContinue).$name
if ($Action -eq 'status') {
    if ($task) { Write-Output "$name ScheduledTask $($task.State)" }
    elseif ($run) { Write-Output "$name HKCU Run" }
    else { Write-Output "$name NotInstalled" }
    return
}
if ($Action -eq 'uninstall') {
    if ($task) { Unregister-ScheduledTask -TaskName $name -TaskPath '\' -Confirm:$false }
    if ($run) { Remove-ItemProperty -LiteralPath $key -Name $name }
    Write-Output '已关闭登录自启，当前服务继续运行。'
    return
}

$port = if ($env:BRIDGE_PORT) { [int]$env:BRIDGE_PORT } else { 8765 }
$exe = Join-Path $PSScriptRoot 'GravityRemoteWin.exe'
$arguments = "--silent --port $port"
if (!(Test-Path -LiteralPath $exe)) {
    $exe = Join-Path $PSHOME 'powershell.exe'
    $arguments = '-NoProfile -NonInteractive -WindowStyle Hidden -ExecutionPolicy Bypass -File "{0}\start_bridge.ps1" -Background -Port {1}' -f $PSScriptRoot,$port
}
try {
    $start = New-ScheduledTaskAction -Execute $exe -Argument $arguments -WorkingDirectory $PSScriptRoot
    $trigger = New-ScheduledTaskTrigger -AtLogOn -User $user
    $principal = New-ScheduledTaskPrincipal -UserId $user -LogonType Interactive -RunLevel Limited
    $settings = New-ScheduledTaskSettingsSet -ExecutionTimeLimit ([TimeSpan]::Zero) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
    Register-ScheduledTask -TaskName $name -Action $start -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
} catch {
    if ($task -and $task.State -ne 'Disabled') { throw }
    if (!(Test-Path -LiteralPath $key)) { New-Item -Path $key -Force | Out-Null }
    New-ItemProperty -Path $key -Name $name -Value ('"{0}" {1}' -f $exe,$arguments) -PropertyType String -Force | Out-Null
    Write-Output "已添加当前用户启动项 $name (HKCU Run)"
    return
}
if ($run) { Remove-ItemProperty -LiteralPath $key -Name $name }
Write-Output "已注册当前用户登录计划任务 $name"
