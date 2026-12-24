param([ValidateRange(1,2)][int]$Runs=2)
$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
$manifest=Get-Content "$repoRoot/.tools/qa-images.json" -Raw|ConvertFrom-Json
if($manifest.sourceCommit -notmatch '^[0-9a-f]{40}$' -or $manifest.imageId -notmatch '^sha256:[0-9a-f]{64}$' -or $manifest.proxyImageId -ne 'sha256:5d3dae09bc185dcc5ff6cf43abf6062a4a720aff0c4306a471e773acdcd107aa'){throw 'Invalid QA manifest'}
$image=@(docker image inspect $manifest.imageId|ConvertFrom-Json)[0]
if($image.Config.Labels.'ai.reverse.fixture' -ne 'booking-qa-v1' -or $image.Config.Labels.'ai.reverse.source-commit' -ne $manifest.sourceCommit){throw 'QA image provenance mismatch'}
function Docker-Checked([string[]]$Arguments){
    $output=& docker @Arguments 2>&1
    if($LASTEXITCODE -ne 0){throw "Docker QA operation failed: $($Arguments[0])"}
    return $output
}
function Remove-Owned([string]$Kind,[string]$Name,[string]$Lease){
    $raw=& docker $Kind inspect $Name 2>$null
    if($LASTEXITCODE -ne 0){return}
    $object=@($raw|ConvertFrom-Json)[0]
    $owner=if($Kind -eq 'network'){$object.Labels.'ai.reverse.qa'}else{$object.Config.Labels.'ai.reverse.qa'}
    if($owner -ne $Lease){throw 'Refusing cleanup of nonowned resource'}
    if($Kind -eq 'container'){Docker-Checked @('rm','--force',$Name)|Out-Null}else{Docker-Checked @('network','rm',$Name)|Out-Null}
}
$runsResult=@()
foreach($iteration in 1..$Runs){
    $lease=[Guid]::NewGuid().ToString();$prefix="reverse-qa-$lease";$network="$prefix-net"
    $app="$prefix-app";$proxy="$prefix-proxy";$probe="$prefix-probe"
    $boundary=@();$result=$null
    try {
        Docker-Checked @('network','create','--internal','--label',"ai.reverse.qa=$lease",$network)|Out-Null
        foreach($role in @('app','proxy','probe')){
            $name="$prefix-$role"
            $arguments=@('run','-d','--name',$name,'--label',"ai.reverse.qa=$lease",'--network',$network,'--user','10001:10001','--read-only','--cap-drop','ALL','--security-opt','no-new-privileges:true','--memory',$(if($role -eq 'proxy'){'64m'}else{'512m'}),'--cpus','1','--pids-limit','128','--stop-timeout','2','--tmpfs','/tmp:rw,nosuid,nodev,size=64m,uid=10001,gid=10001')
            if($role -eq 'app'){$arguments+=@('--network-alias','fixture','--env','JAVA_TOOL_OPTIONS=-javaagent:/app/jacocoagent.jar=output=tcpserver,address=0.0.0.0,port=6300,includes=ai.reverse.fixture.SeatLedger', $manifest.imageId,'--server.address=0.0.0.0')}
            elseif($role -eq 'proxy'){$arguments+=@('--network-alias','proxy',$manifest.proxyImageId)}
            else{$arguments+=@('--entrypoint','/bin/sh',$manifest.imageId,'/probe/run.sh')}
            Docker-Checked $arguments|Out-Null
            $container=@(Docker-Checked @('inspect',$name)|ConvertFrom-Json)[0]
            if($container.Config.User -ne '10001:10001' -or !$container.HostConfig.ReadonlyRootfs -or $container.HostConfig.Privileged -or $container.HostConfig.CapDrop -notcontains 'ALL' -or $container.HostConfig.SecurityOpt -notcontains 'no-new-privileges:true'){throw 'QA privilege boundary failed'}
            if(@($container.Mounts|Where-Object Type -eq 'bind').Count -ne 0 -or @($container.HostConfig.PortBindings.PSObject.Properties).Count -ne 0){throw 'QA host boundary failed'}
            if(@($container.Config.Env|Where-Object {$_ -match '^(GEMINI_|GROQ_|DB_PASSWORD=|APP_BOOTSTRAP_)'}).Count -ne 0){throw 'Credential leakage into QA container'}
            if(@($container.NetworkSettings.Networks.PSObject.Properties).Count -ne 1){throw 'QA network count failed'}
            $actualNetwork=@(Docker-Checked @('network','inspect',$network)|ConvertFrom-Json)[0]
            if(!$actualNetwork.Internal){throw 'QA network is not internal'}
            $boundary+=@{role=$role;imageId=$container.Image;nonRoot=$true;readOnly=$true;noHostBindsOrPorts=$true;noApplicationCredentials=$true;internalNetwork=$true;memoryBytes=$container.HostConfig.Memory;nanoCpus=$container.HostConfig.NanoCpus}
        }
        $deadline=[DateTime]::UtcNow.AddSeconds(115)
        do {
            $state=@(Docker-Checked @('inspect',$probe)|ConvertFrom-Json)[0].State
            if(!$state.Running){break}
            if([DateTime]::UtcNow -gt $deadline){throw 'QA acceptance deadline exceeded'}
            Start-Sleep -Milliseconds 500
        }while($true)
        $output= Docker-Checked @('logs',$probe)
        $output|Set-Content "$repoRoot/.tools/qa-probe-$iteration.log"
        if($state.ExitCode -ne 0){throw "QA probe exit $($state.ExitCode); see .tools/qa-probe-$iteration.log"}
        $lines=@($output|Where-Object {$_ -like 'REVERSE_QA_RESULT:*'})
        if($lines.Count -ne 1 -or $lines[0].Length -gt 2MB){throw 'Invalid QA output budget/cardinality'}
        $result=$lines[0].Substring('REVERSE_QA_RESULT:'.Length)|ConvertFrom-Json
        if($result.oracle.id -ne 'booking.qa.v1' -or !$result.observations.concurrency.invariantMet -or !$result.observations.resilience.recoveryObjectiveMet -or $result.loadExitCode -ne 0 -or $result.traces.dropped -ne 0){throw 'An actual QA measurement failed its contract'}
        $runsResult+=@{lease=$lease;sourceCommit=$manifest.sourceCommit;imageId=$manifest.imageId;proxyImageId=$manifest.proxyImageId;boundaries=$boundary;result=$result}
        Write-Host "Owned QA run $iteration measured concurrency, recovery, load and coverage."
    }finally{
        foreach($name in @($probe,$proxy,$app)){Remove-Owned 'container' $name $lease}
        Remove-Owned 'network' $network $lease
    }
    $remaining=@(docker ps -a --filter "label=ai.reverse.qa=$lease" --format '{{.Names}}')
    $networks=@(docker network ls --filter "label=ai.reverse.qa=$lease" --format '{{.Name}}')
    if($remaining.Count -ne 0 -or $networks.Count -ne 0){throw 'QA cleanup left resources'}
}
@{scope='owned synthetic fixture only';hostTargetExecution=$false;runs=$runsResult}|ConvertTo-Json -Depth 40|Set-Content "$repoRoot/.tools/qa-acceptance.json"
Write-Host 'QA acceptance observations saved; platform integration and broader gates remain separate.'
