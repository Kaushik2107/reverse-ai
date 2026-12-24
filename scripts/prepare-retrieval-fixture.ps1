$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
$target=Join-Path $repoRoot 'var/approved/retrieval'
New-Item -ItemType Directory -Force $target | Out-Null
$truth=Get-Content "$repoRoot/benchmarks/ground-truth/retrieval.json" -Raw | ConvertFrom-Json
foreach($case in $truth) {
    $class=[IO.Path]::GetFileNameWithoutExtension($case.path)
    "class $class { $($case.body) }" | Set-Content (Join-Path $target $case.path)
    "class ${class}View { int displayedCount(int displayItems) { return displayItems; } }" | Set-Content (Join-Path $target "${class}View.java")
}
git -C $target init -q
git -C $target add '*.java'
git -C $target -c user.name=Fixture -c user.email=fixture@example.invalid commit -q -m 'Synthetic retrieval corpus'
if($LASTEXITCODE -ne 0){throw 'Fixture Git commit failed'}
$commit=git -C $target rev-parse HEAD
"RETRIEVAL_FIXTURE_COMMIT=$commit" | Set-Content "$repoRoot/.tools/retrieval-fixture.env"
Write-Output "Created synthetic retrieval corpus: $($truth.Count*2) files; commit=$commit"
