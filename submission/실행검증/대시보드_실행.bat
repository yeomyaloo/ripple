@echo off
rem Ripple dashboard - double-click to start. Options pass through (e.g. --port 8788)
chcp 65001 >nul
call "%~dp0ripple\scripts\dashboard.bat" %*
