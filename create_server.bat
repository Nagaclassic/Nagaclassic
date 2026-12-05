@echo off
@title NagaClassic's settings creator
cd /d "%~dp0"
set CLASSPATH=.;dist\*;dist\lib\*;lib\*
java -Xmx1g net.server.CreateSettings %*
pause