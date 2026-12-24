$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
function Read-DockerJson([string[]]$arguments){
    $output=& docker @arguments
    if($LASTEXITCODE -ne 0){throw 'Docker boundary inspection failed'}
    return $output|ConvertFrom-Json
}
$model=@(Read-DockerJson @('inspect','reverse-ai-embeddings-1'))[0]
$gateway=@(Read-DockerJson @('inspect','reverse-ai-embedding-gateway-1'))[0]
foreach($container in @($model,$gateway)){
    if(!$container.State.Running -or !$container.HostConfig.ReadonlyRootfs -or $container.Config.User -ne '10001:10001'){throw 'Container identity or read-only boundary failed'}
    if($container.HostConfig.CapDrop -notcontains 'ALL' -or $container.HostConfig.SecurityOpt -notcontains 'no-new-privileges:true'){throw 'Privilege boundary failed'}
    if(@($container.Mounts|Where-Object Type -eq 'bind').Count -ne 0){throw 'Unexpected host bind mount'}
    if(@($container.Config.Env|Where-Object {$_ -match '^(GEMINI_|GROQ_|DB_PASSWORD=|APP_BOOTSTRAP_)'}).Count -ne 0){throw 'Unexpected application credential in model service'}
}
$networks=@($model.NetworkSettings.Networks.PSObject.Properties)
if($networks.Count -ne 1){throw 'Model must use exactly one isolated network'}
$network=@(Read-DockerJson @('network','inspect',$networks[0].Name))[0]
if(!$network.Internal){throw 'Model egress isolation disabled'}
if($model.Config.Env -notcontains 'OLLAMA_NO_CLOUD=true'){throw 'Model cloud features must remain disabled'}
if($model.HostConfig.Memory -le 0 -or $model.HostConfig.Memory -gt 3GB -or $model.HostConfig.NanoCpus -le 0 -or $model.HostConfig.NanoCpus -gt 2000000000){throw 'Model resource ceilings invalid'}
if($gateway.HostConfig.Memory -le 0 -or $gateway.HostConfig.Memory -gt 64MB){throw 'Gateway resource ceiling invalid'}
$bindings=@($gateway.HostConfig.PortBindings.'11434/tcp')
if($bindings.Count -ne 1 -or $bindings[0].HostIp -ne '127.0.0.1' -or $bindings[0].HostPort -ne '11434'){throw 'Gateway must publish only local port 11434'}
$tags=Invoke-RestMethod http://127.0.0.1:11434/api/tags -TimeoutSec 5
$installed=@($tags.models|Where-Object name -eq 'bge-m3:567m')
if($installed.Count -ne 1 -or $installed[0].digest -notmatch '^[0-9a-f]{64}$'){throw 'Expected BGE-M3 digest unavailable'}
$checks=@()
foreach($request in @(@{path='/api/pull';method='POST';body='{}';expected=404},@{path='/api/chat';method='POST';body='{}';expected=404},@{path='/api/embed';method='GET';body=$null;expected=405},@{path='/api/embed';method='POST';body=('x'*70000);expected=413})){
    $parameters=@{Uri=('http://127.0.0.1:11434'+$request.path);Method=$request.method;SkipHttpErrorCheck=$true;TimeoutSec=5}
    if($request.body){$parameters.Body=$request.body;$parameters.ContentType='application/json'}
    $response=Invoke-WebRequest @parameters
    if($response.StatusCode -ne $request.expected){throw 'Gateway route or input boundary failed'}
    $checks+=@{path=$request.path;method=$request.method;status=$response.StatusCode}
}
$report=@{timestamp=[DateTimeOffset]::UtcNow.ToString('o');modelDigest=$installed[0].digest;modelImage=$model.Config.Image;gatewayImageId=$gateway.Image;internalModelNetwork=$network.Internal;readonlyNonRoot=$true;noHostBinds=$true;noApplicationCredentials=$true;checks=$checks;limitations=@('Trusted local inference services only','Configuration and route controls; not an independent sandbox security review')}
$report|ConvertTo-Json -Depth 6|Set-Content "$repoRoot/.tools/embedding-boundary.json"
Write-Output 'Embedding container configuration and fixed-route boundary checks passed.'
