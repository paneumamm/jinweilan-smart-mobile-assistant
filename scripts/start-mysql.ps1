$ErrorActionPreference = 'Stop'
$homeDB = Join-Path $env:LOCALAPPDATA 'Jinweilan\MySQL84'
$server = Join-Path $homeDB 'mysql-8.4.10-winx64\bin\mysqld.exe'
$config = Join-Path $homeDB 'my.ini'
if (!(Test-Path $server) -or !(Test-Path $config)) {
  throw 'Local MySQL installation missing. See docs/development/ENVIRONMENT.md'
}
function Test-JinweilanListener {
  $tcp = New-Object Net.Sockets.TcpClient
  try { $tcp.Connect('127.0.0.1',3306); return $true }
  catch { return $false }
  finally { $tcp.Dispose() }
}
if (!(Test-JinweilanListener)) {
  if (!(Get-Process mysqld -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $server })) {
    Start-Process -FilePath $server -ArgumentList ('--defaults-file="' + $config + '"') -WorkingDirectory $homeDB -WindowStyle Hidden
  }
  for ($i=0; $i -lt 40 -and !(Test-JinweilanListener); $i++) { Start-Sleep -Milliseconds 500 }
}
if (!(Test-JinweilanListener)) { throw "MySQL startup failed. Check $homeDB\mysql.err" }
if (!(Get-Process mysqld -ErrorAction SilentlyContinue | Where-Object { $_.Path -eq $server })) {
  throw 'Port 3306 occupied by another instance.'
}
