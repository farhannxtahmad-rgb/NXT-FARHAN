@echo off
title Fam Sound Tracker - Windows Companion
echo ====================================================
echo  Fam Sound Tracker - Windows WASAPI + Browser App
echo ====================================================
where dotnet >nul 2>nul
if %ERRORLEVEL% neq 0 (
    echo [ERROR] .NET 8 SDK not found. Download it from https://dotnet.microsoft.com/download/dotnet/8.0
    pause
    exit /b 1
)
cd /d "%~dp0"
echo Restoring packages and starting Fam Sound Tracker...
echo Browser console will open at http://localhost:52412/
dotnet run -c Release
pause
