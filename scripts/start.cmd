@echo off
rem 双击启动问渠（数据库、后端、前端），就绪后打开答辩幻灯片。实际工作由 start.ps1 完成。
chcp 65001 >nul
pwsh -NoProfile -File "%~dp0start.ps1" %*
if errorlevel 1 pause
