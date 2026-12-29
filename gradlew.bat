@echo off
setlocal
set VERSION=9.8.1
set SHA256=dce76f55f8e251a3a1f130eb120f30b3d271de2b76c9b0729d316b5a1b6dc01f
set BASE=%USERPROFILE%\.gradle\wrapper\dists\maino-evolve\gradle-%VERSION%
set BIN=%BASE%\gradle-%VERSION%\bin\gradle.bat
if not exist "%BIN%" (
 if not exist "%BASE%" mkdir "%BASE%"
 powershell -NoProfile -ExecutionPolicy Bypass -Command "$u='https://services.gradle.org/distributions/gradle-%VERSION%-bin.zip'; Invoke-WebRequest $u -OutFile '%BASE%\gradle.zip'; $actual=(Get-FileHash -Algorithm SHA256 -LiteralPath '%BASE%\gradle.zip').Hash.ToLowerInvariant(); if ($actual -ne '%SHA256%') { Remove-Item -Force '%BASE%\gradle.zip'; Write-Error 'Gradle distribution SHA-256 mismatch; refusing to execute unverified Gradle.'; exit 1 }; Expand-Archive -Force '%BASE%\gradle.zip' '%BASE%'; Remove-Item -Force '%BASE%\gradle.zip'"
 if errorlevel 1 exit /b 1
)
call "%BIN%" %*
exit /b %ERRORLEVEL%
