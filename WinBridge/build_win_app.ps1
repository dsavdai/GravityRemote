param([switch]$IfNeeded)
$ErrorActionPreference = 'Stop'
$exe = Join-Path $PSScriptRoot 'GravityRemoteWin.exe'
$source = Join-Path $PSScriptRoot 'GravityRemoteWinApp.cs'
$icon = Join-Path $PSScriptRoot 'web\assets\favicon.png'
if ($IfNeeded -and (Test-Path -LiteralPath $exe -PathType Leaf)) {
    $built = Get-Item -LiteralPath $exe
    $newer = Get-Item -LiteralPath $source,$icon |
        Where-Object { $_.LastWriteTimeUtc -gt $built.LastWriteTimeUtc }
    if ($built.Length -gt 0 -and !$newer) {
        Write-Output "Up to date: $exe"
        return
    }
}

$compiler = @('Framework64', 'Framework') | ForEach-Object {
    Join-Path $env:SystemRoot "Microsoft.NET\$_\v4.0.30319\csc.exe"
} | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
if (!$compiler) { throw '未找到 .NET Framework 编译器 csc.exe。' }

$ico = Join-Path $env:TEMP ("GravityRemote-{0}.ico" -f [guid]::NewGuid())
try {
    # ICO directory with one 64x64 PNG entry, using the console favicon.
    $png = [IO.File]::ReadAllBytes($icon)
    [byte[]]$head = @(0,0,1,0,1,0,64,64,0,0,1,0,32,0) + [BitConverter]::GetBytes($png.Length) + @(22,0,0,0)
    [IO.File]::WriteAllBytes($ico, ($head + $png))
    & $compiler /nologo /target:winexe /platform:anycpu /optimize+ "/win32icon:$ico" "/out:$exe" /reference:System.Windows.Forms.dll /reference:System.Drawing.dll /reference:System.Web.Extensions.dll $source
    if ($LASTEXITCODE -ne 0) { throw '编译失败。如果托盘正在运行，请先选择「仅退出托盘」。' }
    Write-Output "Built $exe ($compiler)"
} finally {
    Remove-Item -LiteralPath $ico -ErrorAction SilentlyContinue
}
