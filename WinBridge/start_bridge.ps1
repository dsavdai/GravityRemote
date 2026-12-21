[CmdletBinding()]
param(
    [switch]$Background,
    [switch]$OpenConsole,
    [switch]$CheckPython,
    [int]$Port = $(if ($env:BRIDGE_PORT) { [int]$env:BRIDGE_PORT } else { 8765 })
)

$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
if ($Port -lt 1 -or $Port -gt 65535) { throw 'Invalid BRIDGE_PORT' }
$env:BRIDGE_PORT = "$Port"
if (!$env:BRIDGE_DATA_DIR) { $env:BRIDGE_DATA_DIR = Join-Path $HOME '.gravityremote' }
if (!$env:BRIDGE_WORKSPACE) { $env:BRIDGE_WORKSPACE = Split-Path $PSScriptRoot -Parent }
$env:PYTHONUTF8 = '1'
$base = "http://127.0.0.1:$Port"
$scriptPath = Join-Path $PSScriptRoot 'antigravity_bridge.py'

function Find-BridgePython {
    $paths = @($env:BRIDGE_PYTHON_BIN)
    foreach ($exe in 'py.exe','python.exe','python3.exe') {
        $paths += @(Get-Command $exe -CommandType Application -All -ErrorAction SilentlyContinue |
            Select-Object -ExpandProperty Source)
    }
    foreach ($pattern in @("$env:LOCALAPPDATA\Programs\Python\Python*\python.exe",
                           'C:\Python3*\python.exe',
                           "$HOME\.cache\codex-runtimes\*\dependencies\python\python.exe")) {
        $paths += @(Get-ChildItem -Path $pattern -File -ErrorAction SilentlyContinue |
            Sort-Object FullName -Descending | Select-Object -ExpandProperty FullName)
    }
    foreach ($path in $paths) {
        if (!$path -or $path -match '\\WindowsApps\\' -or !(Test-Path -LiteralPath $path -PathType Leaf)) { continue }
        $params = @()
        if ([IO.Path]::GetFileName($path) -eq 'py.exe') { $params += '-3' }
        try {
            $resolved = & $path @params -c "import http.server,json,sys; print(sys.executable if sys.version_info >= (3,10) else '')" 2>$null
            if ($LASTEXITCODE -eq 0 -and $resolved -and (Test-Path -LiteralPath $resolved)) {
                return $resolved
            }
        } catch { continue }
    }
    throw '未找到可用的 Python 3.10+，请运行 winget install -e --id Python.Python.3.12 或设置 BRIDGE_PYTHON_BIN。'
}

function Test-BridgeReady {
    # Avoid waiting for Windows TCP retries when the bridge has not started yet.
    $socket = [Net.Sockets.TcpClient]::new()
    try {
        $pending = $socket.BeginConnect('127.0.0.1', $Port, $null, $null)
        if (!$pending.AsyncWaitHandle.WaitOne(200)) { return $false }
        $socket.EndConnect($pending)
    } catch { return $false }
    finally { $socket.Dispose() }
    $req = [Net.HttpWebRequest]::Create("$base/local/api/status")
    $req.Proxy = $null
    $req.Timeout = 6000
    $req.ReadWriteTimeout = 6000
    $req.AllowAutoRedirect = $false
    try {
        $resp = $req.GetResponse()
        try {
            $reader = [IO.StreamReader]::new($resp.GetResponseStream())
            $status = $reader.ReadToEnd() | ConvertFrom-Json
            return ($status.bridgeOnline -eq $true -and $status.appName -eq 'GravityRemote')
        } finally { $resp.Close() }
    } catch { return $false }
}

if ($CheckPython) { Find-BridgePython; return }
if (!(Test-BridgeReady)) {
    $python = Find-BridgePython
    if (!$Background -and !$OpenConsole) {
        & $python -u $scriptPath
        exit $LASTEXITCODE
    }
    $arguments = '-u "{0}" --background' -f $scriptPath
    $proc = Start-Process -FilePath $python -ArgumentList $arguments -WindowStyle Hidden -WorkingDirectory $PSScriptRoot -PassThru
    $deadline = [DateTime]::UtcNow.AddSeconds(35)
    while (!(Test-BridgeReady)) {
        if ($proc.HasExited -or [DateTime]::UtcNow -gt $deadline) {
            throw "桥接启动失败，请检查端口 $Port 和 $env:BRIDGE_DATA_DIR\bridge.log"
        }
        Start-Sleep -Milliseconds 250
    }
}
if ($OpenConsole) { Start-Process "$base/console" }
Write-Output "$base/console"
