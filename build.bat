@echo off
setlocal
where javac >nul 2>&1
if errorlevel 1 (
  echo JDK 21 not found. Install it from https://adoptium.net then run this again.
  pause
  exit /b 1
)
where mvn >nul 2>&1
if %errorlevel%==0 (
  set MVN=mvn
) else (
  if not exist .maven\apache-maven-3.9.9\bin\mvn.cmd (
    echo Downloading Maven, one moment...
    powershell -NoProfile -Command "New-Item -ItemType Directory -Force .maven | Out-Null; [Net.ServicePointManager]::SecurityProtocol='Tls12'; Invoke-WebRequest https://archive.apache.org/dist/maven/maven-3/3.9.9/binaries/apache-maven-3.9.9-bin.zip -OutFile .maven\maven.zip; Expand-Archive .maven\maven.zip -DestinationPath .maven -Force"
  )
  set MVN=.maven\apache-maven-3.9.9\bin\mvn.cmd
)
call %MVN% -q clean package
if errorlevel 1 (
  echo BUILD FAILED. Copy the error above and send it to me.
  pause
  exit /b 1
)
echo.
echo DONE! Put target\Dismantle.jar into your server's plugins folder.
pause
