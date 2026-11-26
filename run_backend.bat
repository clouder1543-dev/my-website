@echo off

cd /d "%~dp0"

if exist "twilio.env.bat" (
    echo Loading Twilio environment from twilio.env.bat
    call "twilio.env.bat"
)

if exist "mysql.env.bat" (
    echo Loading MySQL environment from mysql.env.bat
    call "mysql.env.bat"
)

if exist "smtp.env.bat" (
    echo Loading SMTP environment from smtp.env.bat
    call "smtp.env.bat"
) else if exist "email.env.bat" (
    echo Loading SMTP environment from email.env.bat
    call "email.env.bat"
)

if not defined HOSPITAL_PORT set HOSPITAL_PORT=8081

call mvn -q -DskipTests package

if errorlevel 1 (
    echo Backend build failed. Check Maven output and MySQL Connector/J download access.
    pause
    exit /b 1
)

echo Starting Hospital backend on port %HOSPITAL_PORT%...
java -jar target\hospital-backend.jar