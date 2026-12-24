param([switch]$Web)
$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
$fixture='runtime_booking'
$target=Join-Path $repoRoot "var/approved/$fixture"
$marker=Join-Path $target '.reverse-owned-fixture'
if(Test-Path -LiteralPath $target){
    if(!(Test-Path -LiteralPath $marker) -or (Get-Content $marker -Raw).Trim() -ne 'booking-v1'){throw 'Refusing to overwrite an unrelated fixture directory'}
}else{New-Item -ItemType Directory -Path $target | Out-Null;'booking-v1'|Set-Content $marker}
Copy-Item "$repoRoot/fixtures/runtime/*" $target -Recurse -Force
Copy-Item "$repoRoot/fixtures/runtime/.dockerignore" $target -Force
git -C $target init -q
git -C $target add .
$changes=git -C $target status --porcelain
if($changes){git -C $target -c user.name=Fixture -c user.email=fixture@example.invalid commit -q -m 'Owned synthetic runtime snapshot';if($LASTEXITCODE -ne 0){throw 'Could not pin runtime fixture'}}
$commit=git -C $target rev-parse HEAD
docker build --progress plain --target fixture --label "ai.reverse.source-commit=$commit" --tag reverse-ai/booking-fixture:local $target *> "$repoRoot/.tools/runtime-fixture-build.log"
if($LASTEXITCODE -ne 0){throw 'Isolated fixture build failed; see .tools/runtime-fixture-build.log'}
$image=docker image inspect reverse-ai/booking-fixture:local --format '{{.Id}}'
if($LASTEXITCODE -ne 0 -or $image -notmatch '^sha256:[0-9a-f]{64}$'){throw 'Could not resolve built fixture image'}
$manifest=@{fixture=$fixture;sourceCommit=$commit;imageId=$image;capability='booking.quantity.v1';policy='TRUSTED_FIXTURE_V1';toolVersion='rest-assured/7.0.1'}
if($Web){
    $browser=docker image inspect reverse-ai/browser-probe:local --format '{{.Id}}'
    if($LASTEXITCODE -ne 0 -or $browser -notmatch '^sha256:[0-9a-f]{64}$'){throw 'Build the pinned browser probe image first'}
    docker build --progress plain --target advisory --label "ai.reverse.source-commit=$commit" --tag reverse-ai/advisory-probe:local $target *> "$repoRoot/.tools/advisory-probe-build.log"
    if($LASTEXITCODE -ne 0){throw 'Dependency analysis image or database build failed'}
    $advisory=docker image inspect reverse-ai/advisory-probe:local --format '{{.Id}}'
    if($LASTEXITCODE -ne 0 -or $advisory -notmatch '^sha256:[0-9a-f]{64}$'){throw 'Could not resolve advisory image'}
    $manifest.browserImageId=$browser;$manifest.advisoryImageId=$advisory
}
$temporary=Join-Path $repoRoot '.tools/runtime-images.json.tmp'
$manifest|ConvertTo-Json|Set-Content $temporary
Move-Item -LiteralPath $temporary -Destination "$repoRoot/.tools/runtime-images.json" -Force
Write-Output "Trusted runtime fixture built inside Docker: commit=$commit; image=$image"
