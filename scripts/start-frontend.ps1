$ErrorActionPreference = 'Stop'
Push-Location "$PSScriptRoot/../frontend"
try {
  if (!(Test-Path node_modules)) {
    npm.cmd ci
    if ($LASTEXITCODE) { throw 'npm ci failed' }
  }
  npm.cmd run dev
  if ($LASTEXITCODE) { throw 'Vite failed' }
} finally { Pop-Location }
