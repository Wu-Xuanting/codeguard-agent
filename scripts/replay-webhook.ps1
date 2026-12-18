param(
    [Parameter(Mandatory = $true)]
    [string]$Owner,

    [Parameter(Mandatory = $true)]
    [string]$Repo,

    [Parameter(Mandatory = $true)]
    [int]$PrNumber,

    [string]$Action = "opened",
    [string]$HeadSha = "local-replay-head-sha",
    [string]$BaseSha = "local-replay-base-sha",
    [string]$Title = "Local Replay PR",
    [string]$Secret = "",
    [string]$BaseUrl = "http://localhost:8080"
)

$ErrorActionPreference = "Stop"

# 优先使用命令行参数，其次读取 .env 中的 GITHUB_WEBHOOK_SECRET，最后回退本地默认值
if ([string]::IsNullOrWhiteSpace($Secret)) {
    $envFile = Join-Path (Split-Path -Parent $PSScriptRoot) ".env"
    if (Test-Path $envFile) {
        Get-Content $envFile | ForEach-Object {
            if ($_ -match '^\s*GITHUB_WEBHOOK_SECRET\s*=\s*(.+?)\s*$') {
                $Secret = $Matches[1].Trim('"').Trim("'")
            }
        }
    }
}
if ([string]::IsNullOrWhiteSpace($Secret)) {
    $Secret = "codeguard-local-dev-secret"
}

$payloadObj = @{
    action       = $Action
    number       = $PrNumber
    pull_request = @{
        title = $Title
        head  = @{ sha = $HeadSha; ref = "replay-head" }
        base  = @{ sha = $BaseSha; ref = "main" }
    }
    repository   = @{
        name      = $Repo
        full_name = "$Owner/$Repo"
        owner     = @{ login = $Owner }
    }
}

$jsonBody = $payloadObj | ConvertTo-Json -Depth 6 -Compress
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$bodyBytes = $utf8NoBom.GetBytes($jsonBody)
$secretBytes = $utf8NoBom.GetBytes($Secret)

$hmac = New-Object System.Security.Cryptography.HMACSHA256 -ArgumentList (,$secretBytes)
try {
    $hashBytes = $hmac.ComputeHash($bodyBytes)
} finally {
    $hmac.Dispose()
}

$hexHash = ([System.BitConverter]::ToString($hashBytes) -replace '-', '').ToLowerInvariant()
$signature = "sha256=$hexHash"
$deliveryId = "replay-" + [guid]::NewGuid().ToString("N").Substring(0, 8)

$headers = @{
    "X-GitHub-Event"      = "pull_request"
    "X-GitHub-Delivery"   = $deliveryId
    "X-Hub-Signature-256" = $signature
}

Write-Host "[CodeGuard Replay] Target: $BaseUrl/api/webhooks/github" -ForegroundColor Cyan
Write-Host "[CodeGuard Replay] PR:     $Owner/$Repo#$PrNumber (action=$Action, delivery=$deliveryId)" -ForegroundColor Cyan
Write-Host "[CodeGuard Replay] Sig:    $signature" -ForegroundColor DarkGray

$response = Invoke-WebRequest `
    -Uri "$BaseUrl/api/webhooks/github" `
    -Method Post `
    -Headers $headers `
    -ContentType "application/json; charset=utf-8" `
    -Body $bodyBytes `
    -UseBasicParsing

Write-Host "[CodeGuard Replay] HTTP $($response.StatusCode)" -ForegroundColor Green
Write-Host $response.Content
