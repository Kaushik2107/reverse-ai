$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
$target=Join-Path $repoRoot 'var/approved/languages_demo'
$marker=Join-Path $target '.reverse-owned-fixture'
if(Test-Path -LiteralPath $target){if(!(Test-Path $marker) -or (Get-Content $marker -Raw).Trim() -ne 'languages-v1'){throw 'Refusing unrelated fixture directory'}}else{New-Item -ItemType Directory $target|Out-Null;'languages-v1'|Set-Content $marker}
# Restore only the previously generated rename; no unrelated/user directory is accepted.
if(Test-Path -LiteralPath "$target/renamed.js"){Remove-Item -LiteralPath "$target/renamed.js"}
Copy-Item "$repoRoot/fixtures/languages/*" $target -Force
git -C $target init -q
git -C $target add .
if(git -C $target status --porcelain){git -C $target -c user.name=Fixture -c user.email=fixture@example.invalid commit -q -m 'Owned language source snapshot';if($LASTEXITCODE -ne 0){throw 'Could not pin source'}}
$initial=git -C $target rev-parse HEAD
[IO.File]::WriteAllText("$target/helper.ts",'export function helper(): number { return 2; }',[Text.UTF8Encoding]::new($false))
Move-Item -LiteralPath "$target/quantity.js" -Destination "$target/renamed.js"
Remove-Item -LiteralPath "$target/service.py"
git -C $target add .
git -C $target -c user.name=Fixture -c user.email=fixture@example.invalid commit -q -m 'Owned language incremental source snapshot'
if($LASTEXITCODE -ne 0){throw 'Could not pin incremental source'}
$next=git -C $target rev-parse HEAD
@{fixture='languages_demo';initialCommit=$initial;incrementalCommit=$next}|ConvertTo-Json|Set-Content "$repoRoot/.tools/language-fixture.json"
Write-Host 'Prepared pinned language snapshots; target code was not executed.'
