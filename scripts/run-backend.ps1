param([ValidateSet('reverse_ai','reverse_ai_e2e')][string]$Database='reverse_ai',[switch]$Bootstrap,[switch]$RuntimeFixtures,[switch]$Languages)
$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
. "$PSScriptRoot/environment.ps1"
if(!(Test-Path -LiteralPath "$repoRoot/.env")){throw 'Create a private .env before starting the backend'}
Get-Content "$repoRoot/.env" | ForEach-Object {if($_ -match '^([A-Z_]+)=(.*)$'){[Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')}}
$env:DB_URL="jdbc:postgresql://localhost:5432/$Database"
$jdk='C:/Program Files/Java/jdk-23'
if(!(Test-Path -LiteralPath "$jdk/bin/java.exe")){throw 'Java 23 is required; update the local JDK path in this script if needed'}
Push-Location $repoRoot
try {
    & "$jdk/bin/java.exe" '-Xmx512m' "-Dapp.bootstrap.enabled=$($Bootstrap.ToString().ToLowerInvariant())" "-Dapp.languages.enabled=$($Languages.ToString().ToLowerInvariant())" "-Dapp.languages.manifest=$repoRoot/.tools/parser-image.json" "-Dapp.runtime-fixture.enabled=$($RuntimeFixtures.ToString().ToLowerInvariant())" "-Dapp.runtime-fixture.manifest=$repoRoot/.tools/runtime-images.json" '-Dapp.temporal.enabled=true' "-Dapp.fixture-root=$repoRoot/var/approved" -jar control-api/target/control-api-0.1.0-SNAPSHOT.jar
    exit $LASTEXITCODE
} finally {Pop-Location}
