# Use only for a database that originally applied V3__manual_portfolio_plan.sql.
# Keep Flyway validation enabled and never change the recorded V3 checksum.
$ErrorActionPreference = 'Stop'
$db = Join-Path (Split-Path $PSScriptRoot) 'backend/src/main/resources/db'
$dest = Join-Path (Split-Path $PSScriptRoot) '.local/portfolio-v3-migrations'
New-Item -ItemType Directory -Force -Path $dest | Out-Null
Copy-Item -LiteralPath "$db/legacy-portfolio/V3__manual_portfolio_plan.sql" -Destination $dest
foreach ($script in Get-ChildItem -LiteralPath "$db/migration" -File -Filter '*.sql') {
    $name = $script.Name.Replace('V3__phase2_trade_order_foundation.sql', 'V3_1__phase2_trade_order_foundation.sql')
    Copy-Item -LiteralPath $script.FullName -Destination (Join-Path $dest $name)
}
"filesystem:$($dest.Replace('\','/'))"
