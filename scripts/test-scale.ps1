param([string]$Report='benchmarks/results/scale-2026-12-25.json')
$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
Push-Location $repoRoot
try{
    $entry=Get-Content .env|Where-Object {$_ -like 'DB_PASSWORD=*'}
    $env:DB_PASSWORD=$entry.Substring(12);$env:DB_URL='jdbc:postgresql://localhost:5432/reverse_ai_test'
    foreach($size in @(1000,10000,50000)){
        & ./scripts/maven.ps1 -pl control-api -am test '-Dtest=ScaleIndexAcceptanceIT' "-Dscale.files=$size" "-Dscale.output=$repoRoot/.tools/scale-$size.json" '-DargLine=-Xmx512m' '-Dsurefire.failIfNoSpecifiedTests=false' *> ".tools/m6-scale-$size.log"
        if($LASTEXITCODE -ne 0){throw "$size-file acceptance failed; inspect .tools/m6-scale-$size.log"}
        Write-Host "Actual $size-file index gate passed"
    }
    python benchmarks/eval/summarize_scale.py --output $Report
    if($LASTEXITCODE -ne 0){throw 'Scale summary failed'}
}finally{Pop-Location}
