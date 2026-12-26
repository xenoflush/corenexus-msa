param(
  [string]$GatewayUrl = "http://localhost:8080",
  [string]$Passcode = $env:NEXUS_DEMO_PASSCODE,
  [int]$AsyncWaitSeconds = 15
)

$ErrorActionPreference = "Stop"

if ([string]::IsNullOrWhiteSpace($Passcode)) {
  Write-Error "Passcode is required. Pass -Passcode or set NEXUS_DEMO_PASSCODE environment variable."
  exit 1
}

$script:Passed = 0
$script:Failed = 0
$runTag = [DateTime]::UtcNow.ToString("yyyyMMddHHmmss")

function Invoke-Api {
  param(
    [string]$Method,
    [string]$Path,
    [string]$Token = $null,
    [object]$Body = $null
  )
  $headers = @{}
  if (-not [string]::IsNullOrWhiteSpace($Token)) {
    $headers["Authorization"] = "Bearer $Token"
  }
  $uri = "$GatewayUrl$Path"
  try {
    if ($null -ne $Body) {
      $json = $Body | ConvertTo-Json -Depth 8 -Compress
      $resp = Invoke-WebRequest -Method $Method -Uri $uri -Headers $headers -ContentType "application/json" -Body $json -UseBasicParsing -TimeoutSec 15
    } else {
      $resp = Invoke-WebRequest -Method $Method -Uri $uri -Headers $headers -UseBasicParsing -TimeoutSec 15
    }
    $parsed = $null
    if (-not [string]::IsNullOrWhiteSpace($resp.Content)) {
      $parsed = $resp.Content | ConvertFrom-Json
    }
    return @{ Status = [int]$resp.StatusCode; Body = $parsed; Raw = $resp.Content; Headers = $resp.Headers }
  } catch {
    $httpResp = $_.Exception.Response
    if ($null -eq $httpResp) {
      throw
    }
    $statusCode = [int]$httpResp.StatusCode.value__
    $reader = New-Object System.IO.StreamReader($httpResp.GetResponseStream())
    $rawBody = $reader.ReadToEnd()
    $reader.Close()
    $parsed = $null
    try {
      if (-not [string]::IsNullOrWhiteSpace($rawBody)) {
        $parsed = $rawBody | ConvertFrom-Json
      }
    } catch {}
    return @{ Status = $statusCode; Body = $parsed; Raw = $rawBody; Headers = $httpResp.Headers }
  }
}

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

function Get-Token {
  param([string]$Username)
  $res = Invoke-Api -Method "POST" -Path "/api/v1/auth/login" -Body @{ username = $Username; password = $Passcode }
  if ($res.Status -ne 200) {
    throw "Login failed for $Username (HTTP $($res.Status))"
  }
  return $res.Body.data.accessToken
}

Write-Host "=== CoreNexus Live E2E QA (Tag: $runTag) ==="

# 1. Auth & RBAC Matrix + Logout Revocation
$unauth = Invoke-Api -Method "GET" -Path "/api/v1/orders"
Assert-Check "Unauthenticated GET /orders returns 401" ($unauth.Status -eq 401) "status=$($unauth.Status)"
Assert-Check "HSTS header present" ($null -ne $unauth.Headers["Strict-Transport-Security"]) "missing HSTS"

$engineerToken = Get-Token -Username "engineer1"
$engBilling = Invoke-Api -Method "GET" -Path "/api/v1/billing/charges" -Token $engineerToken
Assert-Check "ENGINEER blocked from GET /billing/charges (403)" ($engBilling.Status -eq 403) "status=$($engBilling.Status)"

$engAudit = Invoke-Api -Method "GET" -Path "/api/v1/crm/ai-audits" -Token $engineerToken
Assert-Check "ENGINEER blocked from GET /crm/ai-audits (403)" ($engAudit.Status -eq 403) "status=$($engAudit.Status)"

