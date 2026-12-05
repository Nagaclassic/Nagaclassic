@echo off
@title NagaClassic WZ export
setlocal DisableDelayedExpansion
rem Exports the client's WZ data (read-only) to data\classic-xml, the wzpath of server.properties.
rem Usage: export_wz.bat [CLIENT_DIR] [BACKUP_DIR]. Without CLIENT_DIR the script asks for the folder.
rem MSCW_CLIENT (optional environment variable) is offered as the default answer when set.
set "MSCW_WZ_BACKUP=%~dp0..\wz-backups"
if /i "%~1"=="--help" goto help
if /i "%~1"=="-h" goto help
set "MSCW_INTERACTIVE="
set "MSCW_EMPTY=0"
if not "%~1"=="" (set "MSCW_CLIENT=%~1") else set "MSCW_INTERACTIVE=1"
if not "%~2"=="" set "MSCW_WZ_BACKUP=%~2"
if defined MSCW_INTERACTIVE goto ask
goto check

:ask
echo.
echo Please enter the path to your MapleStory client folder (the folder containing Data\ or the .wz files).
if defined MSCW_CLIENT echo Press Enter to use: %MSCW_CLIENT%
set "MSCW_ANSWER="
set /p "MSCW_ANSWER=Client folder: "
if defined MSCW_ANSWER set "MSCW_CLIENT=%MSCW_ANSWER:"=%"
if defined MSCW_CLIENT goto check
set /a MSCW_EMPTY+=1
if %MSCW_EMPTY% GEQ 3 (echo No client folder entered. & exit /b 1)
goto ask

:check
if exist "%MSCW_CLIENT%\" goto look
echo The folder does not exist: "%MSCW_CLIENT%"
goto retry

:look
if exist "%MSCW_CLIENT%\Data\Packs\" goto found
if exist "%MSCW_CLIENT%\Data\*.wz" goto found
if exist "%MSCW_CLIENT%\Data\Quest\" goto found
if exist "%MSCW_CLIENT%\*.wz" goto found
echo No WZ data found in: "%MSCW_CLIENT%"
echo Expected a Data\ folder with .wz files, Data\Quest or Data\Packs, or .wz files in the folder itself.
goto retry

:retry
if not defined MSCW_INTERACTIVE exit /b 1
set "MSCW_CLIENT="
goto ask

:found
echo.
echo Client folder:  "%MSCW_CLIENT%" - read only, nothing is changed there
echo Target:         data\classic-xml
echo Backup:         the previous data\classic-xml is moved to "%MSCW_WZ_BACKUP%" with a time stamp
echo This takes about 10 minutes. Restart the server afterwards.
echo.
call "%~dp0tools\java-env.bat"
if errorlevel 1 exit /b 1
pushd "%MSCW_PROJECT%" || exit /b 1
if not exist "dist\nagaclassic.jar" call "build_server.bat"
if errorlevel 1 goto failed
"%MSCW_JAVA%" -Xmx2g -cp "dist\*;lib\*" provider.wz.WzExport "%MSCW_CLIENT%" "data\classic-xml" "%MSCW_WZ_BACKUP%"
set "MSCW_EXIT=%ERRORLEVEL%"
popd
if defined MSCW_INTERACTIVE pause
exit /b %MSCW_EXIT%

:failed
popd
exit /b 1

:help
echo Usage: export_wz.bat [CLIENT_DIR] [BACKUP_DIR]
echo Exports the WZ data of CLIENT_DIR to data\classic-xml. Without CLIENT_DIR the script asks for it.
echo The previous data\classic-xml is moved to BACKUP_DIR (default ..\wz-backups) with a time stamp.
echo The client files are only read. Restart the server afterwards.
exit /b 0
