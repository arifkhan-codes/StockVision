@echo off
cd /d "%~dp0"
if exist out rmdir /s /q out
javac -encoding UTF-8 -d out src\*.java
if errorlevel 1 (
  echo Build failed. Install JDK 17 or newer and add it to PATH.
  pause
  exit /b 1
)
java -cp out Main
pause
