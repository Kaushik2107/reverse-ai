$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
docker build --progress plain -t reverse-ai/source-parsers:local "$repoRoot/tools/source-parsers" *> "$repoRoot/.tools/source-parsers-build.log"
if($LASTEXITCODE -ne 0){throw 'Owned parser image build failed'}
$image=docker image inspect reverse-ai/source-parsers:local --format '{{.Id}}'
if($LASTEXITCODE -ne 0 -or $image -notmatch '^sha256:[0-9a-f]{64}$'){throw 'Cannot resolve parser image'}
@{imageId=$image;tool='source-parsers-v1';babel='8.1.9';python='3.14.3'}|ConvertTo-Json|Set-Content "$repoRoot/.tools/parser-image.json"
Write-Host 'Built isolated source parsers. Runtime target execution remains disabled.'
