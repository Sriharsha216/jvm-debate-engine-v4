@echo off
setlocal
cd /d "%~dp0"
echo Launching JVM Debate Engine V4 live at http://127.0.0.1:8080/
echo Keep this window open. Press Ctrl+C to stop the server.
start "" /b powershell.exe -NoProfile -Command "for ($i=0; $i -lt 35; $i++) { try { $r=Invoke-RestMethod -Uri 'http://127.0.0.1:8080/api/health' -TimeoutSec 1; if ($r.version -eq '4.1.0') { Start-Process 'http://127.0.0.1:8080/'; break } } catch {}; Start-Sleep -Milliseconds 500 }"
call run.cmd serve --policy VERIFIED --deadline 60000 --verifier smollm2:135m --model qwen2.5:0.5b --tokens 320
if errorlevel 1 pause
