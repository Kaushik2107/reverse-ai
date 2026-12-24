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
$project=Invoke-RuntimeApi projects @{name='Owned web QA acceptance'}
$restricted=Invoke-RuntimeApi "projects/$($project.id)/scope-grants" @{fixture=$manifest.fixture;commit=$manifest.sourceCommit;executionProfile='TRUSTED_FIXTURE'}
Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$restricted.id;profile='TRUSTED_WEB'} 403
$grant=Invoke-RuntimeApi "projects/$($project.id)/scope-grants" @{fixture=$manifest.fixture;commit=$manifest.sourceCommit;executionProfile='TRUSTED_WEB'}
Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_WEB';url='http://outside.invalid/'} 400
$runs=@()
foreach($iteration in 1..2){
    $headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
    $scan=Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_WEB'}
    $repeated=Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_WEB'}
    if($repeated.id -ne $scan.id){throw 'Owned web start is not idempotent'}
    $state=Wait-Runtime $scan.id
    if($state.status -ne 'COMPLETED'){throw "Owned web QA did not verify: $($state.status), $($state.error_code)"}
    $report=Invoke-RuntimeApi "scans/$($scan.id)/export"
    if($report.runtimeAttempts.Count -ne 7){throw 'Missing browser/schema/dependency attempts'}
    foreach($rule in @('UI_NAVIGATION_CONTRACT','API_RESPONSE_SCHEMA')){
        if(@($report.findings|Where-Object {$_.evidence.issue.rule -eq $rule -and $_.evidence.issue.status -eq 'VERIFIED'}).Count -ne 1){throw "Missing verified finding $rule"}
    }
    $axe=@($report.findings|Where-Object {$_.evidence.issue.verificationMethod -eq 'AXE' -and $_.evidence.issue.status -eq 'VERIFIED'})
    if($axe.Count -eq 0){throw 'No real accessibility rule evidence was verified'}
    foreach($finding in @($report.findings|Where-Object {$_.evidence.issue.verificationMethod -eq 'ADVISORY'})){
        if($finding.evidence.issue.status -ne 'SUSPECTED'){throw 'Advisory was incorrectly promoted to runtime verification'}
    }
    foreach($attempt in @($report.runtimeAttempts|Where-Object {$_.attempt -like 'WEB_*'})){
        $observed=$attempt.evidence.observation
        if($observed.passive.unauthorized.reason -ne 'URL_OUT_OF_SCOPE' -or $observed.passive.redirect.reason -ne 'REDIRECT_NOT_PERMITTED' -or !$observed.network.scopeProbeBlocked){throw 'Passive/browser scope boundary failed'}
    }
    $dependency=@($report.runtimeAttempts|Where-Object attempt -eq 'DEPENDENCIES')[0].evidence.observation
    if($dependency.componentCount -lt 1 -or !$dependency.reportArtifactId -or !$dependency.database.UpdatedAt){throw 'Real dependency evidence or database provenance missing'}
    $screens=@($report.artifacts|Where-Object mime -eq 'image/png')
    if($screens.Count -lt 1){throw 'Actual browser screenshot artifact missing'}
    $selected=$screens[0];$destination=Join-Path $repoRoot ".tools/artifact-$($selected.id).png"
    Invoke-WebRequest -Uri "http://127.0.0.1:8080/api/v1/scans/$($scan.id)/artifacts/$($selected.id)" -Headers $headers -WebSession $browserSession -OutFile $destination
    if((Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant() -ne $selected.content_hash){throw 'Screenshot artifact integrity mismatch'}
    $regression=Invoke-RuntimeApi "scans/$($scan.id)/runtime-regression"
    if($regression.artifact.evidence.profile -ne 'TRUSTED_WEB' -or $regression.artifact.evidence.imageId -ne $manifest.imageId){throw 'Owned web regression provenance mismatch'}
    Assert-Cleaned $scan.id
    $runs+=@{scanId=$scan.id;status=$state.status;configurationFingerprint=$state.configuration_fingerprint;manifestHash=$state.manifest_hash;findings=$report.findings;attempts=$report.runtimeAttempts;artifacts=$report.artifacts;regression=$regression.artifact}
    Write-Host "Owned web reproduction/replay $iteration passed: $($scan.id)"
}
if($runs[0].regression.plan_hash -ne $runs[1].regression.plan_hash){throw 'Owned web regression replay plan changed'}
$headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
$cancelled=Invoke-RuntimeApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id;profile='TRUSTED_WEB'}
$running=$false
for($attempt=0;$attempt -lt 80;$attempt++){
    if(@(docker ps --filter "name=reverse-fixture-$($cancelled.id)" --format '{{.Names}}').Count -gt 0){$running=$true;break}
    Start-Sleep -Milliseconds 250
}
if(!$running){throw 'No actual running browser fixture for cancellation'}
Invoke-RuntimeApi "scans/$($cancelled.id)/cancel" @{} | Out-Null
$cancelState=Wait-Runtime $cancelled.id
if($cancelState.status -ne 'CANCELLED'){throw 'Owned web cancellation failed'}
Assert-Cleaned $cancelled.id
$evidence=@{timestamp=[DateTimeOffset]::UtcNow.ToString('o');manifest=$manifest;runs=$runs;boundarySamples=$script:boundaries;cancellation=@{scanId=$cancelled.id;status=$cancelState.status;resourcesCleaned=$true};limitations=@('Owned bundled fixture only; generic live URLs unsupported','DNS-change denial additionally covered by explicit tool-image unit tests','Automated accessibility rules are not complete compliance assessment','Advisories remain suspected version matches; exploitability unknown','No hardened arbitrary-code sandbox or instrumented coverage claim')}
$evidence|ConvertTo-Json -Depth 40|Set-Content "$repoRoot/.tools/web-acceptance.json"
Write-Host 'Owned web QA acceptance passed with actual browser, axe, schema, offline advisory, scoped passive observations and cancellation/cleanup.'
