# Connect as the project account without placing a password on the command line.
$ErrorActionPreference = 'Stop'
& "$PSScriptRoot/start-mysql.ps1"
$homeDB = Join-Path $env:LOCALAPPDATA 'Jinweilan\MySQL84'
$oldPassword = $env:MYSQL_PWD
try {
  $env:MYSQL_PWD = (Import-Clixml "$homeDB\app.xml").GetNetworkCredential().Password
  & "$homeDB\mysql-8.4.10-winx64\bin\mysql.exe" --no-defaults --host=127.0.0.1 --port=3306 --ssl-mode=REQUIRED --user=jinweilan --database=jinweilan
  if ($LASTEXITCODE) { throw 'MySQL client failed' }
} finally {
  $env:MYSQL_PWD = $oldPassword
}
