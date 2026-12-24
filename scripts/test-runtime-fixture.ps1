$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
$manifest=Get-Content "$repoRoot/.tools/runtime-images.json" -Raw|ConvertFrom-Json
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
    if(@($script:boundaries|Where-Object scanId -eq $scan).Count -gt 0){return}
    $names=@(docker ps --filter "name=reverse-fixture-$scan" --format '{{.Names}}')
    foreach($name in $names){
        $raw=docker inspect $name 2>$null
        if($LASTEXITCODE -ne 0){continue}
        $container=@($raw|ConvertFrom-Json)[0]
        if($container.Config.User -ne '10001:10001' -or !$container.HostConfig.ReadonlyRootfs -or $container.HostConfig.Privileged -or $container.HostConfig.CapDrop -notcontains 'ALL' -or $container.HostConfig.SecurityOpt -notcontains 'no-new-privileges:true'){throw 'Runtime privilege boundary failed'}
        if(@($container.Mounts|Where-Object Type -eq 'bind').Count -gt 0 -or @($container.HostConfig.PortBindings.PSObject.Properties).Count -gt 0){throw 'Runtime host mount or published port found'}
        if($container.HostConfig.Memory -le 0 -or $container.HostConfig.Memory -gt 384MB -or $container.HostConfig.NanoCpus -le 0 -or $container.HostConfig.NanoCpus -gt 1000000000){throw 'Runtime resource limit failed'}
        if(@($container.Config.Env|Where-Object {$_ -match '^(GEMINI_|GROQ_|DB_PASSWORD=|APP_BOOTSTRAP_)'}).Count -ne 0){throw 'Application credential in runtime container'}
        $networks=@($container.NetworkSettings.Networks.PSObject.Properties)
        if($networks.Count -ne 1){throw 'Runtime must use one network'}
        $network=@(docker network inspect $networks[0].Name|ConvertFrom-Json)[0]
        if(!$network.Internal){throw 'Runtime network is not internal'}
        $script:boundaries+=@{scanId=$scan;imageId=$container.Image;nonRoot=$true;readOnly=$true;noHostBindsOrPorts=$true;noAppCredentials=$true;internalNetwork=$true;memoryBytes=$container.HostConfig.Memory;nanoCpus=$container.HostConfig.NanoCpus}
        break
    }
}
function Wait-Runtime([string]$scan){
    for($attempt=0;$attempt -lt 240;$attempt++){
        $state=Invoke-RuntimeApi "scans/$scan"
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
$project=Invoke-RuntimeApi projects @{name='Synthetic runtime acceptance'}
$static=Invoke-RuntimeApi "projects/$($project.id)/scope-grants" @{fixture=$manifest.fixture;commit=$manifest.sourceCommit}
Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$static.id;profile='TRUSTED_FIXTURE'} 403
$grant=Invoke-RuntimeApi "projects/$($project.id)/scope-grants" @{fixture=$manifest.fixture;commit=$manifest.sourceCommit;executionProfile='TRUSTED_FIXTURE'}
Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_FIXTURE';command='unregistered-command-must-never-run'} 400
$runs=@()
foreach($iteration in 1..2){
    $headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
    $scan=Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_FIXTURE'}
    $repeated=Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_FIXTURE'}
    if($repeated.id -ne $scan.id){throw 'Runtime start is not idempotent'}
    $state=Wait-Runtime $scan.id
    if($state.status -ne 'COMPLETED'){throw "Runtime scan did not verify: $($state.status), $($state.error_code)"}
    $report=Invoke-RuntimeApi "scans/$($scan.id)/export"
    $runtimeFindings=@($report.findings|Where-Object {$_.evidence.issue.verificationMethod -eq 'RUNTIME'})
    if($runtimeFindings.Count -ne 1 -or $report.runtimeAttempts.Count -ne 3){throw 'Runtime finding/attempt evidence missing'}
    $observations=$runtimeFindings[0].evidence.attempts
    if($observations.REPRODUCE_1.observation.verdict -ne 'VIOLATION' -or $observations.REPRODUCE_2.observation.verdict -ne 'VIOLATION' -or $observations.CLEAN_CONTROL.observation.verdict -ne 'PASSED'){throw 'Reproduction or clean control failed'}
    $regression=Invoke-RuntimeApi "scans/$($scan.id)/runtime-regression"
    if($regression.artifact.evidence.imageId -ne $manifest.imageId -or $regression.artifact.evidence.commit -ne $manifest.sourceCommit){throw 'Regression provenance mismatch'}
    Assert-Cleaned $scan.id
    $runs+=@{scanId=$scan.id;status=$state.status;manifestHash=$state.manifest_hash;configurationFingerprint=$state.configuration_fingerprint;finding=$runtimeFindings[0];regression=$regression.artifact}
    Write-Output "Runtime reproduction/replay $iteration completed: $($scan.id)"
}
if($runs[0].regression.plan_hash -ne $runs[1].regression.plan_hash){throw 'Regression replay plan changed'}
$headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
$cancelled=Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_FIXTURE'}
$running=$false
for($attempt=0;$attempt -lt 60;$attempt++){
    $names=@(docker ps --filter "name=reverse-fixture-$($cancelled.id)" --format '{{.Names}}')
    if($names.Count -gt 0){$running=$true;break}
    Start-Sleep -Milliseconds 250
}
if(!$running){throw 'Could not exercise cancellation during an actual running fixture'}
Invoke-RuntimeApi "scans/$($cancelled.id)/cancel" @{} | Out-Null
$cancelState=Wait-Runtime $cancelled.id
if($cancelState.status -ne 'CANCELLED'){throw 'Running fixture cancellation failed'}
Assert-Cleaned $cancelled.id
$evidence=@{timestamp=[DateTimeOffset]::UtcNow.ToString('o');manifest=$manifest;runs=$runs;boundarySamples=$script:boundaries;cancellation=@{scanId=$cancelled.id;status=$cancelState.status;resourcesCleaned=$true};limitations=@('Owned synthetic fixture only','Docker trusted-fixture profile, not hardened arbitrary-code isolation','No instrumented line/branch coverage')}
$evidence|ConvertTo-Json -Depth 25|Set-Content "$repoRoot/.tools/runtime-acceptance.json"
Write-Output 'Runtime fixture acceptance passed: repeated fresh reproduction, clean control, regression replay, cancellation and cleanup.'
