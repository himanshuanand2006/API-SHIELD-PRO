param(
    [switch]$UnitOnly,
    [switch]$SkipE2E
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$docker = (Get-Command docker -ErrorAction SilentlyContinue).Source
if (-not $docker -and (Test-Path "C:\Program Files\Docker\Docker\resources\bin\docker.exe")) {
    $docker = "C:\Program Files\Docker\Docker\resources\bin\docker.exe"
}

Write-Host "=== [1/5] Standalone Offline Runtime Tests (JDK) ===" -ForegroundColor Cyan
& "$PSScriptRoot\run-tests.ps1"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "`n=== [2/5] Backend Unit Tests (Maven Surefire + JaCoCo) ===" -ForegroundColor Cyan
$mvn = (Get-Command mvn -ErrorAction SilentlyContinue).Source
if ($mvn) {
    Push-Location "$root\backend"
    & $mvn -B clean test
    $code = $LASTEXITCODE
    Pop-Location
    if ($code -ne 0) { exit $code }
} elseif ($docker) {
    & $docker run --rm `
        -v "$root\backend:/workspace" `
        -v "apishield-m2:/root/.m2" `
        -w /workspace `
        maven:3.9.9-eclipse-temurin-21-alpine mvn -B clean test
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} else {
    throw "Neither local 'mvn' nor 'docker' was found to run backend tests."
}

Write-Host "`n=== [3/5] Frontend Unit Tests, TypeScript Check & Production Build ===" -ForegroundColor Cyan
$npm = (Get-Command npm -ErrorAction SilentlyContinue).Source
if ($npm) {
    Push-Location "$root\frontend"
    & $npm install --no-audit --no-fund
    if ($LASTEXITCODE -ne 0) { Pop-Location; exit $LASTEXITCODE }
    & $npm run test:coverage
    if ($LASTEXITCODE -ne 0) { Pop-Location; exit $LASTEXITCODE }
    & $npm run typecheck
    if ($LASTEXITCODE -ne 0) { Pop-Location; exit $LASTEXITCODE }
    & $npm run build
    $code = $LASTEXITCODE
    Pop-Location
    if ($code -ne 0) { exit $code }
} elseif ($docker) {
    & $docker run --rm `
        -v "$root\frontend:/app" `
        -w /app `
        node:20-alpine sh -c "npm install --no-audit --no-fund && npm run test:coverage && npm run typecheck && npm run build"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} else {
    throw "Neither local 'npm' nor 'docker' was found to run frontend tests."
}

if ($UnitOnly) {
    Write-Host "`nAll offline/unit test suites passed (-UnitOnly mode)." -ForegroundColor Green
    exit 0
}

if (-not $docker) {
    throw "Docker is required to run backend integration and Playwright E2E tests."
}

$composeNet = "api-shield-pro-report_default"
$netExists = & $docker network ls --format "{{.Name}}" | Where-Object { $_ -eq $composeNet }
if (-not $netExists) {
    Write-Host "`nDocker Compose network '$composeNet' not found. Starting services..." -ForegroundColor Yellow
    Push-Location $root
    & $docker compose up -d --wait
    $code = $LASTEXITCODE
    Pop-Location
    if ($code -ne 0) { exit $code }
}

Write-Host "`n=== [4/5] Backend Integration Tests (PostgreSQL + Flyway + Redis Lua + Gateway) ===" -ForegroundColor Cyan
$pgTestDb = (& $docker exec apishield-postgres psql -U apishield -d postgres -tAc "SELECT 1 FROM pg_database WHERE datname='apishield_test'").Trim()
if ($pgTestDb -ne "1") {
    & $docker exec apishield-postgres psql -U apishield -d postgres -c "CREATE DATABASE apishield_test;"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

& $docker run --rm `
    --network $composeNet `
    -v "$root\backend:/workspace" `
    -v "apishield-m2:/root/.m2" `
    -w /workspace `
    -e SPRING_DATASOURCE_URL=jdbc:postgresql://postgres:5432/apishield_test `
    -e SPRING_DATASOURCE_USERNAME=apishield `
    -e SPRING_DATASOURCE_PASSWORD=apishield_dev_pass `
    -e SPRING_DATA_REDIS_HOST=redis `
    -e SPRING_DATA_REDIS_PORT=6379 `
    -e SPRING_DATA_REDIS_DATABASE=1 `
    -e APISHIELD_UPSTREAM_BASE_URL=http://upstream-mock:8081 `
    maven:3.9.9-eclipse-temurin-21-alpine mvn -B test-compile jacoco:prepare-agent-integration failsafe:integration-test failsafe:verify jacoco:report-integration
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if (-not $SkipE2E) {
    Write-Host "`n=== [5/5] Playwright Browser End-to-End Tests ===" -ForegroundColor Cyan
    $adminToken = $env:E2E_ADMIN_TOKEN
    if (-not $adminToken) { $adminToken = $env:APISHIELD_ADMIN_TOKEN }
    if (-not $adminToken) { $adminToken = "change-me-admin-token" }

    & $docker run --rm `
        --network $composeNet `
        -v "$root\e2e:/e2e" `
        -w /e2e `
        -e E2E_BASE_URL=http://frontend `
        -e E2E_ADMIN_TOKEN=$adminToken `
        mcr.microsoft.com/playwright:v1.50.0-noble sh -c "npm install --no-audit --no-fund && npx playwright test"
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

Write-Host "`nAll API Shield Pro automated test suites passed!" -ForegroundColor Green
