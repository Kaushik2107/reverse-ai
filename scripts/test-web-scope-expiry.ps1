param([ValidateSet('TRUSTED_WEB','TRUSTED_QA')][string]$Profile='TRUSTED_WEB')
$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
$kind=if($Profile -eq 'TRUSTED_QA'){'qa'}else{'web'}
$manifestPath=if($Profile -eq 'TRUSTED_QA'){'qa-images.json'}else{'runtime-images.json'}
$manifest=Get-Content "$repoRoot/.tools/$manifestPath" -Raw|ConvertFrom-Json
Get-Content "$repoRoot/.env" | ForEach-Object {if($_ -match '^([A-Z_]+)=(.*)$'){[Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')}}
$auth=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($env:APP_BOOTSTRAP_USERNAME+':'+$env:APP_BOOTSTRAP_PASSWORD))
$session=Invoke-RestMethod http://127.0.0.1:8080/api/v1/session -Headers @{Authorization="Basic $auth"} -SessionVariable browserSession
$headers=@{Authorization="Basic $auth";'X-CSRF-TOKEN'=$session.csrf.token;'Idempotency-Key'=[Guid]::NewGuid().ToString()}
function Invoke-RuntimeApi([string]$path,$body=$null,[int]$expected=0){
    $parameters=@{Uri="http://127.0.0.1:8080/api/v1/$path";Headers=$headers;WebSession=$browserSession;TimeoutSec=20;SkipHttpErrorCheck=$true}
    if($null -ne $body){$parameters.Method='Post';$parameters.ContentType='application/json';$parameters.Body=($body|ConvertTo-Json -Depth 8 -Compress)}
    $response=Invoke-WebRequest @parameters
    if($expected -gt 0){if($response.StatusCode -ne $expected){throw "Expected HTTP $expected; observed $($response.StatusCode)"};return}
    if($response.StatusCode -ge 400){throw "Runtime acceptance HTTP $($response.StatusCode)"}
    return $response.Content|ConvertFrom-Json
}
$script:boundaries=@()
function Inspect-RuntimeBoundary([string]$scan){
    $names=@(docker ps --filter "name=reverse-fixture-$scan" --format '{{.Names}}')
    foreach($name in $names){
        $raw=docker inspect $name 2>$null
        if($LASTEXITCODE -ne 0){continue}
        $container=@($raw|ConvertFrom-Json)[0]
        $role=([string]$container.Config.Labels.'ai.reverse.fixture')+':'+$name.EndsWith('-probe')
        if(@($script:boundaries|Where-Object {$_.scanId -eq $scan -and $_.role -eq $role}).Count -gt 0){continue}
        if($container.Config.User -ne '10001:10001' -or !$container.HostConfig.ReadonlyRootfs -or $container.HostConfig.Privileged -or $container.HostConfig.CapDrop -notcontains 'ALL' -or $container.HostConfig.SecurityOpt -notcontains 'no-new-privileges:true'){throw 'Runtime privilege boundary failed'}
        if(@($container.Mounts|Where-Object Type -eq 'bind').Count -gt 0 -or @($container.HostConfig.PortBindings.PSObject.Properties).Count -gt 0){throw 'Runtime host mount or published port found'}
        if($container.HostConfig.Memory -le 0 -or $container.HostConfig.Memory -gt 512MB -or $container.HostConfig.NanoCpus -le 0 -or $container.HostConfig.NanoCpus -gt 1000000000){throw 'Runtime resource limit failed'}
        if(@($container.Config.Env|Where-Object {$_ -match '^(GEMINI_|GROQ_|DB_PASSWORD=|APP_BOOTSTRAP_)'}).Count -ne 0){throw 'Application credential in runtime container'}
        $networks=@($container.NetworkSettings.Networks.PSObject.Properties)
        if($networks.Count -ne 1){throw 'Runtime must use one network'}
        $network=@(docker network inspect $networks[0].Name|ConvertFrom-Json)[0]
        if(!$network.Internal -and !($container.HostConfig.NetworkMode -eq 'none' -and $container.Config.Labels.'ai.reverse.fixture' -eq 'booking-advisory-v1')){throw 'Runtime network is not isolated'}
        $script:boundaries+=@{scanId=$scan;role=$role;imageId=$container.Image;nonRoot=$true;readOnly=$true;noHostBindsOrPorts=$true;noAppCredentials=$true;isolatedNetwork=$true;networkMode=$container.HostConfig.NetworkMode;memoryBytes=$container.HostConfig.Memory;nanoCpus=$container.HostConfig.NanoCpus}
        break
    }
}
function Wait-Runtime([string]$scan){
    $lastPhase=''
    for($attempt=0;$attempt -lt 900;$attempt++){
        $state=Invoke-RuntimeApi "scans/$scan"
        if($state.status -ne $lastPhase){Write-Host "Owned web scan $scan : $($state.status)";$lastPhase=$state.status}
        Inspect-RuntimeBoundary $scan
        if($state.status -in @('COMPLETED','PARTIAL','FAILED','CANCELLED')){return $state}
        Start-Sleep -Milliseconds 500
    }
    throw 'Runtime scan did not reach a terminal state within acceptance deadline'
}
function Assert-Cleaned([string]$scan){
    $containers=@(docker ps -a --filter "name=reverse-fixture-$scan" --format '{{.Names}}')
    $networks=@(docker network ls --filter "name=reverse-fixture-$scan" --format '{{.Name}}')
    if($containers.Count -ne 0 -or $networks.Count -ne 0){throw 'Runtime cleanup left resources'}
}
$project=Invoke-RuntimeApi projects @{name="Owned $kind expiry acceptance"}
$grant=Invoke-RuntimeApi "projects/$($project.id)/scope-grants" @{fixture=$manifest.fixture;commit=$manifest.sourceCommit;executionProfile=$Profile}
$headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
$scan=Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile=$Profile}
$running=$false
for($attempt=0;$attempt -lt 80;$attempt++){
    if(@(docker ps --filter "name=reverse-fixture-$($scan.id)" --format '{{.Names}}').Count -gt 0){$running=$true;break}
    Start-Sleep -Milliseconds 250
}
if(!$running){throw 'No active owned fixture to exercise scope expiry'}
$database=docker compose exec -T postgres psql -U reverse_ai -d reverse_ai_e2e -Atc 'select current_database()'
if($LASTEXITCODE -ne 0 -or $database.Trim() -ne 'reverse_ai_e2e'){throw 'Expiry test refuses any database except disposable reverse_ai_e2e'}
$grantId=[Guid]$grant.id
$updated=docker compose exec -T postgres psql -U reverse_ai -d reverse_ai_e2e -Atc "update scope_grants set expires_at=now()-interval '1 second' where id='$grantId'::uuid"
if($LASTEXITCODE -ne 0){throw 'Could not expire the synthetic test grant'}
$state=Wait-Runtime $scan.id
if($state.status -notin @('PARTIAL','FAILED') -or $state.error_code -notin @('SCOPE_DENIED','WEB_SCOPE_OR_CANCELLED','QA_SCOPE_OR_CANCELLED')){throw 'Expired execution scope was not denied'}
Assert-Cleaned $scan.id
$report=Invoke-RuntimeApi "scans/$($scan.id)/export"
if(@($report.findings|Where-Object {$_.evidence.issue.status -eq 'VERIFIED'}).Count -gt 0){throw 'Expiry produced an unsupported verified finding'}
$headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile=$Profile} 403
@{timestamp=[DateTimeOffset]::UtcNow.ToString('o');scanId=$scan.id;status=$state.status;errorCode=$state.error_code;resourcesCleaned=$true;verifiedFindings=0;newStartDenied=403;scope='Synthetic disposable E2E grant only'}|ConvertTo-Json|Set-Content "$repoRoot/.tools/$kind-scope-expiry.json"
Write-Host 'Active scope expiry denied execution, cleaned resources, preserved inconclusive state and blocked a new start.'