$adminToken = Get-Token -Username "admin1"
$logoutToken = Get-Token -Username "agent1"
$logoutRes = Invoke-Api -Method "POST" -Path "/api/v1/auth/logout" -Token $logoutToken
Assert-Check "POST /auth/logout succeeds (200)" ($logoutRes.Status -eq 200) "status=$($logoutRes.Status)"
$reused = Invoke-Api -Method "GET" -Path "/api/v1/orders" -Token $logoutToken
Assert-Check "Revoked token rejected after logout (401)" ($reused.Status -eq 401) "status=$($reused.Status)"

# 2. EPC Draft -> Publish -> Retire & Cache Invalidation
$agentToken = Get-Token -Username "agent1"
$billingToken = Get-Token -Username "billing1"
$prodCode = "QA-LIFE-$runTag"
$draftRes = Invoke-Api -Method "POST" -Path "/api/v1/epc/products" -Token $adminToken -Body @{
  productCode = $prodCode
  productName = "QA Lifecycle Product"
  lineType = "AI_SUBSCRIPTION"
  monthlyFee = 15000
  cfsSpecCode = "CFS-AI-QA"
  rfsSpecCode = "RFS-AI-KEY"
  entityBrand = "MOBILE_BRAND"
  pricingModel = "SUBSCRIPTION"
  unitPrice = 10
  lifecycleStatus = "DRAFT"
}
Assert-Check "Create DRAFT product (200)" ($draftRes.Status -eq 200) "status=$($draftRes.Status) $($draftRes.Raw)"

$partyRes = Invoke-Api -Method "POST" -Path "/api/v1/parties" -Token $agentToken -Body @{
  partyType = "INDIVIDUAL"
  partyName = "홍길동QA"
  identifierNo = "920101-1234567"
  phoneNumber = "010-5555-7777"
  customerSegment = "VIP_FAMILY"
  monthlyDataGb = 80
}
Assert-Check "Create QA party (200)" ($partyRes.Status -eq 200) "status=$($partyRes.Status)"
$partyId = [int64]$partyRes.Body.data.partyId

$orderDraft = Invoke-Api -Method "POST" -Path "/api/v1/orders" -Token $agentToken -Body @{
  idempotencyKey = "QA-DRAFT-$runTag"
  partyId = $partyId
  productCode = $prodCode
  offeringCode = $null
  partnerCode = $null
  orderChannel = "AI_SUBSCRIPTION"
  orderType = "NEW"
  billingAccountId = $null
  sourceOrderNo = $null
  wiredSpec = $null
}
Assert-Check "Order DRAFT product rejected (400)" ($orderDraft.Status -eq 400) "status=$($orderDraft.Status)"

$pubRes = Invoke-Api -Method "POST" -Path "/api/v1/epc/products/$prodCode/publish" -Token $adminToken
Assert-Check "Publish product (200)" ($pubRes.Status -eq 200) "status=$($pubRes.Status)"
Start-Sleep -Seconds 2

$orderPub = Invoke-Api -Method "POST" -Path "/api/v1/orders" -Token $agentToken -Body @{
  idempotencyKey = "QA-PUB-$runTag"
  partyId = $partyId
  productCode = $prodCode
  offeringCode = $null
  partnerCode = $null
  orderChannel = "AI_SUBSCRIPTION"
  orderType = "NEW"
  billingAccountId = $null
  sourceOrderNo = $null
  wiredSpec = $null
}
Assert-Check "Order PUBLISHED product succeeds (200)" ($orderPub.Status -eq 200) "status=$($orderPub.Status) $($orderPub.Raw)"

$retireRes = Invoke-Api -Method "POST" -Path "/api/v1/epc/products/$prodCode/retire" -Token $adminToken
Assert-Check "Retire product (200)" ($retireRes.Status -eq 200) "status=$($retireRes.Status)"
Start-Sleep -Seconds 2

