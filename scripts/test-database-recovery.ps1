$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
$repoRoot=Split-Path $PSScriptRoot -Parent
$suffix=[Guid]::NewGuid().ToString('N').Substring(0,12)
$restoreDatabase="reverse_ai_restore_$suffix"
$dumpPath="/tmp/reverse-recovery-$suffix.dump"
$probe=[Guid]::NewGuid();$created=$false
function Database-Command([string]$Database,[string]$Sql){
    $output=docker compose exec -T postgres psql -U reverse_ai -d $Database -v ON_ERROR_STOP=1 -Atc $Sql
    if($LASTEXITCODE -ne 0){throw 'Synthetic database recovery command failed'}
    return $output
}
if((Database-Command 'reverse_ai_test' 'select current_database()').Trim() -ne 'reverse_ai_test'){throw 'Recovery drill refuses non-test source database'}
if($restoreDatabase -notmatch '^reverse_ai_restore_[0-9a-f]{12}$' -or $dumpPath -notmatch '^/tmp/reverse-recovery-[0-9a-f]{12}\.dump$'){throw 'Recovery resource name invalid'}
if((Database-Command 'postgres' "select count(*) from pg_database where datname='$restoreDatabase'").Trim() -ne '0'){throw 'Refusing to replace an existing database'}
$countsSql="select json_build_object('tenants',(select count(*) from tenants),'projects',(select count(*) from projects),'scans',(select count(*) from scans),'files',(select count(*) from scan_files),'chunks',(select count(*) from code_chunks),'artifacts',(select count(*) from evidence_artifacts),'dispatch',(select count(*) from scan_dispatch_outbox),'audit',(select count(*) from security_audit),'migrations',(select count(*) from flyway_schema_history where success),'externalFileArtifacts',(select count(*) from evidence_artifacts where storage_id<>'DATABASE'))"
try{
    Database-Command 'reverse_ai_test' "insert into tenants(id,name) values ('$probe'::uuid,'Owned restore drill')"|Out-Null
    $expected=Database-Command 'reverse_ai_test' $countsSql
    docker compose exec -T postgres pg_dump -U reverse_ai -d reverse_ai_test -Fc -f $dumpPath
    if($LASTEXITCODE -ne 0){throw 'Synthetic pg_dump failed'}
    Database-Command 'postgres' "create database $restoreDatabase"|Out-Null;$created=$true
    docker compose exec -T postgres pg_restore -U reverse_ai -d $restoreDatabase --no-owner --exit-on-error $dumpPath
    if($LASTEXITCODE -ne 0){throw 'Synthetic pg_restore failed'}
    $actual=Database-Command $restoreDatabase $countsSql
    if($actual -ne $expected){throw 'Restored synthetic database row/migration counts differ'}
    if((Database-Command $restoreDatabase "select count(*) from tenants where id='$probe'::uuid").Trim() -ne '1'){throw 'Owned restore probe missing'}
    $size=docker compose exec -T postgres stat -c '%s' $dumpPath
    if($LASTEXITCODE -ne 0 -or [long]$size -le 0){throw 'Could not measure backup file'}
    $checksum=docker compose exec -T postgres sha256sum $dumpPath
    if($LASTEXITCODE -ne 0){throw 'Could not check backup digest'}
    $hash=($checksum -split '\s+')[0];if($hash -notmatch '^[0-9a-f]{64}$'){throw 'Invalid backup digest output'}
    $directory=Join-Path $repoRoot 'var/backups';New-Item -ItemType Directory -Force $directory|Out-Null
    $container=(docker compose ps -q postgres).Trim()
    docker cp "${container}:$dumpPath" "$directory/recovery-$suffix.dump"
    if($LASTEXITCODE -ne 0){throw 'Could not preserve ignored synthetic backup'}
    @{timestamp=[DateTimeOffset]::UtcNow.ToString('o');sourceDatabase='reverse_ai_test';temporaryRestoreDatabase=$restoreDatabase;counts=($actual|ConvertFrom-Json);backupBytes=[long]$size;backupSha256=$hash;restoredProbe=$true;limitations=@('Same-engine logical database restore drill only; not off-host disaster recovery','External filesystem artifact bytes need their own consistent backup and restore policy','Backups remain in ignored var/backups; never commit raw dumps')}|ConvertTo-Json -Depth 10|Set-Content "$repoRoot/.tools/database-recovery.json"
    Write-Host 'Actual guarded pg_dump/pg_restore drill passed; synthetic restore counts and probe matched.'
}finally{
    if($created -and $restoreDatabase -match '^reverse_ai_restore_[0-9a-f]{12}$'){Database-Command 'postgres' "drop database $restoreDatabase with (force)"|Out-Null}
    Database-Command 'reverse_ai_test' "delete from tenants where id='$probe'::uuid"|Out-Null
    docker compose exec -T postgres rm -- $dumpPath 2>$null
}
