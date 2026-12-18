$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$localJava = Join-Path $root '.local/jdk21.0.13_1'
if (Test-Path "$localJava/bin/java.exe") { $env:JAVA_HOME = $localJava }
& "$PSScriptRoot/start-mysql.ps1"
$credential = Import-Clixml "$env:LOCALAPPDATA\Jinweilan\MySQL84\test.xml"
Push-Location "$root/backend"
try {
  $env:TEST_DB_URL='jdbc:mysql://127.0.0.1:3306/jinweilan_test?sslMode=REQUIRED&connectionTimeZone=UTC'
  $env:TEST_DB_USER=$credential.UserName
  $env:TEST_DB_PASSWORD=$credential.GetNetworkCredential().Password
  .\mvnw.cmd verify
  if ($LASTEXITCODE) { throw 'Verification failed' }
} finally {
  $env:TEST_DB_PASSWORD=$null
  $env:TEST_DB_USER=$null
  $env:TEST_DB_URL=$null
  Pop-Location
}
