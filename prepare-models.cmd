@echo off
setlocal
where ollama >nul 2>nul
if errorlevel 1 (
  echo Install Ollama from https://ollama.com/download and open it first.
  pause
  exit /b 1
)
echo Downloading Qwen 2.5 0.5B and SmolLM2 135M into your local Ollama model store.
ollama pull qwen2.5:0.5b
if errorlevel 1 goto failed
ollama pull smollm2:135m
if errorlevel 1 goto failed
echo Models ready. Open start-live.cmd to continue.
pause
exit /b 0
:failed
echo Check your network and the Ollama service. Retry to resume.
pause
exit /b 1
