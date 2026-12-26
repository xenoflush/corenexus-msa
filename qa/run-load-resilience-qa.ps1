param(
  [string]$GatewayUrl = "http://localhost:8080",
  [string]$Passcode = $env:NEXUS_DEMO_PASSCODE,
  [switch]$IncludeChaos
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($Passcode)) {
  Write-Error "Passcode is required. Pass -Passcode or set NEXUS_DEMO_PASSCODE environment variable."
  exit 1
}

$script:Passed = 0
$script:Failed = 0
$runTag = [DateTime]::UtcNow.ToString("yyyyMMddHHmmss")

function Assert-Check {
  param([string]$Name, [bool]$Condition, [string]$Detail = "")
  if ($Condition) {
    $script:Passed++
    Write-Host "[PASS] $Name" -ForegroundColor Green
  } else {
    $script:Failed++
    Write-Host "[FAIL] $Name - $Detail" -ForegroundColor Red
  }
}

$loginJson = @{ username = "agent1"; password = $Passcode } | ConvertTo-Json -Compress
$loginResp = Invoke-RestMethod -Method Post -Uri "$GatewayUrl/api/v1/auth/login" -ContentType "application/json" -Body $loginJson
$agentToken = $loginResp.data.accessToken
$engJson = @{ username = "engineer1"; password = $Passcode } | ConvertTo-Json -Compress
$engResp = Invoke-RestMethod -Method Post -Uri "$GatewayUrl/api/v1/auth/login" -ContentType "application/json" -Body $engJson
$engToken = $engResp.data.accessToken

$headersAgent = @{ Authorization = "Bearer $agentToken" }
$headersEng = @{ Authorization = "Bearer $engToken" }

$partyPayload = @{
  partyType = "INDIVIDUAL"
  partyName = "부하검증QA"
  identifierNo = "910202-1234567"
  phoneNumber = "010-4444-3333"
  customerSegment = "GENERAL"
  monthlyDataGb = 20
} | ConvertTo-Json -Compress
$partyId = [int64](Invoke-RestMethod -Method Post -Uri "$GatewayUrl/api/v1/parties" -Headers $headersAgent -ContentType "application/json" -Body $partyPayload).data.partyId

for ($r = 1; $r -le 10; $r++) {
  $resPayload = @{ resourceId = "MSISDN-LOAD-$runTag-$r"; resourceType = "MSISDN" } | ConvertTo-Json -Compress
  $null = Invoke-RestMethod -Method Post -Uri "$GatewayUrl/api/v1/fulfillment/resources" -Headers $headersEng -ContentType "application/json" -Body $resPayload
}

# 1. Idempotency concurrency race (15 identical requests -> 1 order)
$sameKey = "LOAD-IDEMP-$runTag"
$orderBody = @{
  idempotencyKey = $sameKey
  partyId = $partyId
  productCode = "5GX-PRIM-01"
  offeringCode = $null
  partnerCode = $null
  orderChannel = "WIRELESS"
  orderType = "NEW"
  billingAccountId = $null
  sourceOrderNo = $null
  wiredSpec = $null
} | ConvertTo-Json -Compress

$pool = [runspacefactory]::CreateRunspacePool(1, 15)
$pool.Open()
$jobs = @()
for ($i = 0; $i -lt 15; $i++) {
  $ps = [powershell]::Create()
  $ps.RunspacePool = $pool
  $null = $ps.AddScript({
    param($url, $token, $body)
    try {
      $r = Invoke-RestMethod -Method Post -Uri "$url/api/v1/orders" -Headers @{ Authorization = "Bearer $token" } -ContentType "application/json" -Body $body -TimeoutSec 15
      return @{ Status = 200; OrderNo = $r.data.orderNo; Resources = @($r.data.allocatedResources) }
    } catch {
      $code = if ($_.Exception.Response) { [int]$_.Exception.Response.StatusCode.value__ } else { 0 }
      return @{ Status = $code; OrderNo = $null; Resources = @() }
    }
  }).AddArgument($GatewayUrl).AddArgument($agentToken).AddArgument($orderBody)
  $jobs += @{ PS = $ps; Handle = $ps.BeginInvoke() }
}

$orderNos = @()
foreach ($j in $jobs) {
  $res = $j.PS.EndInvoke($j.Handle)
  $j.PS.Dispose()
  if ($res.OrderNo) { $orderNos += $res.OrderNo }
}
$uniqueOrders = @($orderNos | Select-Object -Unique)
Assert-Check "15 concurrent identical idempotencyKey produce exactly 1 orderNo" ($uniqueOrders.Count -eq 1) "unique=$($uniqueOrders.Count)"

