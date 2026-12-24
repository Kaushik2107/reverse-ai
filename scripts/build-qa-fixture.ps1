$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
# This target is built only inside Docker. Never add it to the host Maven reactor.
$source=Join-Path $repoRoot 'var/approved/qa_booking'
$marker=Join-Path $source '.reverse-owned-fixture'
if(Test-Path -LiteralPath $source){
    if(!(Test-Path -LiteralPath $marker) -or (Get-Content $marker -Raw).Trim() -ne 'booking-qa-v1'){throw 'Refusing to overwrite unrelated fixture directory'}
}else{New-Item -ItemType Directory -Path $source|Out-Null;'booking-qa-v1'|Set-Content $marker}
Copy-Item "$repoRoot/fixtures/qa/*" $source -Recurse -Force
Copy-Item "$repoRoot/fixtures/qa/.dockerignore" $source -Force
git -C $source init -q
git -C $source add .
if($LASTEXITCODE -ne 0){throw 'Cannot stage owned fixture snapshot'}
if(git -C $source status --porcelain){
    git -C $source -c user.name=Fixture -c user.email=fixture@example.invalid commit -q -m 'Owned synthetic QA snapshot'
    if($LASTEXITCODE -ne 0){throw 'Cannot pin owned fixture snapshot'}
}
$commit=git -C $source rev-parse HEAD
docker build --progress plain --target qa --label "ai.reverse.source-commit=$commit" --tag reverse-ai/qa-fixture:local $source *> "$repoRoot/.tools/qa-fixture-build.log"
if($LASTEXITCODE -ne 0){throw 'QA fixture Docker build failed; see .tools/qa-fixture-build.log'}
$image=docker image inspect reverse-ai/qa-fixture:local --format '{{.Id}}'
if($LASTEXITCODE -ne 0 -or $image -notmatch '^sha256:[0-9a-f]{64}$'){throw 'Cannot resolve QA image'}
@{fixture='qa_booking';sourceCommit=$commit;imageId=$image;proxyImageId='sha256:5d3dae09bc185dcc5ff6cf43abf6062a4a720aff0c4306a471e773acdcd107aa';policy='TRUSTED_FIXTURE_V1';capability='booking.qa.v1'}|ConvertTo-Json|Set-Content "$repoRoot/.tools/qa-images.json"
Write-Output 'Owned QA fixture built; acceptance has not yet run.'
