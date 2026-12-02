# Isolated master-data read comparison. Synthetic database only. Does not switch a gateway.
param(
    [string]$JavaJar = "",
    [string]$BaselineImage = "ainativeerp-p0-baseline:a6bc7aa",
    [string]$BaselineImageId = "sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20",
    [string]$JavaRuntimeImage = "eclipse-temurin:21-jre",
    [string]$FrontendDist = "",
    [string]$BrowserImage = "mcr.microsoft.com/playwright:v1.49.1-jammy",
    [string]$PythonImage = "python:3.13-slim-bookworm",
    [string]$SqlImage = "mcr.microsoft.com/mssql/server:2022-latest",
    [string]$QdrantImage = "qdrant/qdrant:v1.13.2"
)

$ErrorActionPreference = "Stop"
if (Get-Variable -Name PSNativeCommandUseErrorActionPreference -ErrorAction SilentlyContinue) {
    $PSNativeCommandUseErrorActionPreference = $false
}
$runId = (Get-Date -Format "yyMMddHHmmss") + (Get-Random -Maximum 65535).ToString("x4")
$work = Join-Path $env:TEMP ("ainativeerp-md-" + $runId)
$owned = New-Object System.Collections.Generic.List[string]
$networkName = "erp-md-" + $runId
$summary = New-Object System.Collections.Generic.List[string]
$exitCode = 0

function Add-Summary([string]$line) {
    $script:summary.Add($line)
    Write-Output $line
}

function New-Secret([int]$length) {
    $alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789".ToCharArray()
    $chars = 1..$length | ForEach-Object { $alphabet | Get-Random }
    return (-join $chars) + "!Aa1"
}

if (-not $JavaJar) { throw "JavaJar is required" }
if (-not (Test-Path -LiteralPath $JavaJar)) { throw "JavaJar not found" }
New-Item -ItemType Directory -Path $work | Out-Null
Copy-Item -LiteralPath $JavaJar -Destination (Join-Path $work "app.jar")
Copy-Item -LiteralPath (Join-Path $PSScriptRoot "md_probe.py") -Destination (Join-Path $work "md_probe.py")
Copy-Item -LiteralPath (Join-Path $PSScriptRoot "md_gateway.py") -Destination (Join-Path $work "md_gateway.py")
Copy-Item -LiteralPath (Join-Path $PSScriptRoot "md_browse.cjs") -Destination (Join-Path $work "md_browse.cjs")
if ($FrontendDist) {
    $distIndex = Join-Path $FrontendDist "index.html"
    if (-not (Test-Path -LiteralPath $distIndex)) { throw "FrontendDist has no index.html" }
    Copy-Item -LiteralPath $FrontendDist -Destination (Join-Path $work "dist") -Recurse
}

$baseline = (& docker image inspect --format "{{.Id}}" $BaselineImage).Trim()
if ($LASTEXITCODE -ne 0 -or $baseline -ne $BaselineImageId) { throw "baseline image is not the signed P0 id" }

$sa = New-Secret 24
$dotnetPass = New-Secret 24
$javaPass = New-Secret 24
$jwt = "synthetic-master-data-jwt-secret-32b!"
$env:MSSQL_SA_PASSWORD = $sa
$env:MD_JWT_SECRET = $jwt
$env:MD_JWT_ISSUER = "erp-md-synthetic"
$env:MD_JWT_AUDIENCE = "erp-md-synthetic"
$env:ConnectionStrings__DefaultConnection = "Server=p0-sql,1433;Database=ErpMdSynthetic;User Id=erp_md_dotnet;Password=$dotnetPass;TrustServerCertificate=True;Connect Timeout=8;Application Name=ErpMdBaseline"
$env:ERP_SQLSERVER_URL = "jdbc:sqlserver://p0-sql:1433;databaseName=ErpMdSynthetic;encrypt=true;trustServerCertificate=true"
$env:ERP_SQLSERVER_PASSWORD = $javaPass
$env:Jwt__SecretKey = $jwt

$sqlName = "erp-md-sql-" + $runId
$apiName = "erp-md-api-" + $runId
$javaName = "erp-md-java-" + $runId

