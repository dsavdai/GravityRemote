@echo off
setlocal
pushd "%~dp0" || exit /b 1
powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File ".\setup.ps1" -SkipAutoStart -AllowBrowserFallback %*
set "rc=%errorlevel%"
popd
endlocal & exit /b %rc%
