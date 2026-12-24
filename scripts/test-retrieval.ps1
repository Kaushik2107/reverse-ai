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
    if($scan.status -in @('COMPLETED','PARTIAL','FAILED','CANCELLED')){break}
    Start-Sleep -Milliseconds 500
}
if($scan.status -ne 'COMPLETED'){throw 'Static index did not complete'}
$indexed=Invoke-RetrievalApi "scans/$($scan.id)/vectors?limit=100" @{}
for($batch=0;$batch -lt 5 -and $indexed.remaining -gt 0;$batch++){$indexed=Invoke-RetrievalApi "scans/$($scan.id)/vectors?limit=100" @{}}
if($indexed.remaining -gt 0){throw 'Embedding index did not finish within bounded evaluation batches'}
$truth=Get-Content "$repoRoot/benchmarks/ground-truth/retrieval.json" -Raw|ConvertFrom-Json
$metrics=@()
foreach($configuration in @(@{mode='LEXICAL';graph=$false},@{mode='VECTOR';graph=$false},@{mode='HYBRID';graph=$false},@{mode='HYBRID';graph=$true})) {
    $hits=0;$reciprocalRanks=0.0;$latencies=@();$ranks=@();$watch=[Diagnostics.Stopwatch]::StartNew()
    foreach($case in $truth) {
        $query=[Uri]::EscapeDataString($case.query)
        $queryWatch=[Diagnostics.Stopwatch]::StartNew()
        $result=Invoke-RetrievalApi "scans/$($scan.id)/retrieve?query=$query&topK=5&maxCharacters=6000&mode=$($configuration.mode)&graph=$($configuration.graph.ToString().ToLowerInvariant())"
        $queryWatch.Stop();$latencies+=$queryWatch.ElapsedMilliseconds
        if($result.commit -ne $env:RETRIEVAL_FIXTURE_COMMIT){throw 'Wrong source provenance'}
        $expectedMode=if($configuration.mode -eq 'HYBRID'){'HYBRID_RRF'}else{$configuration.mode}
        if($result.mode -ne $expectedMode){throw 'Retrieval mode degraded during evaluation'}
        if(!$configuration.graph -and @($result.graphNeighborhood).Count -ne 0){throw 'Graph-disabled ablation returned graph context'}
        $rank=0
        for($i=0;$i -lt @($result.results).Count;$i++){
            $span=$result.results[$i]
            if($span.path -eq $case.path -and $span.symbol.StartsWith($case.method+'(') -and $span.start_line -eq 1 -and $span.end_line -eq 1){$rank=$i+1;break}
        }
        if($rank -gt 0){$hits++;$reciprocalRanks+=1.0/$rank}
        $ranks+=@{expectedPath=$case.path;expectedMethod=$case.method;expectedStartLine=1;expectedEndLine=1;rank=$rank;graphNodes=@($result.graphNeighborhood).Count;returnedCharacters=$result.returnedCharacters}
    }
    $watch.Stop()
    $sorted=@($latencies|Sort-Object)
    $metrics+=[ordered]@{mode=$configuration.mode;graph=$configuration.graph;queries=$truth.Count;hitsAt5=$hits;recallAt5=$hits/$truth.Count;mrr=$reciprocalRanks/$truth.Count;totalMilliseconds=$watch.ElapsedMilliseconds;p50Milliseconds=$sorted[[Math]::Ceiling($sorted.Count*0.50)-1];p95Milliseconds=$sorted[[Math]::Ceiling($sorted.Count*0.95)-1];ranks=$ranks}
}
$report=[ordered]@{scanId=$scan.id;commit=$env:RETRIEVAL_FIXTURE_COMMIT;modelDigest=$indexed.modelDigest;indexedChunks=$indexed.indexedForModel;totalChunks=$indexed.totalChunks;metrics=$metrics;timestamp=[DateTimeOffset]::UtcNow.ToString('o');limitations=@('Small initial synthetic validation set','No scale or enterprise latency claim','Not a held-out production benchmark')}
$report|ConvertTo-Json -Depth 10|Set-Content "$repoRoot/.tools/retrieval-evaluation.json"
$report|ConvertTo-Json -Depth 10
if($metrics[3].recallAt5 -lt 0.8){throw 'Initial hybrid Recall@5 gate did not reach 0.80'}