# 2. Resource allocation concurrency race (8 distinct orders -> 0 duplicate MSISDN)
$resJobs = @()
for ($i = 1; $i -le 8; $i++) {
  $distinctBody = @{
    idempotencyKey = "LOAD-RES-$runTag-$i"
    partyId = $partyId
    productCode = "5GX-PRIM-01"
    offeringCode = $null
    partnerCode = $null
    orderChannel = "WIRELESS"
    orderType = "NEW"
    billingAccountId = $null
    sourceOrderNo = $null
    wiredSpec = $null
  } | ConvertTo-Json -Compress
  $ps = [powershell]::Create()
  $ps.RunspacePool = $pool
  $null = $ps.AddScript({
    param($url, $token, $body)
    try {
      $r = Invoke-RestMethod -Method Post -Uri "$url/api/v1/orders" -Headers @{ Authorization = "Bearer $token" } -ContentType "application/json" -Body $body -TimeoutSec 15
      return @{ Status = 200; Resources = @($r.data.allocatedResources) }
    } catch {
      return @{ Status = 500; Resources = @() }
    }
  }).AddArgument($GatewayUrl).AddArgument($agentToken).AddArgument($distinctBody)
  $resJobs += @{ PS = $ps; Handle = $ps.BeginInvoke() }
}

$assigned = @()
foreach ($j in $resJobs) {
  $res = $j.PS.EndInvoke($j.Handle)
  $j.PS.Dispose()
  $assigned += $res.Resources
}
$pool.Close()
$pool.Dispose()
$uniqueAssigned = @($assigned | Select-Object -Unique)
Assert-Check "8 concurrent wireless orders allocate 0 duplicate MSISDN" ($assigned.Count -eq $uniqueAssigned.Count -and $uniqueAssigned.Count -gt 0) "total=$($assigned.Count) unique=$($uniqueAssigned.Count)"

# 3. Rate Limit burst check (429 + Retry-After)
$got429 = $false
$gotRetryAfter = $false
for ($i = 0; $i -lt 160; $i++) {
  try {
    $null = Invoke-WebRequest -Method Get -Uri "$GatewayUrl/api/v1/msa/topology" -UseBasicParsing -TimeoutSec 5
  } catch {
    if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode.value__ -eq 429) {
      $got429 = $true
      if ($null -ne $_.Exception.Response.Headers["Retry-After"]) {
        $gotRetryAfter = $true
      }
      break
    }
  }
}
Assert-Check "Rate limit burst triggers 429 Too Many Requests" $got429 "429 not observed within 160 requests"
Assert-Check "429 response includes Retry-After header" $gotRetryAfter "missing Retry-After"

# 4. Optional Chaos / CircuitBreaker fallback check
if ($IncludeChaos) {
  Write-Host "[INFO] Pausing nexus-service-catalog for CircuitBreaker stale-cache check..."
  docker pause nexus-service-catalog | Out-Null
  try {
    Start-Sleep -Seconds 2
    $chaosBody = @{
      idempotencyKey = "LOAD-CHAOS-$runTag"
      partyId = $partyId
      productCode = "5GX-PRIM-01"
      offeringCode = $null
      partnerCode = $null
      orderChannel = "WIRELESS"
      orderType = "NEW"
      billingAccountId = $null
      sourceOrderNo = $null
      wiredSpec = $null
    } | ConvertTo-Json -Compress
    $chaosOk = $false
    try {
      $cr = Invoke-RestMethod -Method Post -Uri "$GatewayUrl/api/v1/orders" -Headers $headersAgent -ContentType "application/json" -Body $chaosBody -TimeoutSec 15
      $chaosOk = ($null -ne $cr.data.orderNo)
    } catch {}
    Assert-Check "Cached product order survives catalog pause (fallback)" $chaosOk "order failed while catalog paused"
  } finally {
    docker unpause nexus-service-catalog | Out-Null
    Write-Host "[INFO] Unpaused nexus-service-catalog."
  }
}

Write-Host ""
Write-Host "=== Load/Resilience Summary: PASSED=$($script:Passed), FAILED=$($script:Failed) ==="
if ($script:Failed -gt 0) {
  exit 1
}
