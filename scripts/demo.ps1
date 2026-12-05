<#
  Runs the demo from docs/demo.md (register a customer, then the four scenarios) against a running backend and checks each result.
  Needs the demo data (DEV_SEED_ENABLED=true) and one North-branch service that has no job yet,
  so run it once per fresh database (docker compose down -v resets it).

  ./scripts/demo.ps1                              # http://localhost:8080
  ./scripts/demo.ps1 -BaseUrl http://localhost:8081
#>
param([string] $BaseUrl = 'http://localhost:8080')

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$http = [System.Net.Http.HttpClient]::new()
$api = "$BaseUrl/api/v1"
$failures = 0

# One HTTP call; never throws on 4xx/5xx so the script can check the status itself.
function Call($Method, $Url, $Token = $null, $Body = $null, $Headers = @{}, $Bytes = $null, $ContentType = $null) {
  $request = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::new($Method), $Url)
  if ($Token) { $request.Headers.Authorization = [System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token) }
  foreach ($name in $Headers.Keys) { [void] $request.Headers.TryAddWithoutValidation($name, [string] $Headers[$name]) }
  if ($null -ne $Body) {
    $request.Content = [System.Net.Http.StringContent]::new(($Body | ConvertTo-Json -Depth 10), [Text.Encoding]::UTF8, 'application/json')
  } elseif ($null -ne $Bytes) {
    $request.Content = [System.Net.Http.ByteArrayContent]::new($Bytes)
    $request.Content.Headers.ContentType = [System.Net.Http.Headers.MediaTypeHeaderValue]::new($ContentType)
  }
  $response = $http.SendAsync($request).GetAwaiter().GetResult()
  $text = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
  [pscustomobject]@{
    Status   = [int] $response.StatusCode
    Replayed = $response.Headers.Contains('Idempotency-Replayed')
    Json     = if ($text) { try { $text | ConvertFrom-Json } catch { $null } } else { $null }
  }
}

function Check($Name, $Condition) {
  if ($Condition) { Write-Host "  PASS  $Name" -ForegroundColor Green }
  else { Write-Host "  FAIL  $Name" -ForegroundColor Red; $script:failures++ }
}

function Step($Title) { Write-Host "`n$Title" -ForegroundColor Cyan }

function Login($Email) {
  $result = Call 'POST' "$api/auth/login" -Body @{ email = $Email; password = 'Demo@1234' }
  if ($result.Status -ne 200) { throw "Cannot log in as $Email (is the demo data loaded?)" }
  $result.Json.accessToken
}

# A job with one device, one material and a version number the engineer "last saw".
function Completion($SyncId, $BaseVersion, $Serial, $EvidenceIds = @()) {
  @{
    syncId = $SyncId
    baseVersion = $BaseVersion
    completedAtClient = (Get-Date).ToUniversalTime().ToString('o')
    notes = 'Router placed in the hallway.'
    devices = @(@{ deviceType = 'ONT'; manufacturer = 'Huawei'; model = 'HG8010H'; serialNumber = $Serial; macAddress = '00:1a:2b:3c:4d:5e'; action = 'INSTALLED' })
    materials = @(@{ itemCode = 'CBL-CAT6'; description = 'Cat6 cable'; quantity = 25; unit = 'm' })
    evidenceIds = @($EvidenceIds)
  }
}

