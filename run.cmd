@echo off
rem CLI: run.cmd <command> [args], e.g. run.cmd optimize data 2026-11-30
cd /d "%~dp0"
call mvnw.cmd -q compile exec:java "-Dexec.args=%*"
