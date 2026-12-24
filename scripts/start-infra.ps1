$ErrorActionPreference='Stop'
. "$PSScriptRoot/environment.ps1"
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    # Initialize only the dedicated named volume; Temporal itself runs as its image user.
    docker compose --progress quiet run --rm --no-deps --user 0:0 --entrypoint sh temporal -c 'chown temporal:temporal /data'
    if($LASTEXITCODE -ne 0){exit $LASTEXITCODE}
    docker compose --progress quiet --profile dev-lite up -d
    exit $LASTEXITCODE
} finally {Pop-Location}