# Creates a job for a free North service, assigns it to engineer1 and returns the assigned job.
function NewAssignedJob($Manager, $Engineer, $Services) {
  $service = $Services | Select-Object -First 1
  $created = Call 'POST' "$api/installation-jobs" $Manager @{ serviceId = $service.serviceId } @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
  if ($created.Status -ne 201) { throw "Cannot create a job (status $($created.Status))" }
  $assigned = Call 'POST' "$api/installation-jobs/$($created.Json.id)/assign" $Manager @{ engineerId = $Engineer } @{ 'If-Match' = "`"$($created.Json.version)`"" }
  $assigned.Json
}

Step '0. Register a customer, sell a plan, and prepare two jobs for engineer1 in the North branch'
$health = Call 'GET' "$BaseUrl/actuator/health"
if ($health.Status -ne 200) { throw "Backend not reachable at $BaseUrl" }
$manager = Login 'manager.north@example.test'
$engineer = Login 'engineer1@example.test'
$otherBranchManager = Login 'manager.south@example.test'
$otherBranchEngineer = Login 'engineer2@example.test'
$engineerId = (Call 'GET' "$api/me" $engineer).Json.id

$branchId = (Call 'GET' "$api/me" $manager).Json.grants[0].branchId
$adminToken = Login 'admin@example.test'

# 0. The office registers a customer and sells a plan; the new service is ready for a job.
$phone = '+97798' + (Get-Random -Minimum 10000000 -Maximum 99999999)
$customer = Call 'POST' "$api/customers" $manager @{
  branchId = $branchId; fullName = 'Demo Customer'; phone = $phone
  address = @{ label = 'Home'; line1 = '7 River Street'; city = 'Pune'; postalCode = '411001'; country = 'IN' }
} @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$plan = (Call 'GET' "$api/plans" $manager).Json | Select-Object -First 1
$newService = Call 'POST' "$api/customers/$($customer.Json.id)/services" $manager @{
  addressId = $customer.Json.addresses[0].id; planId = $plan.planId; planVersionNumber = $plan.planVersionNumber
} @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$duplicate = Call 'POST' "$api/customers" $manager @{
  branchId = $branchId; fullName = 'Demo Customer Again'; phone = $phone
  address = @{ label = 'Home'; line1 = '1 Other Road'; city = 'Pune'; postalCode = '411001'; country = 'IN' }
} @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
Check 'customer registered (201) with a number and an address' (($customer.Status -eq 201) -and ($customer.Json.addresses.Count -eq 1))
Check 'plan sold: the service is PENDING' (($newService.Status -eq 201) -and ($newService.Json.status -eq 'PENDING'))
Check 'the same phone again in the branch is refused (409)' ($duplicate.Status -eq 409)
Check 'the admin cannot read customers (403)' ((Call 'GET' "$api/customers" $adminToken).Status -eq 403)
Check 'the South manager cannot see this customer (404)' ((Call 'GET' "$api/customers/$($customer.Json.id)" $otherBranchManager).Status -eq 404)
$registered = (Call 'GET' "$api/audit-records?entityType=Customer" $adminToken).Json.content
Check 'the admin sees the registration in the audit log' ($null -ne ($registered | Where-Object { $_.action -eq 'customer.registered' }))

# 0b. Only the admin makes plans; a new plan is a draft until it is published.
$planCode = 'DEMO-' + (Get-Random -Minimum 10000 -Maximum 99999)
$terms = @{ price = 1199; currency = 'INR'; billingPeriod = 'MONTHLY'; contractMonths = 12; benefits = @{ speedMbps = 200 } }
$newPlan = Call 'POST' "$api/plans" $adminToken @{ code = $planCode; name = "Demo Plan $planCode"; terms = $terms }
Check 'the admin creates a plan: a draft, version 1 (201)' (($newPlan.Status -eq 201) -and ($newPlan.Json.versions[0].status -eq 'DRAFT'))
Check 'a manager cannot create a plan (403)' ((Call 'POST' "$api/plans" $manager @{ code = "$planCode-X"; name = 'No'; terms = $terms }).Status -eq 403)
Check 'the same plan code again is refused (409)' ((Call 'POST' "$api/plans" $adminToken @{ code = $planCode; name = 'Again'; terms = $terms }).Status -eq 409)
Check 'a draft is not for sale yet' (-not (@((Call 'GET' "$api/plans" $manager).Json) | Where-Object { $_.code -eq $planCode }))
$published = Call 'POST' "$api/plans/$($newPlan.Json.planId)/draft/publish" $adminToken
Check 'the admin publishes it: now for sale' (($published.Status -eq 200) -and (@((Call 'GET' "$api/plans" $manager).Json) | Where-Object { $_.code -eq $planCode }))
$nextTerms = $terms.Clone()
$nextTerms.price = 1299
$nextDraft = Call 'PUT' "$api/plans/$($newPlan.Json.planId)/draft" $adminToken $nextTerms
$stillSold = @((Call 'GET' "$api/plans" $manager).Json) | Where-Object { $_.code -eq $planCode }
Check 'a new price is a version 2 draft; v1 stays the one sold at 1199' (($nextDraft.Json.versions[0].versionNumber -eq 2) -and ([decimal] $stillSold.price.amount -eq 1199))

$lookup = (Call 'GET' "$api/installation-jobs/pending-services?size=100" $manager).Json.items
$free = @($lookup | Where-Object { -not $_.hasJob -and $_.serviceId -ne $newService.Json.id })
if ($free.Count -lt 1) { throw 'Need a North service without a job: reset the database (docker compose down -v) and start again.' }
$jobA = NewAssignedJob $manager $engineerId @(@{ serviceId = $newService.Json.id })
$jobB = NewAssignedJob $manager $engineerId @($free[0])
Check "jobs $($jobA.jobNumber) and $($jobB.jobNumber) are ASSIGNED to engineer1" (($jobA.status -eq 'ASSIGNED') -and ($jobB.status -eq 'ASSIGNED'))

Step '1. Complete a job (the engineer was offline; the queued submission is sent after reconnecting)'
$pull = (Call 'GET' "$api/installation-jobs/mine" $engineer).Json
$mine = $pull.items | Where-Object { $_.id -eq $jobA.id }
Check 'engineer pulls the job with its version' ($null -ne $mine)
$slot = (Call 'POST' "$api/installation-jobs/$($jobA.id)/evidence" $engineer @{ clientFileId = [guid]::NewGuid().ToString(); kind = 'PHOTO'; contentType = 'image/jpeg'; sizeBytes = 1024 }).Json
$photo = New-Object byte[] 1024
(New-Object Random).NextBytes($photo)
$upload = Call 'PUT' $slot.uploadUrl -Bytes $photo -ContentType 'image/jpeg'
Check 'photo uploaded straight to storage with the signed URL' ($upload.Status -eq 200)
$sha = ([System.BitConverter]::ToString([System.Security.Cryptography.SHA256]::Create().ComputeHash($photo)) -replace '-', '').ToLower()
$confirmed = Call 'POST' "$api/installation-jobs/$($jobA.id)/evidence/$($slot.id)/uploaded" $engineer @{ sha256 = $sha }
Check 'upload confirmed with its SHA-256' ($confirmed.Status -eq 200)
$syncId = [guid]::NewGuid().ToString()
$serial = "DEMO-$([guid]::NewGuid().ToString('N').Substring(0, 10).ToUpper())"
# The app saves this body once and sends exactly it on every retry (same syncId, same timestamp).
$body = Completion $syncId $mine.version $serial @($slot.id)
$first = Call 'POST' "$api/installation-jobs/$($jobA.id)/completions" $engineer $body
Check 'completion accepted (201) and applied' (($first.Status -eq 201) -and ($first.Json.status -eq 'APPLIED'))

Step '2. Send the same submission again (a retry): the original result comes back'
$again = Call 'POST' "$api/installation-jobs/$($jobA.id)/completions" $engineer $body
Check 'replay returns 200 with Idempotency-Replayed' (($again.Status -eq 200) -and $again.Replayed)
Check 'replay carries the same submission id' ($again.Json.submissionId -eq $first.Json.submissionId)
$edited = $body.Clone()
$edited.notes = 'A different note'
$changed = Call 'POST' "$api/installation-jobs/$($jobA.id)/completions" $engineer $edited
Check 'same syncId with different content is refused (409 SYNC_ID_REUSED)' (($changed.Status -eq 409) -and ($changed.Json.code -eq 'SYNC_ID_REUSED'))

Step '3. The office cancels a job while the engineer is offline'
$seen = ((Call 'GET' "$api/installation-jobs/mine" $engineer).Json.items | Where-Object { $_.id -eq $jobB.id }).version
$current = (Call 'GET' "$api/installation-jobs/$($jobB.id)" $manager).Json
$cancel = Call 'POST' "$api/installation-jobs/$($jobB.id)/cancel" $manager @{ reason = 'Customer postponed the installation' } @{ 'If-Match' = "`"$($current.version)`"" }
Check 'office cancelled the job' ($cancel.Status -eq 200)
$lateSync = [guid]::NewGuid().ToString()
$late = Call 'POST' "$api/installation-jobs/$($jobB.id)/completions" $engineer (Completion $lateSync $seen "DEMO-$([guid]::NewGuid().ToString('N').Substring(0, 10).ToUpper())")
Check 'late submission is kept but parked: 409 COMPLETION_NEEDS_REVIEW' (($late.Status -eq 409) -and ($late.Json.code -eq 'COMPLETION_NEEDS_REVIEW'))
Check 'reason is JOB_CANCELLED' ($late.Json.submission.conflictReason -eq 'JOB_CANCELLED')
$queue = (Call 'GET' "$api/installation-completions" $manager).Json.items
$parked = $queue | Where-Object { $_.id -eq $late.Json.submission.submissionId }
Check 'it appears in the office review queue' ($null -ne $parked)
$approve = Call 'POST' "$api/installation-completions/$($parked.id)/resolve" $manager @{ decision = 'APPROVE'; note = 'Try to apply it' }
Check 'approving is refused because the job is cancelled (409)' ($approve.Status -eq 409)
$reject = Call 'POST' "$api/installation-completions/$($parked.id)/resolve" $manager @{ decision = 'REJECT'; note = 'Job was cancelled by the customer' }
Check 'office rejects it with a note (200, REJECTED)' (($reject.Status -eq 200) -and ($reject.Json.status -eq 'REJECTED'))

Step '4. Another branch cannot see or touch these jobs'
$peek = Call 'GET' "$api/installation-jobs/$($jobA.id)" $otherBranchManager
Check "South manager opening a North job gets 404, not 403" ($peek.Status -eq 404)
$intruder = Call 'POST' "$api/installation-jobs/$($jobA.id)/completions" $otherBranchEngineer (Completion ([guid]::NewGuid().ToString()) 0 'DEMO-OTHERBRANCH-1')
Check 'South engineer submitting for a North job gets 404' ($intruder.Status -eq 404)
$list = (Call 'GET' "$api/installation-jobs?size=100" $otherBranchManager).Json.items
Check "South manager's list contains none of them" (-not ($list | Where-Object { $_.id -in @($jobA.id, $jobB.id) }))

Write-Host ''
if ($failures -eq 0) { Write-Host 'All demo checks passed.' -ForegroundColor Green; exit 0 }
Write-Host "$failures check(s) failed." -ForegroundColor Red
exit 1
