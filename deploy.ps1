# deploy.ps1 - Deploy budget-by-defo to AWS App Runner
# Usage: .\deploy.ps1 [-Region us-east-1]

param(
    [string]$Region = "us-east-1"
)

$ErrorActionPreference = "Stop"

$ECR_REPO = "budget-by-defo"
$AWS_REGION = $Region

function Write-Step($msg) { Write-Host "`n==> $msg" -ForegroundColor Cyan }
function Write-OK($msg)   { Write-Host "    OK: $msg" -ForegroundColor Green }
function Write-Fail($msg) { Write-Host "    FAIL: $msg" -ForegroundColor Red }

# Use for any failure once a new version may be on its way.
function Stop-Unconfirmed($msg) {
    Write-Fail $msg
    Write-Host "`nThe new version is not confirmed. The previous version may still be running. If that is the version without sign-in, the app is still open to anyone." -ForegroundColor Red
    exit 1
}

# ── 1. Resolve AWS account ID ──────────────────────────────────────────────
Write-Step "Resolving AWS account ID..."
$AWS_ACCOUNT_ID = aws sts get-caller-identity --query Account --output text
if (-not $AWS_ACCOUNT_ID) { Write-Fail "Could not resolve AWS account ID. Is the AWS CLI configured?"; exit 1 }
Write-OK "Account: $AWS_ACCOUNT_ID  |  Region: $AWS_REGION"

$ECR_URI = "$AWS_ACCOUNT_ID.dkr.ecr.$AWS_REGION.amazonaws.com"
$IMAGE_URI = "$ECR_URI/${ECR_REPO}:latest"

# ── 2. Check the App Runner service and its sign-in settings ────────────────
# Reads only the NAMES of the settings, never their values.
Write-Step "Checking App Runner service and sign-in settings..."
$APP_RUNNER_SERVICE = "$ECR_REPO-service"
$SERVICE_ARN = aws apprunner list-services --region $AWS_REGION `
    --query "ServiceSummaryList[?ServiceName=='$APP_RUNNER_SERVICE'].ServiceArn" `
    --output text
if (-not $SERVICE_ARN) { Write-Fail "Could not find App Runner service '$APP_RUNNER_SERVICE' in $AWS_REGION"; exit 1 }

$SERVICE_STATUS = aws apprunner describe-service --service-arn $SERVICE_ARN --region $AWS_REGION `
    --query "Service.Status" --output text
if ($LASTEXITCODE -ne 0) { Write-Fail "Could not read the App Runner service status"; exit 1 }
if ($SERVICE_STATUS -ne "RUNNING") {
    Write-Fail "The service is $SERVICE_STATUS, not RUNNING. If it is paused, resume it in the App Runner console. If an update is in progress, wait for it to finish. Then run this script again."
    exit 1
}

$SERVICE_URL = aws apprunner describe-service --service-arn $SERVICE_ARN --region $AWS_REGION `
    --query "Service.ServiceUrl" --output text
if ($LASTEXITCODE -ne 0 -or -not $SERVICE_URL -or $SERVICE_URL -eq "None") { Write-Fail "Could not read the service address"; exit 1 }

$settingNames = @()
foreach ($kind in "RuntimeEnvironmentVariables", "RuntimeEnvironmentSecrets") {
    $query = 'keys(Service.SourceConfiguration.ImageRepository.ImageConfiguration.' + $kind + ' || `{}`)'
    $names = aws apprunner describe-service --service-arn $SERVICE_ARN --region $AWS_REGION --query $query --output text
    if ($LASTEXITCODE -ne 0) { Write-Fail "Could not read the service's setting names"; exit 1 }
    $settingNames += @("$names" -split '\s+' | Where-Object { $_ })
}

$requiredSettings = "BUDGET_AUTH_GOOGLE_CLIENT_ID", "BUDGET_AUTH_GOOGLE_CLIENT_SECRET", "BUDGET_AUTH_ALLOWED_EMAILS"
$missingSettings = @($requiredSettings | Where-Object { $settingNames -notcontains $_ })
if ($missingSettings.Count -gt 0) {
    Write-Fail "Missing App Runner settings: $($missingSettings -join ', '). Add them before deploying (see README.md)."
    exit 1
}
if ($settingNames -contains "BUDGET_AUTH_LOCAL_MODE") {
    Write-Fail "BUDGET_AUTH_LOCAL_MODE is set in App Runner. It turns sign-in off and must never be set there. Remove it first."
    exit 1
}
Write-OK "Service is running and the sign-in settings are present"

