$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
$image='ollama/ollama@sha256:151985a4d3005beb98698707ed1b55f71b891cf339c8af3e8917e63e52694931'
$volume='reverse-ai-bge-models'
$setup='reverse-ai-model-setup'
$owner=docker volume inspect --format '{{index .Labels "ai.reverse.project"}}' $volume 2>$null
if($LASTEXITCODE -eq 0){if($owner -ne 'reverse-ai'){throw 'Refusing an unrelated model volume'}}
else {docker volume create --label ai.reverse.project=reverse-ai $volume | Out-Null;if($LASTEXITCODE -ne 0){throw 'Could not initialize model volume'}}
$role=docker inspect --format '{{index .Config.Labels "ai.reverse.role"}}' $setup 2>$null
if($LASTEXITCODE -eq 0){if($role -ne 'model-setup'){throw 'Refusing an unrelated container'};docker start $setup | Out-Null}
else {
    docker run -d --name $setup --label ai.reverse.role=model-setup --memory=2g --cpus=2 --pids-limit=128 --cap-drop ALL --cap-add CHOWN --security-opt no-new-privileges -v "${volume}:/root/.ollama" $image serve | Out-Null
    if($LASTEXITCODE -ne 0){throw 'Could not start model download service'}
}
$ready=$false
for($attempt=0;$attempt -lt 20;$attempt++){docker exec $setup ollama list *> $null;if($LASTEXITCODE -eq 0){$ready=$true;break};Start-Sleep -Milliseconds 500}
if(!$ready){throw 'Local model setup service did not become ready'}
# This temporary service receives no repository data; network access is only needed to fetch model weights.
docker exec $setup ollama pull bge-m3:567m *> "$repoRoot/.tools/bge-download.log"
if($LASTEXITCODE -ne 0){throw 'BGE-M3 download failed; partial model data retained for retry'}
docker exec $setup chown -R 10001:10001 /root/.ollama
if($LASTEXITCODE -ne 0){throw 'Could not prepare non-root model ownership'}
docker stop $setup | Out-Null
docker rm $setup | Out-Null
Push-Location $repoRoot
try {docker compose --progress quiet --profile intelligence up -d --build embeddings embedding-gateway;if($LASTEXITCODE -ne 0){throw 'Could not start isolated embedding service'}}finally{Pop-Location}
$ready=$false
for($attempt=0;$attempt -lt 30;$attempt++){
    try {$tags=Invoke-RestMethod 'http://127.0.0.1:11434/api/tags' -TimeoutSec 2;if(@($tags.models|Where-Object name -eq 'bge-m3:567m').Count -eq 1){$ready=$true;break}}catch{}
    Start-Sleep -Milliseconds 500
}
if(!$ready){throw 'Model installed but loopback serving did not become ready'}
Write-Output 'BGE-M3 verified and reachable through the loopback fixed-route gateway; model container remains internal-only.'
