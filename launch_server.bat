@echo off
@title NagaClassic
setlocal DisableDelayedExpansion
cd /d "%~dp0" || exit /b 1
call tools\java-env.bat || exit /b 1
"%MSCW_JAVA%" -cp "dist\*;lib\*" -Xmx1024m "-Dwzpath=data/classic-xml" net.server.Server %*
exit /b %ERRORLEVEL%
