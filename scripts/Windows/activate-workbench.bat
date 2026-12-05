@echo off
setlocal
pushd "%~dp0"
set "PATH=%~dp0;%PATH%"
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0activate-workbench.ps1" %*
set "RC=%ERRORLEVEL%"
popd
echo.
if not "%RC%"=="0" echo [ERROR] Exit code: %RC%
echo Press Enter to close...
pause >nul
exit /b %RC%
