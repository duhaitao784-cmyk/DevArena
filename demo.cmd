@echo off
setlocal EnableExtensions DisableDelayedExpansion
pushd "%~dp0" || exit /b 1
set "COMPOSE_FILE=compose.yaml"
set "COMPOSE_PROJECT_NAME=devarena-demo"
set "COMPOSE_DISABLE_ENV_FILE=1"
set "openBrowser="
if "%~1"=="" set "openBrowser=1"

docker compose version >nul 2>&1
if errorlevel 1 (
  echo Docker Compose is required. Please install Docker Desktop.
  goto failure
)
docker info --format "{{.ServerVersion}}" >nul 2>&1
if errorlevel 1 (
  echo Start Docker Desktop in Linux container mode and try again.
  goto failure
)
if /i "%~1"=="stop" goto stop
if /i "%~1"=="status" goto status
if /i "%~1"=="logs" goto logs
if /i "%~1"=="start" goto launch
if defined openBrowser goto launch
echo Usage: demo.cmd [start ^| stop ^| status ^| logs]
goto failure

:launch
echo Starting DevArena. The first build downloads images and dependencies.
docker compose up -d --build --wait --wait-timeout 180
if errorlevel 1 (
  echo Check the messages above and run demo.cmd status or demo.cmd logs.
  echo For a busy port, see docs\local-demo.md.
  goto failure
)
set "address="
for /f "delims=" %%A in ('docker compose port web 8088') do set "address=%%A"
if not defined address goto failure
echo DevArena is ready at http://%address%/
echo To stop the demo and keep your projects, run demo.cmd stop
if defined openBrowser start "" "http://%address%/"
goto success

:stop
docker compose stop
if errorlevel 1 goto failure
goto success

:status
docker compose ps -a
if errorlevel 1 goto failure
goto success

:logs
docker compose logs --tail 60
if errorlevel 1 goto failure
goto success

:failure
if defined openBrowser pause
popd
exit /b 1

:success
popd
exit /b 0
