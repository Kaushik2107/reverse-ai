$ErrorActionPreference = 'Stop'
$env:JAVA_HOME = 'C:/Program Files/Java/jdk-23'
$repoRoot = Split-Path $PSScriptRoot -Parent
& "$repoRoot/.tools/apache-maven-3.10.3/bin/mvn.cmd" @args
exit $LASTEXITCODE
