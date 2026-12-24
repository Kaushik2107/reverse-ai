$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
Get-Content "$repoRoot/.env" | ForEach-Object {if($_ -match '^([A-Z_]+)=(.*)$'){[Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')}}
$auth=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($env:APP_BOOTSTRAP_USERNAME+':'+$env:APP_BOOTSTRAP_PASSWORD))
$session=Invoke-RestMethod http://127.0.0.1:8080/api/v1/session -Headers @{Authorization="Basic $auth"} -SessionVariable browserSession
$headers=@{Authorization="Basic $auth";'X-CSRF-TOKEN'=$session.csrf.token;'Idempotency-Key'=[Guid]::NewGuid().ToString()}
function Invoke-StaticApi([string]$path,$body=$null){
    $parameters=@{Uri="http://127.0.0.1:8080/api/v1/$path";Headers=$headers;WebSession=$browserSession;TimeoutSec=30;SkipHttpErrorCheck=$true}
    if($null -ne $body){$parameters.Method='Post';$parameters.ContentType='application/json';$parameters.Body=($body|ConvertTo-Json -Compress)}
    $response=Invoke-WebRequest @parameters
    if($response.StatusCode -ge 400){throw "Static acceptance HTTP $($response.StatusCode)"}
    return $response.Content|ConvertFrom-Json
}
$truth=Get-Content "$repoRoot/benchmarks/ground-truth/static.json" -Raw|ConvertFrom-Json
$fixture='static_matrix_'+[Guid]::NewGuid().ToString('N')
$target=Join-Path $repoRoot "var/approved/$fixture"
New-Item -ItemType Directory -Path $target | Out-Null
git -C $target init -q
if($LASTEXITCODE -ne 0){throw 'Could not initialize synthetic Git fixture'}
$project=Invoke-StaticApi projects @{name='Synthetic static rule benchmark'}
$observations=@();$truePositives=0;$falsePositives=0;$falseNegatives=0
foreach($case in $truth){
    # Only Subject.java is supplied to the scanner; evaluator labels stay outside its root.
    [IO.File]::WriteAllText((Join-Path $target 'Subject.java'),$case.source)
    git -C $target add Subject.java
    git -C $target -c user.name=Fixture -c user.email=fixture@example.invalid commit -q -m 'Synthetic snapshot'
    if($LASTEXITCODE -ne 0){throw 'Could not commit synthetic source'}
    $commit=git -C $target rev-parse HEAD
    $grant=Invoke-StaticApi "projects/$($project.id)/scope-grants" @{fixture=$fixture;commit=$commit}
    $headers['Idempotency-Key']=[Guid]::NewGuid().ToString()
    $watch=[Diagnostics.Stopwatch]::StartNew()
    $scan=Invoke-StaticApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id}
    for($attempt=0;$attempt -lt 60;$attempt++){
        $scan=Invoke-StaticApi "scans/$($scan.id)"
        if($scan.status -in @('COMPLETED','PARTIAL','FAILED','CANCELLED')){break}
        Start-Sleep -Milliseconds 250
    }
    if($scan.status -ne 'COMPLETED'){throw 'Static benchmark did not complete'}
    $findings=@(Invoke-StaticApi "scans/$($scan.id)/findings")
    $watch.Stop()
    $matched=$false
    foreach($finding in $findings){
        if($finding.evidence.commit -ne $commit -or $finding.evidence.path -ne 'Subject.java'){throw 'Static benchmark provenance mismatch'}
        if($case.rule -and !$matched -and $finding.evidence.issue.rule -eq $case.rule){$matched=$true;$truePositives++}else{$falsePositives++}
    }
    if($case.rule -and !$matched){$falseNegatives++}
    $observations+=@{caseId=$case.id;commit=$commit;scanId=$scan.id;manifestHash=$scan.manifest_hash;milliseconds=$watch.ElapsedMilliseconds;expectedRule=$case.rule;observedRules=@($findings|ForEach-Object {$_.evidence.issue.rule});toolVersions=@($findings|ForEach-Object {$_.evidence.toolVersion}|Sort-Object -Unique)}
}
$precision=if($truePositives+$falsePositives -gt 0){$truePositives/($truePositives+$falsePositives)}else{$null}
$recall=if($truePositives+$falseNegatives -gt 0){$truePositives/($truePositives+$falseNegatives)}else{$null}
$report=[ordered]@{timestamp=[DateTimeOffset]::UtcNow.ToString('o');scannerGitCommit=(git -C $repoRoot rev-parse HEAD);scannerWorkingTreeDirty=(@(git -C $repoRoot status --porcelain).Count -gt 0);truePositives=$truePositives;falsePositives=$falsePositives;falseNegatives=$falseNegatives;precision=$precision;recall=$recall;seededCases=@($truth|Where-Object rule).Count;cleanCases=@($truth|Where-Object {!$_.rule}).Count;observations=$observations;limitations=@('Two literal-rule families only','Static semantics, runtime reachability unknown','Small synthetic set; not general defect recall','RSS and CPU usage not measured')}
$report|ConvertTo-Json -Depth 10|Set-Content "$repoRoot/.tools/static-benchmark.json"
Write-Output "Static benchmark: TP=$truePositives FP=$falsePositives FN=$falseNegatives"
if($falsePositives -ne 0 -or $falseNegatives -ne 0){throw 'Seeded/clean static benchmark gate failed'}
