# Isolated React + Java/ .NET pilot. Synthetic data only. No host ports.
param(
    [string]$JavaJar = "",
    [string]$FrontendDist = "",
    [string]$BaselineImage = "ainativeerp-p0-baseline:a6bc7aa",
    [string]$BaselineImageId = "sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20",
    [string]$JavaRuntimeImage = "eclipse-temurin:21-jre",
    [string]$BrowserImage = "mcr.microsoft.com/playwright:v1.49.1-jammy",
    [string]$PythonImage = "python:3.13-slim-bookworm",
    [string]$SqlImage = "mcr.microsoft.com/mssql/server:2022-latest",
    [string]$QdrantImage = "qdrant/qdrant:v1.13.2"
)

$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $false
$runId = (Get-Date -Format "yyMMddHHmmss") + (Get-Random -Maximum 65535).ToString("x4")
$work = Join-Path $env:TEMP ("ainativeerp-p2react-" + $runId)
$owned = New-Object System.Collections.Generic.List[string]
$networkId = $null
$summary = New-Object System.Collections.Generic.List[string]
$exitCode = 0
$script:saPassword = $null
$script:dotnetPass = $null
$script:javaPass = $null
$script:ProbeExit = 0

function Add-Summary([string]$line) {
    $summary.Add($line)
    Write-Output $line
}

function Test-Image([string]$name) {
    $id = & docker image inspect --format "{{.Id}}" $name 2>$null
    if ($LASTEXITCODE -ne 0) { return $null }
    return ($id | Select-Object -Last 1).Trim()
}

function Get-ProbeObject($lines) {
    $json = @($lines | Where-Object { $_ -match '^\{' } | Select-Object -Last 1)
    if (-not $json) { return $null }
    try {
        return ($json | ConvertFrom-Json)
    } catch {
        return $null
    }
}

function Invoke-Probe {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$ProbeArgs)
    $output = & docker run --rm --network $script:net -e P2_JWT_SECRET -e P2_JWT_ISSUER -e P2_JWT_AUDIENCE -e P2_ALLOWED_IDENTITIES --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p2_probe.py @ProbeArgs
    $script:ProbeExit = $LASTEXITCODE
    return @($output | ForEach-Object { "$_" })
}

function Invoke-Sql([string]$query) {
    $output = & docker exec -e "SQLCMDPASSWORD=$script:saPassword" $script:sqlName /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -W -h -1 -w 4000 -Q "SET NOCOUNT ON; $query"
    if ($LASTEXITCODE -ne 0) { throw "sqlcmd failed" }
    return @($output | ForEach-Object { "$_" })
}

function Invoke-SqlFile([string]$path) {
    $remote = "/tmp/" + [IO.Path]::GetFileName($path)
    & docker cp $path "${script:sqlName}:$remote" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker cp failed" }
    & docker exec -e "SQLCMDPASSWORD=$script:saPassword" $script:sqlName /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -i $remote | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "sql file failed" }
}

function New-OwnedContainer([string[]]$DockerArgs) {
    $id = & docker @DockerArgs
    if ($LASTEXITCODE -ne 0) { throw "docker run failed" }
    $text = ($id | Select-Object -Last 1).Trim()
    $owned.Add($text)
    return $text
}

function Add-SafeLog([string]$id, [string]$label) {
    & docker logs --tail 50 $id 2>&1 | ForEach-Object { "$_" } |
        Where-Object { $_ -notmatch '(?i)password|secret|token|jwt|pwd=|authorization' } |
        Select-Object -Last 8 |
        ForEach-Object { Add-Summary ($label + "=" + $_) }
}

