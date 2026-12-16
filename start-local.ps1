# =============================================================================
# PayPulse — start local services without Docker (Paynow mock + Spring Boot).
# =============================================================================
$ErrorActionPreference = "Stop"

$Root = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $Root

# Load .env if present (without overriding variables already set in the shell).
if (Test-Path ".env") {
    Get-Content ".env" | ForEach-Object {
        $line = $_.Trim()
        if ($line -and -not $line.StartsWith("#") -and $line.Contains("=")) {
            $idx = $line.IndexOf("=")
            $k = $line.Substring(0, $idx).Trim()
            $v = $line.Substring($idx + 1).Trim()
            if ($k -and -not [Environment]::GetEnvironmentVariable($k, "Process")) {
                [Environment]::SetEnvironmentVariable($k, $v, "Process")
            }
        }
    }
}

$env:SPRING_PROFILES_ACTIVE = "dev"
if (-not $env:SPRING_DATASOURCE_URL) { $env:SPRING_DATASOURCE_URL = "jdbc:postgresql://localhost:5432/paypulse_core" }
if (-not $env:SPRING_DATASOURCE_USERNAME) { $env:SPRING_DATASOURCE_USERNAME = "paypulse" }
if (-not $env:SPRING_DATASOURCE_PASSWORD) { $env:SPRING_DATASOURCE_PASSWORD = "change-me-postgres" }
if (-not $env:PAYNOW_INTEGRATION_ID) { $env:PAYNOW_INTEGRATION_ID = "mock-integration-id" }
if (-not $env:PAYNOW_INTEGRATION_KEY) { $env:PAYNOW_INTEGRATION_KEY = "mock-integration-key" }

if (-not (Test-Path "backend\target\paypulse-backend-0.1.0-SNAPSHOT.jar")) {
    Write-Host "Building backend jar..."
    Push-Location backend
    .\mvnw.cmd -q -DskipTests package
    Pop-Location
}

$mockUp = $false
try {
    $m = Invoke-RestMethod "http://localhost:8090/health" -TimeoutSec 2
    if ($m.status -eq "UP") { $mockUp = $true }
} catch {}
if ($mockUp) {
    Write-Host "Paynow mock already running on http://localhost:8090"
} else {
    Write-Host "Starting Paynow mock on http://localhost:8090 ..."
    Start-Process -FilePath "node" `
        -ArgumentList "tools\paynow-mock\server.js" `
        -WorkingDirectory $Root `
        -WindowStyle Minimized
}

$backendUp = $false
try {
    $b = Invoke-RestMethod "http://localhost:8080/actuator/health" -TimeoutSec 2
    if ($b.status -eq "UP") { $backendUp = $true }
} catch {}
if ($backendUp) {
    Write-Host "PayPulse backend already running on http://localhost:8080"
} else {
    Write-Host "Starting PayPulse backend on http://localhost:8080 (profile=dev) ..."
    Start-Process -FilePath "java" `
        -ArgumentList "-jar", "backend\target\paypulse-backend-0.1.0-SNAPSHOT.jar" `
        -WorkingDirectory $Root `
        -WindowStyle Minimized
}

Write-Host "Waiting for http://localhost:8080/actuator/health ..."
for ($i = 0; $i -lt 90; $i++) {
    try {
        $health = Invoke-RestMethod "http://localhost:8080/actuator/health" -TimeoutSec 2
        if ($health.status -eq "UP") {
            Write-Host ""
            Write-Host "PayPulse is UP:" -ForegroundColor Green
            Write-Host "  Backend API : http://localhost:8080/swagger-ui.html"
            Write-Host "  Paynow Mock : http://localhost:8090/health"
            Write-Host "  Web Console : https://paypulse-admin-liard.vercel.app (or: cd agent_admin_app; flutter run -d chrome --web-port 3000)"
            exit 0
        }
    } catch {}
    Start-Sleep -Seconds 2
}

Write-Warning "Backend is still starting. Check the minimized Java window or http://localhost:8080/actuator/health."
