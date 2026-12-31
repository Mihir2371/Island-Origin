@echo off
setlocal
set GRADLE_VERSION=8.13
where gradle >nul 2>nul
if %ERRORLEVEL%==0 (
  gradle -p "%~dp0" %*
  exit /b %ERRORLEVEL%
)
set DIST=%USERPROFILE%\.gradle\wrapper\dists\gradle-%GRADLE_VERSION%-bin\bare-island
set GRADLE=%DIST%\gradle-%GRADLE_VERSION%\bin\gradle.bat
if not exist "%GRADLE%" (
  if not exist "%DIST%" mkdir "%DIST%"
  powershell -NoProfile -Command "Invoke-WebRequest -Uri https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip -OutFile '%DIST%\gradle.zip'; Expand-Archive -Force '%DIST%\gradle.zip' '%DIST%'; Remove-Item '%DIST%\gradle.zip'"
)
call "%GRADLE%" -p "%~dp0" %*
