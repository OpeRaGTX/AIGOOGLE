@echo off
set "JAVA_HOME=D:\local mode\.jdk\jdk-25.0.5+8"
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "GRADLE_USER_HOME=D:\local mode\.gradle"

cd /d "D:\local mode\minecraft\mods\hearthholm"

echo Running client game test with %1...
set "%1=1"
call gradlew.bat runClientGameTest -Dfabric.gameTests.report=true --no-daemon
if %ERRORLEVEL% neq 0 (
    echo Test failed with code %ERRORLEVEL%
    exit /b %ERRORLEVEL%
)
echo Test succeeded!