function Get-Counts {
    $dash = @(Invoke-Sql "SELECT CONCAT('dash=', COUNT_BIG(*)) FROM ErpP2Synthetic.dbo.SalesDashboards;" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^dash=' })
    $orders = @(Invoke-Sql "SELECT CONCAT('openOrders=', COUNT_BIG(*)) FROM ErpP2Synthetic.dbo.SalesOrders WHERE TenantId='11111111-1111-4111-8111-111111111111' AND IsDeleted=0;" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^openOrders=' })
    if ($dash.Count -ne 1 -or $orders.Count -ne 1) { throw "count probe failed" }
    return ($dash[0] + ";" + $orders[0])
}

function Invoke-Browser([string]$scenario) {
    $out = Join-Path $work ($scenario + ".json")
    & docker run --rm --init --user root --shm-size=1g --network $script:net `
        -e P2_WEB=http://p2-web:8080 `
        -e "P2_SCENARIO=$scenario" `
        -e P2_OUT=/work/$scenario.json `
        -e P2_SHOT_DIR=/work/shots `
        -e P2_TOKEN_FILE=/work/tokens.json `
        --mount "type=bind,source=$work,target=/work" `
        $BrowserImage node /work/p2_react_browse.cjs
    $code = $LASTEXITCODE
    if (Test-Path -LiteralPath $out) {
        $raw = Get-Content -LiteralPath $out -Raw -Encoding utf8
        try {
            $obj = $raw | ConvertFrom-Json
            $ids = @($obj.failed)
            Add-Summary ("browser_" + $scenario + "=exit" + $code + " failed=" + $ids.Count + " ids=" + ($ids -join ","))
            if ($ids.Count -gt 0) { $script:exitCode = 1 }
        } catch {
            Add-Summary ("browser_" + $scenario + "=JSON_PARSE exit=" + $code)
            $script:exitCode = 1
        }
    } else {
        Add-Summary ("browser_" + $scenario + "=NO_RESULT exit=" + $code)
        $script:exitCode = 1
    }
    if ($code -eq 2) { throw ("browser scenario crashed: " + $scenario) }
}

try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw "docker cli missing" }
    if (-not $JavaJar) { throw "full run requires -JavaJar from the Lead build" }
    if (-not (Test-Path -LiteralPath $JavaJar)) { throw "JavaJar not found" }
    if (-not $FrontendDist) {
        $FrontendDist = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\..\..\..\frontend\dist"))
    }
    if (-not (Test-Path -LiteralPath (Join-Path $FrontendDist "index.html"))) { throw "frontend dist missing" }
    $pilot = @(Get-ChildItem -Path $FrontendDist -Recurse -Filter *.js | Select-String -Pattern "erp.javaPilot" -List)
    if ($pilot.Count -lt 1) { throw "frontend dist has no erp.javaPilot switch" }
    New-Item -ItemType Directory -Path $work | Out-Null
    Copy-Item -LiteralPath $JavaJar -Destination (Join-Path $work "app.jar")
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "p2_probe.py") -Destination (Join-Path $work "p2_probe.py")
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "p2_react_gateway.py") -Destination (Join-Path $work "p2_react_gateway.py")
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot "p2_react_browse.cjs") -Destination (Join-Path $work "p2_react_browse.cjs")
    Copy-Item -Recurse -LiteralPath $FrontendDist -Destination (Join-Path $work "dist")
    $jarHash = (Get-FileHash -Algorithm SHA256 -LiteralPath (Join-Path $work "app.jar")).Hash
    Add-Summary ("jar_sha256=" + $jarHash)
    Add-Summary ("frontend_pilot_hits=" + $pilot.Count)
    $baseline = Test-Image $BaselineImage
    Add-Summary ("baseline_image=" + $(if ($baseline) { $baseline } else { "ABSENT" }))
    if ($baseline -ne $BaselineImageId) { throw "baseline image is not the signed P0 id" }
    foreach ($name in @($SqlImage, $QdrantImage, $PythonImage, $JavaRuntimeImage)) {
        $present = Test-Image $name
        Add-Summary ("image=" + $name + " " + $(if ($present) { "present" } else { "ABSENT" }))
        if (-not $present -and $name -eq $JavaRuntimeImage) {
            & docker pull $JavaRuntimeImage
            if ($LASTEXITCODE -ne 0) { throw "java runtime image pull failed" }
            $present = Test-Image $name
        }
        if (-not $present) { throw "required local image missing: $name" }
    }
    $browser = Test-Image $BrowserImage
    Add-Summary ("browser_image=" + $BrowserImage + " " + $(if ($browser) { "present" } else { "ABSENT" }))
    if (-not $browser) {
        & docker pull $BrowserImage
        if ($LASTEXITCODE -ne 0) { throw "browser image pull failed" }
    }
    & docker run --rm --mount "type=bind,source=$work,target=/opt/pw" --workdir /opt/pw $BrowserImage npm install --omit=dev --no-fund --no-audit playwright@1.49.1
    if ($LASTEXITCODE -ne 0) { throw "playwright package install failed" }
    & docker run --rm --mount "type=bind,source=$work,target=/work" --workdir /work $BrowserImage node -e "require('playwright')"
    if ($LASTEXITCODE -ne 0) { throw "playwright package cannot be loaded" }
    Add-Summary "playwright_package=1.49.1"
    & docker run --rm --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p2_probe.py self-check | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "probe self-check failed" }
    Add-Summary "probe_self_check=PASS"
    $sqlLines = & docker run --rm --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p2_probe.py emit-sql
    if ($LASTEXITCODE -ne 0) { throw "emit-sql failed" }
    $sqlPath = Join-Path $work "fixture.sql"
    @($sqlLines) | Set-Content -LiteralPath $sqlPath -Encoding ascii
    @"
SET NOCOUNT ON;
USE ErpP2Synthetic;
DELETE FROM dbo.SalesDashboards;
INSERT INTO dbo.SalesDashboards (Id, StatDate, TotalOrders, TotalOrderAmount, ShippedOrders, CompletedOrders, TotalCustomers, NewCustomers, TopProducts, SalesTrend, GrowthRate, CreatedAt, CreatedBy, UpdatedAt, UpdatedBy, IsDeleted)
VALUES ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1', '2026-06-03T00:00:00', 42, 12500.25, 20, 10, 25, 2, N'[]', N'[]', -2.50, '2026-06-03T06:00:00', NULL, NULL, NULL, 0);
"@ | Set-Content -LiteralPath (Join-Path $work "snapshot.sql") -Encoding ascii
    $script:saPassword = "P2a!" + [guid]::NewGuid().ToString("N")
    $script:dotnetPass = "P2b!" + [guid]::NewGuid().ToString("N")
    $script:javaPass = "P2c!" + [guid]::NewGuid().ToString("N")
    $env:P2_JWT_SECRET = [guid]::NewGuid().ToString("N") + [guid]::NewGuid().ToString("N")
    $env:P2_JWT_ISSUER = "erp-p2-synthetic"
    $env:P2_JWT_AUDIENCE = "erp-p2-synthetic"
    $env:P2_ALLOWED_IDENTITIES = "pilot.reader@11111111-1111-4111-8111-111111111111"
    $env:ERP_SALES_PILOT_JWT_SECRET = $env:P2_JWT_SECRET
    $env:ERP_SALES_PILOT_JWT_ISSUER = $env:P2_JWT_ISSUER
    $env:ERP_SALES_PILOT_JWT_AUDIENCE = $env:P2_JWT_AUDIENCE
    $env:ERP_SALES_PILOT_ALLOWED_IDENTITIES = $env:P2_ALLOWED_IDENTITIES
    $env:ERP_SQLSERVER_PASSWORD = $script:javaPass
    $env:ERP_SQLSERVER_URL = "jdbc:sqlserver://p0-sql:1433;databaseName=ErpP2Synthetic;encrypt=true;trustServerCertificate=true;applicationName=ErpP2Java"
    $env:Jwt__SecretKey = $env:P2_JWT_SECRET
    $env:ConnectionStrings__DefaultConnection = "Server=p0-sql,1433;Database=ErpP2Synthetic;User Id=erp_p2_dotnet;Password=$($script:dotnetPass);TrustServerCertificate=True;Connect Timeout=8;Application Name=ErpP0Baseline"
    $script:net = "erp-p2r-" + $runId
    $script:sqlName = "erp-p2r-sql-" + $runId
    $networkId = (& docker network create --internal --label "ai.erp.p2react=$runId" $script:net | Select-Object -Last 1).Trim()
    if ($LASTEXITCODE -ne 0) { throw "network create failed" }
    New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $script:sqlName, "--network", $script:net, "--network-alias", "p0-sql",
        "--label", "ai.erp.p2react=$runId", "-e", "ACCEPT_EULA=Y", "-e", "MSSQL_PID=Developer",
        "-e", "MSSQL_SA_PASSWORD=$($script:saPassword)", $SqlImage
    ) | Out-Null
    New-OwnedContainer @(
        "run", "-d", "--rm", "--name", ("erp-p2r-vec-" + $runId), "--network", $script:net, "--network-alias", "p0-vec",
        "--label", "ai.erp.p2react=$runId", $QdrantImage
    ) | Out-Null
    $sqlReady = $false
    foreach ($n in 1..40) {
        & docker exec -e "SQLCMDPASSWORD=$script:saPassword" $script:sqlName /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -l 2 -Q "SELECT 1" 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $sqlReady = $true; break }
        Start-Sleep -Seconds 2
    }
    if (-not $sqlReady) { throw "isolated SQL Server did not become ready" }
    Invoke-Sql "CREATE DATABASE ErpP2Synthetic;" | Out-Null
    Invoke-Sql "CREATE LOGIN erp_p2_dotnet WITH PASSWORD='$($script:dotnetPass)'; CREATE LOGIN erp_p2_java WITH PASSWORD='$($script:javaPass)';" | Out-Null
    Invoke-Sql "USE ErpP2Synthetic; CREATE USER erp_p2_dotnet FOR LOGIN erp_p2_dotnet; ALTER ROLE db_owner ADD MEMBER erp_p2_dotnet; CREATE USER erp_p2_java FOR LOGIN erp_p2_java;" | Out-Null
    $vectorReady = $false
    foreach ($n in 1..20) {
        & docker run --rm --network $script:net $PythonImage python -c "import urllib.request; urllib.request.urlopen('http://p0-vec:6333/readyz', timeout=2)" 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $vectorReady = $true; break }
        Start-Sleep -Seconds 2
    }
    if (-not $vectorReady) { throw "isolated qdrant did not become ready" }
    $apiName = "erp-p2r-api-" + $runId
    $script:apiId = New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $apiName, "--network", $script:net, "--network-alias", "p0-api",
        "--label", "ai.erp.p2react=$runId",
        "-e", "ASPNETCORE_ENVIRONMENT=Production",
        "-e", "ConnectionStrings__DefaultConnection",
        "-e", "Jwt__SecretKey", "-e", "Jwt__Issuer=$env:P2_JWT_ISSUER", "-e", "Jwt__Audience=$env:P2_JWT_AUDIENCE",
        "-e", "Chat__Provider=Ollama", "-e", "Chat__Ollama__Endpoint=http://127.0.0.1:11434",
        "-e", "Embedding__Provider=Ollama", "-e", "Embedding__Endpoint=http://127.0.0.1:11434",
        "-e", "Qdrant__Endpoint=http://p0-vec:6333", "-e", "Qdrant__GrpcEndpoint=http://p0-vec:6334",
        "-e", "Infrastructure__Cache__Provider=Memory", "-e", "Infrastructure__EventBus__Provider=InMemory",
        $BaselineImage
    )
    $apiReady = $null
    foreach ($n in 1..90) {
        $apiReady = Get-ProbeObject (Invoke-Probe "once" "http://p0-api/api/SalesOrder" "anonymous")
        if ($apiReady -and $apiReady.status -eq 401 -and $apiReady.bodyBytes -eq 0 -and $apiReady.bearerChallenge) { break }
        $apiReady = $null
        Start-Sleep -Seconds 3
    }
    if (-not $apiReady) {
        Add-SafeLog $script:apiId "dotnet_log"
        throw "isolated baseline API did not become ready"
    }
    Add-Summary "dotnet_ready=401"
    Invoke-Sql "USE ErpP2Synthetic; GRANT SELECT ON dbo.Customers TO erp_p2_java; GRANT SELECT ON dbo.Products TO erp_p2_java; GRANT SELECT ON dbo.SalesOrders TO erp_p2_java; GRANT SELECT ON dbo.SalesOrderItems TO erp_p2_java; GRANT SELECT ON dbo.SalesDashboards TO erp_p2_java; DENY INSERT, UPDATE, DELETE TO erp_p2_java;" | Out-Null
    Add-Summary "java_sql=select_only_deny_dml"
    Add-Summary "dotnet_sql=db_owner_for_legacy_overview"
    Invoke-SqlFile $sqlPath
    Invoke-SqlFile (Join-Path $work "snapshot.sql")
    Add-Summary ("counts_seeded=" + (Get-Counts))
    $javaName = "erp-p2r-java-" + $runId
    $script:javaId = New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $javaName, "--network", $script:net, "--network-alias", "p2-java",
        "--label", "ai.erp.p2react=$runId",
        "-e", "SPRING_PROFILES_ACTIVE=sqlserver,sales-pilot",
        "-e", "ERP_SQLSERVER_URL", "-e", "ERP_SQLSERVER_USERNAME=erp_p2_java", "-e", "ERP_SQLSERVER_PASSWORD",
        "-e", "ERP_SALES_PILOT_JWT_SECRET", "-e", "ERP_SALES_PILOT_JWT_ISSUER",
        "-e", "ERP_SALES_PILOT_JWT_AUDIENCE", "-e", "ERP_SALES_PILOT_ALLOWED_IDENTITIES",
        "--mount", "type=bind,source=$work\app.jar,target=/tmp/ainativeerp.jar,readonly",
        $JavaRuntimeImage, "java", "-jar", "/tmp/ainativeerp.jar"
    )
    $javaReady = $null
    foreach ($n in 1..40) {
        $javaReady = Get-ProbeObject (Invoke-Probe "once" "http://p2-java:8080/api/SalesOrder" "anonymous")
        if ($javaReady -and $javaReady.status -eq 401 -and $javaReady.bodyBytes -eq 0 -and $javaReady.bearerChallenge) { break }
        $javaReady = $null
        Start-Sleep -Seconds 3
    }
    if (-not $javaReady) {
        Add-SafeLog $script:javaId "java_log"
        throw "pilot API did not become ready"
    }
    Add-Summary "java_ready=401"
    $webName = "erp-p2r-web-" + $runId
    $script:webId = New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $webName, "--network", $script:net, "--network-alias", "p2-web",
        "--label", "ai.erp.p2react=$runId",
        "-e", "P2_DIST=/dist", "-e", "P2_GATEWAY_LOG=/work/gateway.jsonl",
        "-e", "P2_JAVA_ORIGIN=http://p2-java:8080", "-e", "P2_DOTNET_ORIGIN=http://p0-api",
        "-e", "P2_GATEWAY_MODE=legacy",
        "--mount", "type=bind,source=$work\dist,target=/dist,readonly",
        "--mount", "type=bind,source=$work,target=/work",
        $PythonImage, "python", "/work/p2_react_gateway.py", "serve"
    )
    $webReady = $false
    foreach ($n in 1..20) {
        & docker run --rm --network $script:net $PythonImage python -c "import urllib.request; urllib.request.urlopen('http://p2-web:8080/__p2/health', timeout=2)" 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $webReady = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $webReady) {
        Add-SafeLog $script:webId "gateway_log"
        throw "gateway did not become ready"
    }
    Add-Summary "gateway_ready=health"
    $mint = Get-ProbeObject (& docker run --rm -e P2_JWT_SECRET -e P2_JWT_ISSUER -e P2_JWT_AUDIENCE -e P2_TOKEN_FILE=/work/tokens.json --mount "type=bind,source=$work,target=/work" $PythonImage python /work/p2_react_gateway.py mint)
    if (-not $mint -or $mint.mint -ne "PASS") { throw "token mint failed" }
    Add-Summary ("token_mint=PASS tenant=" + $mint.tenant)
    Invoke-Browser "populated"
    Add-Summary ("counts_after_populated=" + (Get-Counts))
    Invoke-Sql "DELETE FROM ErpP2Synthetic.dbo.SalesDashboards;" | Out-Null
    Add-Summary ("counts_after_snapshot_delete=" + (Get-Counts))
    Invoke-Browser "empty-snapshot"
    Invoke-Sql "UPDATE ErpP2Synthetic.dbo.SalesOrders SET IsDeleted=1 WHERE TenantId='11111111-1111-4111-8111-111111111111' AND IsDeleted=0;" | Out-Null
    Add-Summary "fixture_soft_delete=tenant_a_open_orders"
    Add-Summary ("counts_after_order_hide=" + (Get-Counts))
    Invoke-Browser "empty-orders"
    $published = @()
    foreach ($id in $owned) {
        $ports = & docker inspect --format "{{json .HostConfig.PortBindings}}" $id 2>$null
        if ($ports -and $ports.Trim() -ne "{}" -and $ports.Trim() -ne "null") { $published += $ports.Trim() }
    }
    if ($published.Count -gt 0) { $script:exitCode = 1; Add-Summary ("published_port=" + ($published -join ",")) } else { Add-Summary "published_port=none" }
    Add-Summary ("work=" + $work)
    Add-Summary ("result=" + $(if ($script:exitCode -eq 0) { "MEASURED_CHECKS_PASS" } else { "MEASURED_CHECKS_FAIL" }))
}
catch {
    $exitCode = 2
    $msg = $_.Exception.Message
    foreach ($secret in @($script:saPassword, $script:dotnetPass, $script:javaPass, $env:P2_JWT_SECRET, $env:ERP_SQLSERVER_PASSWORD, $env:Jwt__SecretKey)) {
        if ($secret) { $msg = $msg.Replace($secret, "***") }
    }
    Add-Summary ("blocked=" + $msg)
    Add-Summary ("work=" + $work)
}
finally {
    $exitCode = if ($exitCode -eq 2) { 2 } else { $script:exitCode }
    foreach ($id in $owned) {
        & docker stop --time 3 $id 2>$null | Out-Null
    }
    if ($networkId) { & docker network rm $networkId 2>$null | Out-Null }
    if ($runId) {
        & docker ps -aq --filter "label=ai.erp.p2react=$runId" 2>$null | ForEach-Object { & docker stop --time 3 $_ 2>$null | Out-Null }
        & docker network ls --filter "label=ai.erp.p2react=$runId" -q 2>$null | ForEach-Object { & docker network rm $_ 2>$null | Out-Null }
    }
    Remove-Item Env:P2_JWT_SECRET, Env:P2_JWT_ISSUER, Env:P2_JWT_AUDIENCE, Env:P2_ALLOWED_IDENTITIES, Env:ERP_SALES_PILOT_JWT_SECRET, Env:ERP_SALES_PILOT_JWT_ISSUER, Env:ERP_SALES_PILOT_JWT_AUDIENCE, Env:ERP_SALES_PILOT_ALLOWED_IDENTITIES, Env:ERP_SQLSERVER_PASSWORD, Env:ERP_SQLSERVER_URL, Env:Jwt__SecretKey, Env:ConnectionStrings__DefaultConnection -ErrorAction SilentlyContinue
    $tokenFile = Join-Path $work "tokens.json"
    if (Test-Path -LiteralPath $tokenFile) { Remove-Item -LiteralPath $tokenFile -Force }
    Add-Summary "cleanup_attempted"
    Add-Summary "tokens_removed"
    if ($work -and (Test-Path -LiteralPath $work)) {
        $summary | Set-Content -LiteralPath (Join-Path $work "summary.txt") -Encoding utf8
    }
}
exit $exitCode
