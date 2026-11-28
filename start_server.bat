@echo off
cd /d "%~dp0backend"
if not exist ".env" copy ".env.example" ".env" >nul
echo Starting Thraitha Granthalu AI Server at http://127.0.0.1:8000/ ...
python -m uvicorn app.main:app --host 0.0.0.0 --port 8000
pause
