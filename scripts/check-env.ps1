$root = Split-Path $PSScriptRoot
$localJava = Join-Path $root '.local/jdk21.0.13_1'
if (Test-Path "$localJava/bin/java.exe") { $env:JAVA_HOME = $localJava }
if ($env:JAVA_HOME) { $env:Path = "$env:JAVA_HOME\bin;$env:Path" }
$mysqlBin = Join-Path $env:LOCALAPPDATA 'Jinweilan\MySQL84\mysql-8.4.10-winx64\bin'
if (Test-Path $mysqlBin) { $env:Path = "$mysqlBin;$env:Path" }
$localMaven = Join-Path $root '.local\apache-maven-3.9.11\bin'
if (Test-Path $localMaven) { $env:Path = "$localMaven;$env:Path" }
foreach ($name in 'java','javac','node','npm.cmd','git','mysql','mvn.cmd') {
  if (Get-Command $name -ErrorAction SilentlyContinue) { & $name --version }
  else { Write-Warning "$name missing from PATH" }
}
Push-Location "$root/backend"
try { .\mvnw.cmd -v } finally { Pop-Location }