function Invoke-Sql([string]$query) {
    $last = "sqlcmd failed"
    foreach ($attempt in 1..8) {
        $ErrorActionPreference = "Continue"
        $output = & docker exec -e "SQLCMDPASSWORD=$env:MSSQL_SA_PASSWORD" $sqlName `
            /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -l 5 -W -h -1 -Q "SET NOCOUNT ON; $query" 2>&1
        $code = $LASTEXITCODE
        $ErrorActionPreference = "Stop"
        if ($code -eq 0) { return @($output | ForEach-Object { "$_" }) }
        $last = (($output | ForEach-Object { "$_" }) -join " ").Trim()
        if ($last.Length -gt 400) { $last = $last.Substring(0, 400) }
        Start-Sleep -Seconds 3
    }
    throw $last
}

function Invoke-Probe {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$ProbeArgs)
    & docker run --rm --network $networkName `
        -e MD_JWT_SECRET -e MD_JWT_ISSUER -e MD_JWT_AUDIENCE `
        --mount "type=bind,source=$work,target=/work,readonly" `
        $PythonImage python /work/md_probe.py @ProbeArgs
    $script:ProbeExit = $LASTEXITCODE
}

function Get-ProbeJson([string[]]$lines) {
    $jsonLine = @($lines | Where-Object { $_ -match '^\{' } | Select-Object -Last 1)
    if (-not $jsonLine) { return $null }
    return ($jsonLine | ConvertFrom-Json)
}

function Test-Routed([string]$name, [string]$method, [string]$gatewayUrl, [string]$directUrl, [string]$upstream, [string]$status, [string]$bodyMode = "bytes") {
    $parsed = Get-ProbeJson (Invoke-Probe "routed" $method $gatewayUrl $directUrl $upstream "approved" $status $bodyMode)
    if (-not $parsed) {
        Add-Summary ($name + "=FAIL no-json")
        $script:exitCode = 1
        return
    }
    $flag = if ($parsed.ok) { "PASS" } else { "FAIL" }
    if (-not $parsed.ok) { $script:exitCode = 1 }
    Add-Summary ($name + "=" + $flag + " upstream=" + $parsed.upstream + " status=" + $parsed.status + "/" + $parsed.direct)
    if ($parsed.status -ne 200 -and $parsed.text) { Add-Summary ($name + "_body=" + $parsed.text) }
}

function Invoke-BrowserPage([string]$scenario, [string]$expect) {
    $ErrorActionPreference = "Continue"
    $output = & docker run --rm --init --user root --shm-size=1g --network $networkName `
        -e MD_WEB=http://md-gw:8088 `
        -e "MD_EXPECT=$expect" `
        -e "MD_SCENARIO=$scenario" `
        -e MD_JWT_SECRET -e MD_JWT_ISSUER -e MD_JWT_AUDIENCE `
        -e "MD_OUT=/work/browser-$scenario.json" `
        -e MD_SHOT_DIR=/work/shots `
        --mount "type=bind,source=$work,target=/work" `
        $BrowserImage node /work/md_browse.cjs 2>&1
    $ErrorActionPreference = "Stop"
    $parsed = Get-ProbeJson @($output | ForEach-Object { "$_" })
    if (-not $parsed) {
        Add-Summary ("page_" + $scenario + "=FAIL no-json")
        $tail = (($output | ForEach-Object { "$_" }) -join " ")
        if ($tail.Length -gt 240) { $tail = $tail.Substring($tail.Length - 240, 240) }
        Add-Summary ("page_" + $scenario + "_tail=" + $tail)
        $script:exitCode = 1
        return
    }
    $flag = if ($parsed.ok) { "PASS" } else { "FAIL" }
    if (-not $parsed.ok) { $script:exitCode = 1 }
    $failed = @($parsed.failed)
    Add-Summary ("page_" + $scenario + "=" + $flag + " calls=" + $parsed.calls)
    if ($failed.Count -gt 0 -and $failed[0]) { Add-Summary ("page_" + $scenario + "_failed=" + ($failed -join ",")) }
}

try {
    & docker network create --internal --label "ai.erp.md=$runId" $networkName | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "network create failed" }
    $sqlId = (& docker run -d --rm --name $sqlName --network $networkName --network-alias p0-sql `
        --label "ai.erp.md=$runId" -e ACCEPT_EULA=Y -e MSSQL_PID=Developer -e "MSSQL_SA_PASSWORD=$sa" $SqlImage).Trim()
    if ($LASTEXITCODE -ne 0) { throw "sql start failed" }
    $owned.Add($sqlId)
    $vecId = (& docker run -d --rm --name ("erp-md-vec-" + $runId) --network $networkName --network-alias p0-vec `
        --label "ai.erp.md=$runId" $QdrantImage).Trim()
    if ($LASTEXITCODE -ne 0) { throw "qdrant start failed" }
    $owned.Add($vecId)

    $sqlReady = $false
    foreach ($n in 1..40) {
        $ErrorActionPreference = "Continue"
        & docker exec -e "SQLCMDPASSWORD=$sa" $sqlName /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -l 2 -Q "SELECT 1" 2>&1 | Out-Null
        $readyCode = $LASTEXITCODE
        $ErrorActionPreference = "Stop"
        if ($readyCode -eq 0) { $sqlReady = $true; break }
        Start-Sleep -Seconds 3
    }
    if (-not $sqlReady) { throw "isolated SQL Server did not become ready" }
    Invoke-Sql "CREATE DATABASE ErpMdSynthetic;" | Out-Null
    Invoke-Sql "CREATE LOGIN erp_md_dotnet WITH PASSWORD='$dotnetPass'; CREATE LOGIN erp_md_java WITH PASSWORD='$javaPass';" | Out-Null
    Invoke-Sql "USE ErpMdSynthetic; CREATE USER erp_md_dotnet FOR LOGIN erp_md_dotnet; ALTER ROLE db_owner ADD MEMBER erp_md_dotnet; CREATE USER erp_md_java FOR LOGIN erp_md_java;" | Out-Null

    $apiId = (& docker run -d --rm --name $apiName --network $networkName --network-alias p0-api `
        --label "ai.erp.md=$runId" `
        -e ASPNETCORE_ENVIRONMENT=Production `
        -e ConnectionStrings__DefaultConnection `
        -e Jwt__SecretKey -e Jwt__Issuer=$env:MD_JWT_ISSUER -e Jwt__Audience=$env:MD_JWT_AUDIENCE `
        -e Chat__Provider=Ollama -e Chat__Ollama__Endpoint=http://127.0.0.1:11434 `
        -e Embedding__Provider=Ollama -e Embedding__Endpoint=http://127.0.0.1:11434 `
        -e Qdrant__Endpoint=http://p0-vec:6333 -e Qdrant__GrpcEndpoint=http://p0-vec:6334 `
        -e Infrastructure__Cache__Provider=Memory -e Infrastructure__EventBus__Provider=InMemory `
        $BaselineImage).Trim()
    if ($LASTEXITCODE -ne 0) { throw "baseline start failed" }
    $owned.Add($apiId)

    $apiReady = $false
    foreach ($n in 1..40) {
        $line = @(Invoke-Probe "once" "http://p0-api/api/Customer?pageSize=200" "anonymous" | Where-Object { $_ -match '^\{' } | Select-Object -Last 1)
        if ($line) {
            $probe = $line | ConvertFrom-Json
            if ($probe.status -eq 401 -and $probe.bytes -eq 0) { $apiReady = $true; break }
        }
        Start-Sleep -Seconds 3
    }
    if (-not $apiReady) { throw "baseline API did not become ready" }
    Add-Summary "dotnet_ready=401"

    $seed = @'
USE ErpMdSynthetic;
DECLARE @tenant uniqueidentifier = '11111111-1111-4111-8111-111111111111';
INSERT INTO dbo.Customers (Id, CreatedAt, IsDeleted, TenantId, CustomerCode, CustomerName, ContactPerson, ContactPhone, ContactEmail, CreditLimit, CurrentBalance, Level, Status)
VALUES
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1', SYSUTCDATETIME(), 0, @tenant, 'MDPROBE-C1', 'MDPROBE Alpha', 'Ann', '100', 'a@example.test', 0, 0, 0, 0),
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2', SYSUTCDATETIME(), 0, @tenant, 'MDPROBE-C2', 'MDPROBE Beta', NULL, NULL, NULL, 0, 0, 3, 1),
('aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa0', SYSUTCDATETIME(), 1, @tenant, 'MDPROBE-CX', 'MDPROBE Deleted', NULL, NULL, NULL, 0, 0, 0, 0);
INSERT INTO dbo.Products (Id, CreatedAt, IsDeleted, TenantId, ProductCode, ProductName, Category, Unit, CostPrice, StandardPrice, MinPrice, Weight, IsActive, SafetyStockLevel, LeadTimeDays)
VALUES
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb1', SYSUTCDATETIME(), 0, @tenant, 'MDPROBE-P1', 'MDPROBE Bolt', 'Parts', 'pcs', 3.25, 12.50, 0, 0, 1, 0, 0),
('bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb0', SYSUTCDATETIME(), 1, @tenant, 'MDPROBE-PX', 'MDPROBE Hidden', NULL, NULL, 1, 1, 0, 0, 1, 0, 0);
INSERT INTO dbo.Suppliers (Id, CreatedAt, IsDeleted, SupplierCode, SupplierName, ContactPerson, ContactPhone, ContactEmail, Address, TaxNumber, BankAccount, BankName, CreditLimit, PaymentTerms, Level, Status)
VALUES
('cccccccc-cccc-4ccc-8ccc-ccccccccccc1', DATEADD(minute, 1, SYSUTCDATETIME()), 0, 'MDPROBE-S1', 'MDPROBE Supply', 'Sue', '200', '', '', '', '', '', 0, 0, 1, 0),
('cccccccc-cccc-4ccc-8ccc-ccccccccccc0', SYSUTCDATETIME(), 1, 'MDPROBE-SX', 'MDPROBE Old Supply', '', '', '', '', '', '', '', 0, 0, 0, 0);
INSERT INTO dbo.Departments (Id, CreatedAt, IsDeleted, DepartmentCode, DepartmentName, Manager, Phone, Level, IsActive, Remark)
VALUES
('dddddddd-dddd-4ddd-8ddd-ddddddddddd1', SYSUTCDATETIME(), 0, 'MDPROBE-A', 'MDPROBE Assembly', 'Pat', '', 1, 1, ''),
('dddddddd-dddd-4ddd-8ddd-ddddddddddd2', SYSUTCDATETIME(), 1, 'MDPROBE-Z', 'MDPROBE Closed', '', '', 0, 0, '');
'@
    $sqlPath = Join-Path $work "seed.sql"
    Set-Content -LiteralPath $sqlPath -Value $seed -Encoding Ascii
    & docker cp $sqlPath "${sqlName}:/tmp/seed.sql" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker cp failed" }
    $ErrorActionPreference = "Continue"
    $seedOut = & docker exec -e "SQLCMDPASSWORD=$sa" $sqlName /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -i /tmp/seed.sql 2>&1
    $seedCode = $LASTEXITCODE
    $ErrorActionPreference = "Stop"
    if ($seedCode -ne 0) {
        $seedText = (($seedOut | ForEach-Object { "$_" }) -join " ").Trim()
        if ($seedText.Length -gt 500) { $seedText = $seedText.Substring(0, 500) }
        throw ("synthetic seed failed " + $seedText)
    }
    Add-Summary "seed=ok"

    Invoke-Sql "USE ErpMdSynthetic; ALTER ROLE db_owner DROP MEMBER erp_md_dotnet; GRANT SELECT ON dbo.Customers TO erp_md_dotnet; GRANT SELECT ON dbo.Products TO erp_md_dotnet; GRANT SELECT ON dbo.Suppliers TO erp_md_dotnet; GRANT SELECT ON dbo.Departments TO erp_md_dotnet; GRANT SELECT ON dbo.Customers TO erp_md_java; GRANT SELECT ON dbo.Products TO erp_md_java; GRANT SELECT ON dbo.Suppliers TO erp_md_java; GRANT SELECT ON dbo.Departments TO erp_md_java; DENY INSERT, UPDATE, DELETE TO erp_md_dotnet; DENY INSERT, UPDATE, DELETE TO erp_md_java;" | Out-Null
    Add-Summary "grants=select_only"

    $javaId = (& docker run -d --rm --name $javaName --network $networkName --network-alias p1-java `
        --label "ai.erp.md=$runId" `
        -e SPRING_PROFILES_ACTIVE=sqlserver,sales-pilot,master-data-pilot `
        -e ERP_SQLSERVER_URL -e ERP_SQLSERVER_USERNAME=erp_md_java -e ERP_SQLSERVER_PASSWORD `
        -e ERP_SALES_PILOT_JWT_SECRET=$env:MD_JWT_SECRET `
        -e ERP_SALES_PILOT_JWT_ISSUER=$env:MD_JWT_ISSUER `
        -e ERP_SALES_PILOT_JWT_AUDIENCE=$env:MD_JWT_AUDIENCE `
        -e ERP_SALES_PILOT_ALLOWED_IDENTITIES=pilot.reader@demo-tenant `
        --mount "type=bind,source=$work\app.jar,target=/tmp/ainativeerp.jar,readonly" `
        $JavaRuntimeImage java -jar /tmp/ainativeerp.jar).Trim()
    if ($LASTEXITCODE -ne 0) { throw "java start failed" }
    $owned.Add($javaId)
    $javaReady = $false
    foreach ($n in 1..40) {
        $line = @(Invoke-Probe "once" "http://p1-java:8080/api/Customer?pageSize=200" "anonymous" | Where-Object { $_ -match '^\{' } | Select-Object -Last 1)
        if ($line) {
            $probe = $line | ConvertFrom-Json
            if ($probe.status -eq 401 -and $probe.bytes -eq 0) { $javaReady = $true; break }
        }
        $state = (& docker inspect --format "{{.State.Status}}" $javaId 2>$null)
        if ($state -eq "exited") { break }
        Start-Sleep -Seconds 3
    }
    if (-not $javaReady) {
        & docker logs --tail 30 $javaId 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -notmatch '(?i)password|secret|token|jwt' } | Select-Object -Last 8 | ForEach-Object { Add-Summary ("java_log=" + $_) }
        throw "java API did not become ready"
    }
    Add-Summary "java_ready=401"

    $cases = @(
        @{ Name = "customer"; Kind = "array"; Dotnet = "http://p0-api/api/Customer?pageSize=200"; Java = "http://p1-java:8080/api/Customer?pageSize=200"; Fields = "id,customerCode,customerName,contactPerson,contactPhone,contactEmail,level,status"; Numeric = "" },
        @{ Name = "product"; Kind = "array"; Dotnet = "http://p0-api/api/Product"; Java = "http://p1-java:8080/api/Product"; Fields = "id,productCode,productName,category,unit,standardPrice,costPrice,isActive"; Numeric = "standardPrice,costPrice" },
        @{ Name = "product200"; Kind = "array"; Dotnet = "http://p0-api/api/Product?pageSize=200"; Java = "http://p1-java:8080/api/Product?pageSize=200"; Fields = "id,productCode,productName,category,unit,standardPrice,costPrice,isActive"; Numeric = "standardPrice,costPrice" },
        @{ Name = "supplier"; Kind = "page"; Dotnet = "http://p0-api/api/Supplier?pageSize=200"; Java = "http://p1-java:8080/api/Supplier?pageSize=200"; Fields = "id,supplierCode,supplierName,contactPerson,contactPhone,level,status"; Numeric = "level,status" },
        @{ Name = "department"; Kind = "page"; Dotnet = "http://p0-api/api/Department?pageSize=200"; Java = "http://p1-java:8080/api/Department?pageSize=200"; Fields = "id,departmentCode,departmentName,manager,parentDepartmentId,level,isActive,isDeleted"; Numeric = "level" }
    )
    foreach ($case in $cases) {
        $numericArg = if ($case.Numeric) { $case.Numeric } else { "-" }
        $lines = @(Invoke-Probe "compare" $case.Dotnet $case.Java $case.Kind $case.Fields $numericArg)
        $jsonLine = @($lines | Where-Object { $_ -match '^\{' } | Select-Object -Last 1)
        if (-not $jsonLine) {
            Add-Summary ($case.Name + "=FAIL no-json")
            $script:exitCode = 1
            continue
        }
        $parsed = $jsonLine | ConvertFrom-Json
        $flag = if ($parsed.ok) { "PASS" } else { "FAIL" }
        if (-not $parsed.ok) { $script:exitCode = 1 }
        Add-Summary ($case.Name + "=" + $flag + " dotnet=" + $parsed.dotnet + " java=" + $parsed.java + " counts=" + $parsed.dotnetCount + "/" + $parsed.javaCount)
        if ($parsed.dotnetOnlyItemKeys) { Add-Summary ($case.Name + "_dotnet_only_fields=" + ($parsed.dotnetOnlyItemKeys -join ",")) }
        if ($parsed.missing) { Add-Summary ($case.Name + "_missing=" + ($parsed.missing -join ",")) }
        if ($parsed.extra) { Add-Summary ($case.Name + "_extra=" + ($parsed.extra -join ",")) }
        if ($parsed.differed) { Add-Summary ($case.Name + "_differed=" + ($parsed.differed -join ",")) }
    }

    $gwName = "erp-md-gw-" + $runId
    $gwArgs = @(
        "run", "-d", "--rm", "--name", $gwName, "--network", $networkName, "--network-alias", "md-gw",
        "--label", "ai.erp.md=$runId",
        "-e", "MD_JAVA_ORIGIN=http://p1-java:8080", "-e", "MD_DOTNET_ORIGIN=http://p0-api", "-e", "MD_GATEWAY_MODE=legacy"
    )
    if (Test-Path -LiteralPath (Join-Path $work "dist\index.html")) { $gwArgs += @("-e", "MD_DIST=/work/dist") }
    $gwArgs += @("--mount", "type=bind,source=$work,target=/work,readonly", $PythonImage, "python", "/work/md_gateway.py", "serve")
    $gwId = (& docker @gwArgs | Select-Object -Last 1).Trim()
    if ($LASTEXITCODE -ne 0) { throw "gateway start failed" }
    $owned.Add($gwId)
    $gwReady = $false
    foreach ($n in 1..20) {
        $health = Get-ProbeJson (Invoke-Probe "once" "http://md-gw:8088/__md/health" "anonymous")
        if ($health -and $health.status -eq 200) { $gwReady = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $gwReady) { throw "gateway did not become ready" }
    Add-Summary "gateway_ready=legacy"

    $lists = @(
        @{ Name = "customer"; Path = "/api/Customer?pageSize=200"; Status = "200" },
        @{ Name = "product"; Path = "/api/Product"; Status = "200" },
        @{ Name = "supplier"; Path = "/api/Supplier?pageSize=200"; Status = "200" },
        @{ Name = "department"; Path = "/api/Department?pageSize=200"; Status = "200" },
        @{ Name = "salesorder"; Path = "/api/SalesOrder"; Status = "-" }
    )
    foreach ($item in $lists) {
        Test-Routed ("legacy_" + $item.Name) "GET" ("http://md-gw:8088" + $item.Path) ("http://p0-api" + $item.Path) "dotnet" $item.Status
    }
    $mode = Get-ProbeJson (Invoke-Probe "mode" "http://md-gw:8088/__md/mode" "pilot")
    if (-not $mode -or -not $mode.ok) { throw "gateway pilot mode failed" }
    Add-Summary "gateway_mode=pilot"
    foreach ($item in $lists) {
        Test-Routed ("pilot_" + $item.Name) "GET" ("http://md-gw:8088" + $item.Path) ("http://p1-java:8080" + $item.Path) "java" $item.Status
    }
    $stay = @(
        @{ Name = "post_customer"; Method = "POST"; Path = "/api/Customer"; Body = "status" },
        @{ Name = "warehouse"; Method = "GET"; Path = "/api/Warehouse?pageSize=20" },
        @{ Name = "supplier_id"; Method = "GET"; Path = "/api/Supplier/cccccccc-cccc-4ccc-8ccc-ccccccccccc1" },
        @{ Name = "department_id"; Method = "GET"; Path = "/api/Department/dddddddd-dddd-4ddd-8ddd-ddddddddddd1" }
    )
    foreach ($item in $stay) {
        $bodyMode = if ($item.Body) { $item.Body } else { "bytes" }
        Test-Routed ("pilot_stays_" + $item.Name) $item.Method ("http://md-gw:8088" + $item.Path) ("http://p0-api" + $item.Path) "dotnet" "-" $bodyMode
    }
    $cutback = [Diagnostics.Stopwatch]::StartNew()
    $back = Get-ProbeJson (Invoke-Probe "mode" "http://md-gw:8088/__md/mode" "legacy")
    $cutback.Stop()
    if (-not $back -or -not $back.ok) { throw "gateway cutback failed" }
    Add-Summary ("cutback_ms=" + $cutback.ElapsedMilliseconds)
    foreach ($item in $lists) {
        Test-Routed ("cutback_" + $item.Name) "GET" ("http://md-gw:8088" + $item.Path) ("http://p0-api" + $item.Path) "dotnet" $item.Status
    }

    if (Test-Path -LiteralPath (Join-Path $work "dist\index.html")) {
        Invoke-Sql "USE ErpMdSynthetic; IF NOT EXISTS (SELECT 1 FROM sys.database_role_members rm JOIN sys.database_principals r ON rm.role_principal_id=r.principal_id JOIN sys.database_principals m ON rm.member_principal_id=m.principal_id WHERE r.name='db_datareader' AND m.name='erp_md_dotnet') ALTER ROLE db_datareader ADD MEMBER erp_md_dotnet;" | Out-Null
        Add-Summary "dotnet_read=datareader"
        & docker run --rm --mount "type=bind,source=$work,target=/opt/pw" --workdir /opt/pw $BrowserImage npm install --omit=dev --no-fund --no-audit playwright@1.49.1
        if ($LASTEXITCODE -ne 0) { throw "playwright package install failed" }
        Add-Summary "playwright_package=1.49.1"
        Invoke-BrowserPage "legacy" "dotnet"
        $listsMode = Get-ProbeJson (Invoke-Probe "mode" "http://md-gw:8088/__md/mode" "lists")
        if (-not $listsMode -or -not $listsMode.ok) { throw "gateway lists mode failed" }
        Add-Summary "gateway_mode=lists"
        Invoke-BrowserPage "lists" "java"
        $pageBack = Get-ProbeJson (Invoke-Probe "mode" "http://md-gw:8088/__md/mode" "legacy")
        if (-not $pageBack -or -not $pageBack.ok) { throw "page cutback failed" }
        Invoke-BrowserPage "cutback" "dotnet"
    }
}
catch {
    $script:exitCode = 1
    $message = [string]$_.Exception.Message
    if ($message.Length -gt 300) { $message = $message.Substring(0, 300) }
    Add-Summary ("error=" + $message)
}
finally {
    foreach ($id in $owned) {
        if ($id) { & docker stop --time 3 $id 2>$null | Out-Null }
    }
    if ($networkName) { & docker network rm $networkName 2>$null | Out-Null }
    Remove-Item Env:MSSQL_SA_PASSWORD, Env:MD_JWT_SECRET, Env:MD_JWT_ISSUER, Env:MD_JWT_AUDIENCE, Env:ConnectionStrings__DefaultConnection, Env:ERP_SQLSERVER_URL, Env:ERP_SQLSERVER_PASSWORD, Env:Jwt__SecretKey -ErrorAction SilentlyContinue
    $out = Join-Path $work "summary.txt"
    $summary | Set-Content -LiteralPath $out -Encoding utf8
    Add-Summary ("summary=" + $out)
    Add-Summary ("exit=" + $exitCode)
}

exit $exitCode
