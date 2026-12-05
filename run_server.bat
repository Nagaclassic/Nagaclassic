@echo off
setlocal DisableDelayedExpansion
if /i "%~1"=="--help" goto help
if /i "%~1"=="-h" goto help
set "MSCW_MODE=%~1"
if not defined MSCW_MODE set "MSCW_MODE=login"
if /i "%MSCW_MODE%"=="login" goto valid
if /i "%MSCW_MODE%"=="channel" goto valid
if /i "%MSCW_MODE%"=="db-check" goto valid
if /i "%MSCW_MODE%"=="create-account" goto account
if /i "%MSCW_MODE%"=="create-gm-account" goto account
goto help_error
:account
if "%~2"=="" goto help_error
if not "%~3"=="" goto help_error
goto environment
:valid
if not "%~2"=="" goto help_error
:environment
call "%~dp0tools\java-env.bat"
if errorlevel 1 exit /b 1
pushd "%MSCW_PROJECT%" || exit /b 1
if not exist "dist\nagaclassic.jar" call "build_server.bat"
if errorlevel 1 goto failed
if /i "%MSCW_MODE%"=="login" goto login
if /i "%MSCW_MODE%"=="channel" goto channel
"%MSCW_JAVA%" -cp "%MSCW_CLASSPATH%" net.server.Server %*
goto completed
:login
"%MSCW_JAVA%" -cp "%MSCW_CLASSPATH%" net.server.Server login
goto completed
:channel
"%MSCW_JAVA%" -cp "%MSCW_CLASSPATH%" net.server.Server channel
:completed
set "MSCW_EXIT=%ERRORLEVEL%"
popd
exit /b %MSCW_EXIT%
:failed
popd
exit /b 1
:help_error
call :help
exit /b 2
:help
echo Usage: run_server.bat [login^|channel^|db-check^|create-account NAME^|create-gm-account NAME]
exit /b 0
