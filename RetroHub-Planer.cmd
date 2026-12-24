@echo off
cd /d "%~dp0"
".venv\Scripts\python.exe" -m planner
if errorlevel 1 pause
