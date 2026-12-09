@echo off
set VERSION=8.9
set BASE=%USERPROFILE%\.gradle\wrapper\dists\maino-evolve\gradle-%VERSION%
set BIN=%BASE%\gradle-%VERSION%\bin\gradle.bat
if not exist "%BIN%" (
 if not exist "%BASE%" mkdir "%BASE%"
 powershell -NoProfile -ExecutionPolicy Bypass -Command "$u='https://services.gradle.org/distributions/gradle-%VERSION%-bin.zip'; Invoke-WebRequest $u -OutFile '%BASE%\gradle.zip'; Expand-Archive -Force '%BASE%\gradle.zip' '%BASE%'; Remove-Item '%BASE%\gradle.zip'"
)
call "%BIN%" %*
