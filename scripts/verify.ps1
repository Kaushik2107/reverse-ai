$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path $PSScriptRoot -Parent
Push-Location $repoRoot
try {
    if (!(Test-Path .env)) { throw 'Private .env is missing' }
    $entry = Get-Content .env | Where-Object { $_ -like 'DB_PASSWORD=*' }
    $env:DB_PASSWORD = $entry.Substring(12)
    $env:DB_URL = 'jdbc:postgresql://localhost:5432/reverse_ai_test'
    & ./scripts/maven.ps1 --batch-mode clean verify
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    Push-Location frontend
    try {
        & npm.cmd run typecheck
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        & npm.cmd run build
        exit $LASTEXITCODE
    } finally { Pop-Location }
} finally { Pop-Location }