$orderRetired = Invoke-Api -Method "POST" -Path "/api/v1/orders" -Token $agentToken -Body @{
  idempotencyKey = "QA-RET-$runTag"
  partyId = $partyId
  productCode = $prodCode
  offeringCode = $null
  partnerCode = $null
  orderChannel = "AI_SUBSCRIPTION"
  orderType = "NEW"
  billingAccountId = $null
  sourceOrderNo = $null
  wiredSpec = $null
}
Assert-Check "Order RETIRED product rejected (400)" ($orderRetired.Status -eq 400) "status=$($orderRetired.Status)"

# 3. Multi-Account 1:N BUNDLE -> Field Complete -> Billing Statement Account 2
$accRes = Invoke-Api -Method "POST" -Path "/api/v1/parties/$partyId/accounts" -Token $agentToken -Body @{
  accountName = "QA 가족결합 2번계정"
  accountType = "FAMILY_BUNDLE"
  billingCycleDay = 15
  consolidated = $true
}
Assert-Check "Create 2nd billing account (200)" ($accRes.Status -eq 200) "status=$($accRes.Status)"
$secondAccountId = [int64]$accRes.Body.data.accountId

$null = Invoke-Api -Method "POST" -Path "/api/v1/fulfillment/resources" -Token $engineerToken -Body @{
  resourceId = "OLT-QA-$runTag"
  resourceType = "WIRED_PORT"
}
$null = Invoke-Api -Method "POST" -Path "/api/v1/fulfillment/resources" -Token $engineerToken -Body @{
  resourceId = "STB-QA-$runTag"
  resourceType = "MEDIA_STB"
}
$null = Invoke-Api -Method "POST" -Path "/api/v1/fulfillment/resources" -Token $engineerToken -Body @{
  resourceId = "MSISDN-QA-$runTag"
  resourceType = "MSISDN"
}

$preferredDate = [DateTime]::UtcNow.AddDays(1).ToString("yyyy-MM-dd")
$bundleRes = Invoke-Api -Method "POST" -Path "/api/v1/orders" -Token $agentToken -Body @{
  idempotencyKey = "QA-BND-$runTag"
  partyId = $partyId
  productCode = "IPTV-GIGA-BUNDLE"
  offeringCode = $null
  partnerCode = $null
  orderChannel = "BUNDLE"
  orderType = "NEW"
  billingAccountId = $secondAccountId
  sourceOrderNo = $null
  wiredSpec = @{
    installZip = "04550"
    installAddress = "서울 중구 을지로 100"
    preferredDate = $preferredDate
    cpeModelCode = "ONT-AX6000"
    lineCheckPass = $true
  }
}
Assert-Check "Create BUNDLE order on 2nd account (200)" ($bundleRes.Status -eq 200) "status=$($bundleRes.Status) $($bundleRes.Raw)"
$bundleOrderNo = $bundleRes.Body.data.orderNo
$soList = $bundleRes.Body.data.serviceOrders
Assert-Check "BUNDLE decomposed into >=2 ServiceOrders" ($soList.Count -ge 2) "count=$($soList.Count)"

$tasksRes = Invoke-Api -Method "GET" -Path "/api/v1/fulfillment/tasks?page=0&size=50" -Token $engineerToken
$soNos = @($soList | ForEach-Object { $_.serviceOrderNo })
$bundleTask = $tasksRes.Body.data.items | Where-Object { $soNos -contains $_.serviceOrderNo -and $_.taskStatus -eq "ALLOCATED" } | Select-Object -First 1
Assert-Check "Found ALLOCATED wired task for BUNDLE" ($null -ne $bundleTask) "order=$bundleOrderNo"
if ($null -ne $bundleTask) {
  $completeRes = Invoke-Api -Method "POST" -Path "/api/v1/fulfillment/tasks/$($bundleTask.taskId)/complete" -Token $engineerToken -Body @{
    reasonOrMemo = "QA 현장 개통 완료"
  }
  Assert-Check "Complete wired task (200)" ($completeRes.Status -eq 200) "status=$($completeRes.Status)"
}

