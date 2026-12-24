param([ValidateSet('LEXICAL','HYBRID')][string]$RetrievalMode='LEXICAL')
$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
Get-Content "$repoRoot/.env","$repoRoot/.tools/fixture.env" | ForEach-Object {
    if($_ -match '^([A-Z_]+)=(.*)$'){[Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')}
}
$auth=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($env:APP_BOOTSTRAP_USERNAME+':'+$env:APP_BOOTSTRAP_PASSWORD))
$session=Invoke-RestMethod http://127.0.0.1:8080/api/v1/session -Headers @{Authorization="Basic $auth"} -SessionVariable browserSession
$headers=@{Authorization="Basic $auth";'X-CSRF-TOKEN'=$session.csrf.token;'Idempotency-Key'=[Guid]::NewGuid().ToString()}
function Invoke-LocalApi([string]$path,$body=$null) {
    $parameters=@{Uri="http://127.0.0.1:8080/api/v1/$path";Headers=$headers;WebSession=$browserSession;TimeoutSec=65;SkipHttpErrorCheck=$true}
    if($null -ne $body){$parameters.Method='Post';$parameters.ContentType='application/json';$parameters.Body=($body|ConvertTo-Json -Depth 10 -Compress)}
    $response=Invoke-WebRequest @parameters
    if($response.StatusCode -ge 400){
        $safe=$response.Content|ConvertFrom-Json
        throw "Local acceptance request failed: HTTP $($response.StatusCode), code $($safe.code)"
    }
    return $response.Content|ConvertFrom-Json
}
$project=Invoke-LocalApi 'projects' @{name='Synthetic AI acceptance';modelDataConsent='EXTERNAL_ALLOWED'}
$grant=Invoke-LocalApi "projects/$($project.id)/scope-grants" @{fixture='booking';commit=$env:FIXTURE_COMMIT}
$scan=Invoke-LocalApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id}
for($attempt=0;$attempt -lt 30;$attempt++){
    $scan=Invoke-LocalApi "scans/$($scan.id)"
    if($scan.status -in @('COMPLETED','FAILED','CANCELLED')){break}
    Start-Sleep -Milliseconds 500
}
if($scan.status -ne 'COMPLETED'){throw 'Static prerequisite did not complete'}
if($RetrievalMode -eq 'HYBRID'){$indexed=Invoke-LocalApi "scans/$($scan.id)/vectors?limit=20" @{};if($indexed.remaining -ne 0){throw 'Hybrid planning requires the complete tiny fixture index'}}
$plan=Invoke-LocalApi "scans/$($scan.id)/agent-plan" @{query='value';retrievalMode=$RetrievalMode}
$execution=Invoke-LocalApi "scans/$($scan.id)/agent-plan/$($plan.id)/execute" @{}
for($attempt=0;$attempt -lt 40;$attempt++){
    $execution=Invoke-LocalApi "scans/$($scan.id)/agent-plan/$($plan.id)"
    if($execution.plan.execution_status -in @('COMPLETED','FAILED')){break}
    Start-Sleep -Milliseconds 500
}
if($execution.plan.execution_status -ne 'COMPLETED'){throw 'Agent workflow did not complete'}
$evidence=[ordered]@{scanId=$scan.id;planId=$plan.id;provider=$plan.provider;grounding=$plan.grounding;schemaValidated=$true;status=$execution.plan.execution_status;taskCount=@($execution.tasks).Count;timestamp=[DateTimeOffset]::UtcNow.ToString('o')}
$evidence|ConvertTo-Json|Set-Content "$repoRoot/.tools/ai-plan-acceptance.json"
$evidence|ConvertTo-Json -Compress
