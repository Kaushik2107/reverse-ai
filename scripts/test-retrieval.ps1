$ErrorActionPreference='Stop'
$repoRoot=Split-Path $PSScriptRoot -Parent
Get-Content "$repoRoot/.env","$repoRoot/.tools/retrieval-fixture.env" | ForEach-Object {
    if($_ -match '^([A-Z_]+)=(.*)$'){[Environment]::SetEnvironmentVariable($Matches[1],$Matches[2],'Process')}
}
$auth=[Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($env:APP_BOOTSTRAP_USERNAME+':'+$env:APP_BOOTSTRAP_PASSWORD))
$session=Invoke-RestMethod http://127.0.0.1:8080/api/v1/session -Headers @{Authorization="Basic $auth"} -SessionVariable browserSession
$headers=@{Authorization="Basic $auth";'X-CSRF-TOKEN'=$session.csrf.token;'Idempotency-Key'=[Guid]::NewGuid().ToString()}
function Invoke-RetrievalApi([string]$path,$body=$null) {
    $parameters=@{Uri="http://127.0.0.1:8080/api/v1/$path";Headers=$headers;WebSession=$browserSession;TimeoutSec=600;SkipHttpErrorCheck=$true}
    if($null -ne $body){$parameters.Method='Post';$parameters.ContentType='application/json';$parameters.Body=($body|ConvertTo-Json -Depth 10 -Compress)}
    $response=Invoke-WebRequest @parameters
    if($response.StatusCode -ge 400){throw "Retrieval acceptance HTTP $($response.StatusCode)"}
    return $response.Content|ConvertFrom-Json
}
$project=Invoke-RetrievalApi 'projects' @{name='Synthetic retrieval evaluation'}
$grant=Invoke-RetrievalApi "projects/$($project.id)/scope-grants" @{fixture='retrieval';commit=$env:RETRIEVAL_FIXTURE_COMMIT}
$scan=Invoke-RetrievalApi "projects/$($project.id)/scans" @{scopeGrantId=$grant.id}
for($attempt=0;$attempt -lt 30;$attempt++){
    $scan=Invoke-RetrievalApi "scans/$($scan.id)"
    if($scan.status -in @('COMPLETED','FAILED','CANCELLED')){break}
    Start-Sleep -Milliseconds 500
}
if($scan.status -ne 'COMPLETED'){throw 'Static index did not complete'}
$indexed=Invoke-RetrievalApi "scans/$($scan.id)/vectors?limit=100" @{}
for($batch=0;$batch -lt 5 -and $indexed.remaining -gt 0;$batch++){$indexed=Invoke-RetrievalApi "scans/$($scan.id)/vectors?limit=100" @{}}
if($indexed.remaining -gt 0){throw 'Embedding index did not finish within bounded evaluation batches'}
$truth=Get-Content "$repoRoot/benchmarks/ground-truth/retrieval.json" -Raw|ConvertFrom-Json
$metrics=@()
foreach($hybrid in @($false,$true)) {
    $hits=0;$reciprocalRanks=0.0;$watch=[Diagnostics.Stopwatch]::StartNew()
    foreach($case in $truth) {
        $query=[Uri]::EscapeDataString($case.query)
        $result=Invoke-RetrievalApi "scans/$($scan.id)/retrieve?query=$query&topK=5&maxCharacters=6000&hybrid=$($hybrid.ToString().ToLowerInvariant())"
        if($result.commit -ne $env:RETRIEVAL_FIXTURE_COMMIT){throw 'Wrong source provenance'}
        if($hybrid -and $result.mode -ne 'HYBRID_RRF'){throw 'Hybrid retrieval degraded during evaluation'}
        $rank=0
        for($i=0;$i -lt @($result.results).Count;$i++){if($result.results[$i].path -eq $case.path){$rank=$i+1;break}}
        if($rank -gt 0){$hits++;$reciprocalRanks+=1.0/$rank}
    }
    $watch.Stop()
    $metrics+=[ordered]@{mode=$(if($hybrid){'HYBRID_RRF'}else{'LEXICAL'});queries=$truth.Count;hitsAt5=$hits;recallAt5=$hits/$truth.Count;mrr=$reciprocalRanks/$truth.Count;totalMilliseconds=$watch.ElapsedMilliseconds}
}
$report=[ordered]@{scanId=$scan.id;commit=$env:RETRIEVAL_FIXTURE_COMMIT;indexed=$indexed.indexed;metrics=$metrics;timestamp=[DateTimeOffset]::UtcNow.ToString('o');limitations=@('Small initial synthetic validation set','No scale or enterprise latency claim','Not a held-out production benchmark')}
$report|ConvertTo-Json -Depth 10|Set-Content "$repoRoot/.tools/retrieval-evaluation.json"
$report|ConvertTo-Json -Depth 10
if($metrics[1].recallAt5 -lt 0.8){throw 'Initial hybrid Recall@5 gate did not reach 0.80'}
