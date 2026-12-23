param([switch]$LegacyPortfolioV3)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$localJava = Join-Path $root '.local/jdk21.0.13_1'
if (Test-Path "$localJava/bin/java.exe") { $env:JAVA_HOME = $localJava }
$localCredential = Join-Path $env:LOCALAPPDATA 'Jinweilan\MySQL84\app.xml'
$useLocal = !$env:DB_PASSWORD -and !$env:DB_URL -and !$env:DB_USER -and
  (!$env:SPRING_PROFILES_ACTIVE -or $env:SPRING_PROFILES_ACTIVE -eq 'dev')
if ($useLocal -and (Test-Path $localCredential)) {
  & "$PSScriptRoot/start-mysql.ps1"
  $demoFile = Join-Path $env:LOCALAPPDATA 'Jinweilan\MySQL84\demo.xml'
  if (!(Test-Path $demoFile)) {
    $users = foreach ($name in 'advisor','trader') {
      [pscredential]::new($name,(ConvertTo-SecureString ([guid]::NewGuid().ToString('N')) -AsPlainText -Force))
    }
    $users | Export-Clixml $demoFile
  }
  foreach ($user in (Import-Clixml $demoFile)) {
    Set-Item "Env:DEMO_$($user.UserName.ToUpperInvariant())" ($user.GetNetworkCredential().Password)
  }
  if ($env:JWL_DISABLE_SHORTCUTS -ne "1") { $env:JWL_LOCAL_PIN = "123456" }
  $credential = Import-Clixml $localCredential
  $env:DB_PASSWORD = $credential.GetNetworkCredential().Password
  $env:DB_USER = $credential.UserName
  $env:DB_URL = 'jdbc:mysql://127.0.0.1:3306/jinweilan?sslMode=REQUIRED&connectionTimeZone=UTC'
} elseif (!$env:DB_PASSWORD) {
  throw 'Set DB_PASSWORD for custom connections. See docs/development/ENVIRONMENT.md'
}
$originalLocations = $env:SPRING_FLYWAY_LOCATIONS
Push-Location "$root/backend"
try {
  if ($LegacyPortfolioV3) {
    $env:SPRING_FLYWAY_LOCATIONS = & "$PSScriptRoot/portfolio-v3-location.ps1"
  }
  .\mvnw.cmd spring-boot:run
  if ($LASTEXITCODE) { throw 'Spring Boot failed' }
} finally {
  if ($LegacyPortfolioV3) { $env:SPRING_FLYWAY_LOCATIONS = $originalLocations }
  Pop-Location
  if ($useLocal) {
    $env:JWL_LOCAL_PIN = $null
    $env:DEMO_ADVISOR = $null
    $env:DEMO_TRADER = $null
    $env:DB_PASSWORD = $null
    $env:DB_USER = $null
    $env:DB_URL = $null
  }
}
