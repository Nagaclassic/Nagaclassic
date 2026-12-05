@echo off
setlocal
cd /d "%~dp0" || exit /b 1
call tools\java-env.bat || exit /b 1
set "JAVA_HOME=%MSCW_JAVA_HOME%"
where ant >nul 2>&1 || (echo Install Apache Ant and add its bin directory to PATH. 1>&2 & exit /b 1)
call ant -f build.xml %*
exit /b %ERRORLEVEL%
