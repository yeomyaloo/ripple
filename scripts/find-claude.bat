@echo off
rem Find the Claude Code executable and put its path in CLAUDE (empty if not found). Called by other bat files.
set "CLAUDE="
for /f "delims=" %%c in ('where claude 2^>nul') do if not defined CLAUDE set "CLAUDE=%%c"
if not defined CLAUDE if exist "%USERPROFILE%\.local\bin\claude.exe" set "CLAUDE=%USERPROFILE%\.local\bin\claude.exe"
if not defined CLAUDE if exist "%APPDATA%\npm\claude.cmd" set "CLAUDE=%APPDATA%\npm\claude.cmd"
if not defined CLAUDE if exist "%LOCALAPPDATA%\Programs\claude\claude.exe" set "CLAUDE=%LOCALAPPDATA%\Programs\claude\claude.exe"
exit /b 0
