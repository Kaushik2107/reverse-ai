$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
$manifest=Get-Content "$repoRoot/.tools/qa-images.json" -Raw|ConvertFrom-Json
Get-Content "$repoRoot/.env"|ForEach-Object{if($_ -match '^([A-Z_]+)=(.*)$'){[Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')}}
$auth=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($env:APP_BOOTSTRAP_USERNAME+':'+$env:APP_BOOTSTRAP_PASSWORD))
$session=Invoke-RestMethod http://127.0.0.1:8080/api/v1/session -Headers @{Authorization="Basic $auth"} -SessionVariable browserSession
$headers=@{Authorization="Basic $auth";'X-CSRF-TOKEN'=$session.csrf.token;'Idempotency-Key'=[Guid]::NewGuid().ToString()}
function Api([string]$Path,$Body=$null,[int]$Expected=0){
    $parameters=@{Uri="http://127.0.0.1:8080/api/v1/$Path";Headers=$headers;WebSession=$browserSession;TimeoutSec=20;SkipHttpErrorCheck=$true}
    if($null -ne $Body){$parameters.Method='Post';$parameters.ContentType='application/json';$parameters.Body=($Body|ConvertTo-Json -Depth 8 -Compress)}
    $response=Invoke-WebRequest @parameters
    if($Expected -gt 0){if($response.StatusCode -ne $Expected){throw "Expected HTTP $Expected; observed $($response.StatusCode)"};return}
    if($response.StatusCode -ge 400){throw "QA acceptance HTTP $($response.StatusCode)"}
    return $response.Content|ConvertFrom-Json
}
function Cleaned([string]$Scan){
    $containers=@(docker ps -a --filter "name=reverse-fixture-$Scan" --format '{{.Names}}')
    $networks=@(docker network ls --filter "name=reverse-fixture-$Scan" --format '{{.Name}}')
    if($containers.Count -ne 0 -or $networks.Count -ne 0){throw 'QA scan cleanup left resources'}
}
$script:boundaries=@()
function Sample-Boundaries([string]$Scan){
    foreach($name in @(docker ps --filter "name=reverse-fixture-$Scan" --format '{{.Names}}')){
        $raw=docker inspect $name 2>$null;if($LASTEXITCODE -ne 0){continue}
        $object=@($raw|ConvertFrom-Json)[0];$role=($name -split '-')[-1]
        if(@($script:boundaries|Where-Object {$_.scanId -eq $Scan -and $_.role -eq $role}).Count -gt 0){continue}
        if($object.Config.User -ne '10001:10001' -or !$object.HostConfig.ReadonlyRootfs -or $object.HostConfig.Privileged -or $object.HostConfig.CapDrop -notcontains 'ALL' -or $object.HostConfig.SecurityOpt -notcontains 'no-new-privileges:true'){throw 'QA privilege boundary failed'}
        if(@($object.Mounts|Where-Object Type -eq 'bind').Count -ne 0 -or @($object.HostConfig.PortBindings.PSObject.Properties).Count -ne 0){throw 'QA host boundary failed'}
        if($object.HostConfig.Memory -le 0 -or $object.HostConfig.Memory -gt 512MB -or $object.HostConfig.NanoCpus -le 0 -or $object.HostConfig.NanoCpus -gt 1000000000){throw 'QA resource boundary failed'}
        if(@($object.Config.Env|Where-Object {$_ -match '^(GEMINI_|GROQ_|DB_PASSWORD=|APP_BOOTSTRAP_)'}).Count -ne 0){throw 'QA credential boundary failed'}
        $networks=@($object.NetworkSettings.Networks.PSObject.Properties);if($networks.Count -ne 1){throw 'QA network boundary failed'}
        $network=@(docker network inspect $networks[0].Name|ConvertFrom-Json)[0];if(!$network.Internal){throw 'QA network is not internal'}
        $script:boundaries+=@{scanId=$Scan;role=$role;imageId=$object.Image;nonRoot=$true;readOnly=$true;noHostBindsOrPorts=$true;noAppCredentials=$true;internalNetwork=$true;memoryBytes=$object.HostConfig.Memory;nanoCpus=$object.HostConfig.NanoCpus}
    }
}
function Wait-Scan([string]$Scan){
    $previous=''
    for($attempt=0;$attempt -lt 600;$attempt++){
        $state=Api "scans/$Scan";Sample-Boundaries $Scan
        if($state.status -ne $previous){Write-Host "QA scan $Scan : $($state.status)";$previous=$state.status}
        if($state.status -in @('COMPLETED','PARTIAL','FAILED','CANCELLED')){return $state}
        Start-Sleep -Milliseconds 500
    }
    throw 'QA scan acceptance deadline exceeded'
}
$project=Api projects @{name='Owned advanced QA acceptance'}
$restricted=Api "projects/$($project.id)/scope-grants" @{fixture=$manifest.fixture;commit=$manifest.sourceCommit}
Api "projects/$($project.id)/scans" @{scopeGrantId=$restricted.id;profile='TRUSTED_QA'} 403
$grant=Api "projects/$($project.id)/scope-grants" @{fixture=$manifest.fixture;commit=$manifest.sourceCommit;executionProfile='TRUSTED_QA'}
Api "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_QA';url='http://outside.invalid/'} 400
$runs=@();$regressionHash=$null
foreach($iteration in 1..2){
    $headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
    $scan=Api "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_QA'}
    $repeated=Api "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_QA'}
    if($scan.id -ne $repeated.id){throw 'QA start was not idempotent'}
    $state=Wait-Scan $scan.id
    if($state.status -ne 'COMPLETED'){throw "QA scan ended $($state.status): $($state.error_code)"}
    $coverage=Api "scans/$($scan.id)/coverage"
    if($coverage.runtimeCoverage.instrumentedLineBranchStatus -ne 'OBSERVED' -or $coverage.qaMeasurements.Count -ne 2){throw 'QA instrumentation missing'}
    $artifacts=@()
    foreach($measurement in $coverage.qaMeasurements){
        if(!$measurement.evidence.contractMet -or $measurement.evidence.traces.spanCount -lt 20){throw 'QA measurements incomplete'}
        $artifact=Invoke-WebRequest "http://127.0.0.1:8080/api/v1/scans/$($scan.id)/artifacts/$($measurement.artifact_id)" -Headers $headers -WebSession $browserSession
        $bytes=[Text.Encoding]::UTF8.GetBytes($artifact.Content)
        $hash=[Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)).ToLowerInvariant()
        if($hash -ne $measurement.artifact_hash){throw 'QA artifact integrity mismatch'}
        $artifacts+=@{id=$measurement.artifact_id;hash=$hash;bytes=$bytes.Length}
    }
    $regression=Api "scans/$($scan.id)/runtime-regression"
    if($regressionHash -and $regressionHash -ne $regression.artifact.plan_hash){throw 'QA replay plan changed'}
    $regressionHash=$regression.artifact.plan_hash
    $findings=@(Api "scans/$($scan.id)/findings")
    if($findings.Count -ne 0){throw 'Passing QA fixture unexpectedly produced findings'}
    Cleaned $scan.id
    $runs+=@{scanId=$scan.id;state=$state.status;coverage=$coverage;artifacts=$artifacts;regressionHash=$regressionHash;findingCount=$findings.Count}
}
$headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
$cancel=Api "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_QA'}
$running=$false
for($attempt=0;$attempt -lt 150;$attempt++){
    $names=@(docker ps --filter "name=reverse-fixture-$($cancel.id)" --format '{{.Names}}')
    if(@($names|Where-Object {$_ -like '*-probe'}).Count -gt 0){$running=$true;break}
    Start-Sleep -Milliseconds 300
}
if(!$running){throw 'No actual running QA probe to cancel'}
Api "scans/$($cancel.id)/cancel" @{}|Out-Null
$state=Wait-Scan $cancel.id
if($state.status -ne 'CANCELLED'){throw 'QA cancellation failed'}
Cleaned $cancel.id
@{scope='owned synthetic QA fixture';sourceCommit=$manifest.sourceCommit;imageId=$manifest.imageId;runs=$runs;boundaries=$script:boundaries;cancel=@{scanId=$cancel.id;state=$state.status;cleaned=$true};profileEscalationDenied=$true;extraUrlDenied=$true}|ConvertTo-Json -Depth 40|Set-Content "$repoRoot/.tools/qa-scan-acceptance.json"
Write-Host 'Actual Temporal QA scan/replay/cancel/artifact gates passed.'