# ── 3. Authenticate Docker with ECR ────────────────────────────────────────
# Note: --password is used instead of --password-stdin because Docker Desktop's
# Windows credential helper (credsStore: desktop) does not handle piped stdin
# correctly and returns 400. The security warning from Docker is expected.
Write-Step "Authenticating Docker with ECR..."
$loginPassword = aws ecr get-login-password --region $AWS_REGION
if ($LASTEXITCODE -ne 0) { Write-Fail "Failed to get ECR login password"; exit 1 }
docker login --username AWS --password $loginPassword $ECR_URI
if ($LASTEXITCODE -ne 0) { Write-Fail "Docker ECR login failed"; exit 1 }
Write-OK "Docker authenticated with ECR"

# ── 4. Build Docker image ───────────────────────────────────────────────────
Write-Step "Building Docker image..."
docker build -t $ECR_REPO .
if ($LASTEXITCODE -ne 0) { Write-Fail "Docker build failed. Nothing was deployed."; exit 1 }
Write-OK "Image built: $ECR_REPO"

# ── 5. Tag and push to ECR ─────────────────────────────────────────────────
Write-Step "Tagging and pushing image to ECR..."
docker tag "${ECR_REPO}:latest" $IMAGE_URI
if ($LASTEXITCODE -ne 0) { Write-Fail "Docker tag failed. Nothing was deployed."; exit 1 }
docker push $IMAGE_URI
if ($LASTEXITCODE -ne 0) { Stop-Unconfirmed "Docker push failed" }
Write-OK "Pushed: $IMAGE_URI"

# ── 6. Trigger App Runner redeployment ─────────────────────────────────────
Write-Step "Triggering App Runner redeployment..."
$OPERATION_ID = aws apprunner start-deployment --service-arn $SERVICE_ARN --region $AWS_REGION `
    --query "OperationId" --output text
if ($LASTEXITCODE -ne 0 -or -not $OPERATION_ID) {
    Stop-Unconfirmed "Could not start the deployment. If automatic deployments are on, the push may already have started one: check the App Runner console."
}
Write-OK "Deployment triggered for service: $SERVICE_ARN"
Write-Host "   Monitor: https://$AWS_REGION.console.aws.amazon.com/apprunner/home?region=$AWS_REGION#/services" -ForegroundColor DarkGray

# ── 7. Wait for the rollout ─────────────────────────────────────────────────
Write-Step "Waiting for the rollout to finish (up to 20 minutes)..."
$deadline = (Get-Date).AddMinutes(20)
$operationStatus = ""
while ($true) {
    # A failed or empty lookup is retried until the deadline.
    $operationStatus = aws apprunner list-operations --service-arn $SERVICE_ARN --region $AWS_REGION `
        --query "OperationSummaryList[?Id=='$OPERATION_ID'].Status | [0]" --output text
    if ($operationStatus -in "SUCCEEDED", "FAILED", "ROLLBACK_FAILED", "ROLLBACK_SUCCEEDED") { break }
    if ((Get-Date) -ge $deadline) { Stop-Unconfirmed "The rollout did not finish within 20 minutes (last status: $operationStatus)" }
    Write-Host "    Status: $operationStatus"
    Start-Sleep -Seconds 15
}
if ($operationStatus -ne "SUCCEEDED") { Stop-Unconfirmed "The rollout ended with status $operationStatus" }
Write-OK "Rollout finished"

# ── 8. Confirm the running app requires sign-in ─────────────────────────────
Write-Step "Checking that the app refuses signed-out requests..."
$APP_URL = "https://$SERVICE_URL"

# The response body is discarded: on a version without sign-in it would be real budget data.
$apiCode = curl.exe -s -o NUL -w "%{http_code}" --max-time 30 "$APP_URL/api/savings/accounts"
if ($apiCode -ne "401") { Stop-Unconfirmed "A signed-out request for savings accounts returned $apiCode instead of 401" }
Write-OK "Signed-out data requests are refused"

$authStatus = "$(curl.exe -s --max-time 30 "$APP_URL/api/auth/status")"
if ($authStatus -notmatch '"signInRequired"\s*:\s*true') { Stop-Unconfirmed "The app does not report that sign-in is required" }
Write-OK "Sign-in is required"

$healthCode = curl.exe -s -o NUL -w "%{http_code}" --max-time 30 "$APP_URL/actuator/health"
if ($healthCode -ne "200") { Stop-Unconfirmed "The health check returned $healthCode instead of 200" }
Write-OK "Health check passed"

Write-Host "`nDeployment complete. The new version is running and requires sign-in." -ForegroundColor Green