$billingYm = [DateTime]::UtcNow.ToString("yyyyMM")
$acc2Total = 0
for ($i = 0; $i -lt $AsyncWaitSeconds; $i++) {
  Start-Sleep -Seconds 1
  $stmtRes = Invoke-Api -Method "GET" -Path "/api/v1/billing/account-statements?billingYm=$billingYm&page=0&size=50" -Token $billingToken
  if ($stmtRes.Status -eq 200) {
    $row = $stmtRes.Body.data.items | Where-Object { [int64]$_.accountId -eq $secondAccountId } | Select-Object -First 1
    if ($null -ne $row -and [decimal]$row.grandTotal -gt 0) {
      $acc2Total = [decimal]$row.grandTotal
      break
    }
  }
}
Assert-Check "2nd billing account statement grandTotal > 0" ($acc2Total -gt 0) "accountId=$secondAccountId total=$acc2Total"

# 4. Cancel Saga & Cross-Discount Guard
$cancelRes = Invoke-Api -Method "POST" -Path "/api/v1/orders/$bundleOrderNo/cancel" -Token $agentToken -Body @{
  reasonOrMemo = "QA 당일 취소 검증"
}
Assert-Check "Cancel BUNDLE order (200)" ($cancelRes.Status -eq 200) "status=$($cancelRes.Status)"
Start-Sleep -Seconds 2
$discountGuard = Invoke-Api -Method "POST" -Path "/api/v1/billing/bundle-discount" -Token $billingToken -Body @{
  partyId = $partyId
  orderNo = $orderPub.Body.data.orderNo
  billingYm = $billingYm
}
Assert-Check "Cross-discount blocked when <2 active lines (400)" ($discountGuard.Status -eq 400) "status=$($discountGuard.Status) $($discountGuard.Raw)"

# 5. Zero-PII Hybrid AI & Audit Verification
$ticketRes = Invoke-Api -Method "POST" -Path "/api/v1/crm/tickets" -Token $agentToken -Body @{
  partyId = $partyId
  relatedOrderNo = $bundleOrderNo
  category = "RETENTION"
  summary = "홍길동QA 고객 010-5555-7777 주민 920101-1234567 해지 문의"
}
Assert-Check "Create retention ticket (200)" ($ticketRes.Status -eq 200) "status=$($ticketRes.Status)"
$ticketId = [int64]$ticketRes.Body.data.ticketId

$aiRes = Invoke-Api -Method "POST" -Path "/api/v1/crm/tickets/$ticketId/ai-assist" -Token $agentToken
Assert-Check "AI assist returns 200" ($aiRes.Status -eq 200) "status=$($aiRes.Status)"
$scrubbed = [string]$aiRes.Body.data.scrubbedSummary
Assert-Check "AI response excludes raw name/phone/id" (
  (-not $scrubbed.Contains("홍길동QA")) -and (-not $scrubbed.Contains("010-5555-7777")) -and (-not $scrubbed.Contains("920101-1234567"))
) "scrubbed=$scrubbed"

$auditRes = Invoke-Api -Method "GET" -Path "/api/v1/crm/ai-audits?page=0&size=10" -Token $agentToken
Assert-Check "AI audit endpoint returns 200" ($auditRes.Status -eq 200) "status=$($auditRes.Status)"
$auditRaw = $auditRes.Raw
Assert-Check "AI audit excludes raw PII" (
  (-not $auditRaw.Contains("홍길동QA")) -and (-not $auditRaw.Contains("010-5555-7777")) -and (-not $auditRaw.Contains("920101-1234567"))
) "PII leak detected in audit"

Write-Host ""
Write-Host "=== Summary: PASSED=$($script:Passed), FAILED=$($script:Failed) ==="
if ($script:Failed -gt 0) {
  exit 1
}
