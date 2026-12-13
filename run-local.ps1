$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot
if (-not (Test-Path .env.local)) {
    throw "Copy local.env.example to .env.local and configure your development API key."
}
function Invoke-LocalCompose {
    & docker compose --env-file .env.local -f compose.local.yaml @args
    if ($LASTEXITCODE -ne 0) { throw "Docker Compose failed: $LASTEXITCODE" }
}
Invoke-LocalCompose build
Invoke-LocalCompose up -d --wait --wait-timeout 300 postgres valkey neo4j
Invoke-LocalCompose run --rm graph-init
Invoke-LocalCompose up -d --wait --wait-timeout 300
