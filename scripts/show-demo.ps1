$path = Join-Path $env:LOCALAPPDATA 'Jinweilan\MySQL84\demo.xml'
if (!(Test-Path $path)) { throw 'Start backend first.' }
Write-Host 'Local teaching accounts only. Do not share or record these passwords.'
foreach ($user in (Import-Clixml $path)) {
  Write-Host $user.UserName $user.GetNetworkCredential().Password
}
