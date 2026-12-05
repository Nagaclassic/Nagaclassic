@echo off
rem Shared environment for native Windows launchers. Call from a SETLOCAL scope.
for %%I in ("%~dp0..") do set "MSCW_PROJECT=%%~fI"
set "MSCW_JAVA_HOME=%JAVA_HOME%"
if not defined MSCW_JAVA_HOME for /f "delims=" %%J in ('where javac 2^>nul') do if not defined MSCW_JAVA_HOME for %%H in ("%%~dpJ..") do set "MSCW_JAVA_HOME=%%~fH"
if not exist "%MSCW_JAVA_HOME%\bin\java.exe" (
  echo Set JAVA_HOME to your installed JDK 8 with Nashorn. 1>&2
  exit /b 1
)
set "MSCW_JAVA=%MSCW_JAVA_HOME%\bin\java.exe"
set "MSCW_JAVAC=%MSCW_JAVA_HOME%\bin\javac.exe"
set "MSCW_JAR=%MSCW_JAVA_HOME%\bin\jar.exe"
"%MSCW_JAVA%" -XshowSettings:properties -version 2>&1 | findstr /r /c:"java.specification.version = 1\.8$" >nul
if errorlevel 1 (
  echo This source requires Java 8 with Nashorn. 1>&2
  exit /b 1
)
if not defined MSCWP_SECRET_CONFIG_DIR if exist "%MSCW_PROJECT%\config\secret-directory.local.txt" set /p "MSCWP_SECRET_CONFIG_DIR=" < "%MSCW_PROJECT%\config\secret-directory.local.txt"
if not defined MSCWP_SECRET_CONFIG_DIR set "MSCWP_SECRET_CONFIG_DIR=%MSCW_PROJECT%\config"
if "%MSCWP_SECRET_CONFIG_DIR:~0,2%"=="\\" goto secret_absolute
if "%MSCWP_SECRET_CONFIG_DIR:~1,2%"==":\" goto secret_absolute
if "%MSCWP_SECRET_CONFIG_DIR:~1,2%"==":/" goto secret_absolute
echo MSCWP_SECRET_CONFIG_DIR must be an absolute path. 1>&2
exit /b 1
:secret_absolute
for %%I in ("%MSCWP_SECRET_CONFIG_DIR%") do set "MSCWP_SECRET_CONFIG_DIR=%%~fI"
set "MSCW_CLASSPATH=%MSCW_PROJECT%\dist\nagaclassic.jar;%MSCW_PROJECT%\dist\lib\*"
exit /b 0
