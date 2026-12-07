$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Push-Location $ScriptDir
$env:JAVA_HOME = "C:\Program Files\Java\jdk-25.0.5.0.3"
./gradlew.bat build
Pop-Location