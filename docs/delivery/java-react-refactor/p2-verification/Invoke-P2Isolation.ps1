# Isolated P2 sales-order comparison. Synthetic data only. Does not sign G2.
param(
    [string]$JavaJar = "",
    [string]$BaselineImage = "ainativeerp-p0-baseline:a6bc7aa",
    [string]$BaselineImageId = "sha256:c8326c03296a5e2d203848125cb8e165b6ef2dd15315b71ea7f1baed3e644a20",
    [string]$JavaRuntimeImage = "eclipse-temurin:21-jre",
    [string]$PythonImage = "python:3.13-slim-bookworm",
    [string]$SqlImage = "mcr.microsoft.com/mssql/server:2022-latest",
    [string]$QdrantImage = "qdrant/qdrant:v1.13.2",
    [switch]$PrepareOnly
)

$ErrorActionPreference = "Stop"
$PSNativeCommandUseErrorActionPreference = $false
$runId = (Get-Date -Format "yyMMddHHmmss") + (Get-Random -Maximum 65535).ToString("x4")
$work = Join-Path $env:TEMP ("ainativeerp-p2-" + $runId)
$source = Join-Path $PSScriptRoot "p2_probe.py"
$owned = New-Object System.Collections.Generic.List[string]
$networkId = $null
$summary = New-Object System.Collections.Generic.List[string]
$exitCode = 0
$script:triesLeft = 3
$script:ProbeExit = 0
$script:saPassword = $null
$script:dotnetPass = $null
$script:javaPass = $null

function Add-Summary([string]$line) {
    $summary.Add($line)
    Write-Output $line
}

function Test-Image([string]$name) {
    $id = & docker image inspect --format "{{.Id}}" $name 2>$null
    if ($LASTEXITCODE -ne 0) { return $null }
    return $id.Trim()
}

function Get-ProbeObject($lines) {
    $json = @($lines | Where-Object { $_ -match '^\{' } | Select-Object -Last 1)
    if (-not $json) { return $null }
    return ($json | ConvertFrom-Json)
}

function Invoke-PrepareProbe([string[]]$ProbeArgs) {
    while ($true) {
        $output = & docker run --rm --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p2_probe.py @ProbeArgs 2>&1 |
            ForEach-Object { "$_" }
        $script:ProbeExit = $LASTEXITCODE
        $text = @($output)
        $logic = @($text | Where-Object { $_ -match '^\{' })
        if ($LASTEXITCODE -eq 0 -or $logic.Count -gt 0 -or $script:triesLeft -le 1) {
            return $text
        }
        $script:triesLeft--
    }
}

function Invoke-Probe {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$ProbeArgs)
    $output = & docker run --rm --network $script:net `
        -e P2_JWT_SECRET -e P2_JWT_ISSUER -e P2_JWT_AUDIENCE -e P2_ALLOWED_IDENTITIES `
        --mount "type=bind,source=$work,target=/work" `
        $PythonImage python /work/p2_probe.py @ProbeArgs
    $script:ProbeExit = $LASTEXITCODE
    return @($output)
}

function Invoke-Sql([string]$query) {
    $output = & docker exec -e "SQLCMDPASSWORD=$script:saPassword" $script:sqlName `
        /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -W -h -1 -w 4000 -Q "SET NOCOUNT ON; $query"
    if ($LASTEXITCODE -ne 0) { throw "sqlcmd failed" }
    return @($output)
}

function Invoke-SqlFile([string]$path) {
    $remote = "/tmp/" + [IO.Path]::GetFileName($path)
    & docker cp $path "${script:sqlName}:$remote" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker cp failed" }
    & docker exec -e "SQLCMDPASSWORD=$script:saPassword" $script:sqlName `
        /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -i $remote | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "sql file failed" }
}

function Get-SqlPerms([string]$user) {
    if ($user -notmatch '^[A-Za-z0-9_]+$') { throw "sql user rejected" }
    $parts = @()
    foreach ($table in @("Customers", "Products", "SalesOrders", "SalesOrderItems")) {
        $query = "USE ErpP2Synthetic; EXECUTE AS USER = '$user'; SELECT CONCAT('$table=',COALESCE(HAS_PERMS_BY_NAME('dbo.$table','OBJECT','SELECT'),-1),',',COALESCE(HAS_PERMS_BY_NAME('dbo.$table','OBJECT','INSERT'),-1),',',COALESCE(HAS_PERMS_BY_NAME('dbo.$table','OBJECT','UPDATE'),-1),',',COALESCE(HAS_PERMS_BY_NAME('dbo.$table','OBJECT','DELETE'),-1),',',COALESCE(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CREATE TABLE'),-1),',',COALESCE(HAS_PERMS_BY_NAME('dbo.$table','OBJECT','ALTER'),-1)); REVERT;"
        $found = @(Invoke-Sql $query | ForEach-Object { $_.Trim() } | Where-Object { $_ -match "^$table=" })
        if ($found.Count -ne 1) { throw "permission probe failed for $user $table" }
        $parts += $found[0]
    }
    return ($parts -join ";")
}

function Start-Audit([string]$scope) {
    $filter = if ($scope -eq "both") {
        "(sqlserver.client_app_name=N'ErpP2Java' OR sqlserver.client_app_name=N'ErpP0Baseline')"
    } else {
        "(sqlserver.client_app_name=N'ErpP2Java')"
    }
    Invoke-Sql "IF EXISTS (SELECT 1 FROM sys.server_event_sessions WHERE name='P2Audit') BEGIN ALTER EVENT SESSION P2Audit ON SERVER STATE=STOP; DROP EVENT SESSION P2Audit ON SERVER; END" | Out-Null
    $query = @"
CREATE EVENT SESSION P2Audit ON SERVER
 ADD EVENT sqlserver.sql_statement_starting (ACTION(sqlserver.client_app_name) WHERE $filter),
 ADD EVENT sqlserver.sp_statement_starting (ACTION(sqlserver.client_app_name) WHERE $filter)
 ADD TARGET package0.ring_buffer WITH (MAX_DISPATCH_LATENCY=1 SECONDS);
ALTER EVENT SESSION P2Audit ON SERVER STATE=START;
"@
    Invoke-Sql $query | Out-Null
}

function Get-Audit {
    Start-Sleep -Seconds 3
    $query = @"
DECLARE @events xml;
SELECT @events=CAST(t.target_data AS xml) FROM sys.dm_xe_session_targets t
JOIN sys.dm_xe_sessions s ON t.event_session_address=s.address
WHERE s.name='P2Audit' AND t.target_name='ring_buffer';
IF @events IS NULL SET @events='<RingBufferTarget/>';
IF OBJECT_ID('tempdb..#P2Stmt') IS NOT NULL DROP TABLE #P2Stmt;
SELECT UPPER(REPLACE(REPLACE(e.payload.value('(data[@name=''statement'']/value/text())[1]','nvarchar(4000)'), CHAR(13), ' '), CHAR(10), ' ')) AS statement
INTO #P2Stmt
FROM @events.nodes('/RingBufferTarget/event') e(payload);
SELECT CONCAT('STMT|', statement) FROM #P2Stmt
WHERE statement LIKE '%SALESORDERS%' OR statement LIKE '%SALESORDERITEMS%' OR statement LIKE '%CUSTOMERS%' OR statement LIKE '%PRODUCTS%' OR statement LIKE '%PRODUCTNAME%';
SELECT CONCAT('PRODUCT|', statement) FROM #P2Stmt
WHERE statement LIKE '%PRODUCTS%' OR statement LIKE '%PRODUCTNAME%';
SELECT CONCAT('events=', COUNT(*), ',order_select=', COALESCE(SUM(CASE WHEN statement LIKE '%SALESORDERS%' OR statement LIKE '%SALESORDERITEMS%' OR statement LIKE '%CUSTOMERS%' OR statement LIKE '%PRODUCTS%' OR statement LIKE '%PRODUCTNAME%' THEN 1 ELSE 0 END),0),
 ',dml_ddl=', COALESCE(SUM(CASE WHEN statement LIKE '%INSERT %' OR statement LIKE '%UPDATE %' OR statement LIKE '%DELETE %' OR statement LIKE '%MERGE %' OR statement LIKE '%CREATE %' OR statement LIKE '%ALTER %' OR statement LIKE '%DROP %' OR statement LIKE '%TRUNCATE %' OR statement LIKE '%SELECT % INTO %' THEN 1 ELSE 0 END),0))
FROM #P2Stmt;
"@
    $output = & docker exec -e "SQLCMDPASSWORD=$script:saPassword" $script:sqlName `
        /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -h -1 -y 4000 -I -Q "SET QUOTED_IDENTIFIER ON; SET NOCOUNT ON; $query" 2>&1
    $auditExit = $LASTEXITCODE
    $output = @($output | ForEach-Object { "$_" })
    if ($auditExit -ne 0) {
        $tail = ($output | Select-Object -Last 8) -join " | "
        throw "audit query failed: $tail"
    }
    $script:auditStatements = @($output | Where-Object { $_ -match '^STMT\|' } | ForEach-Object { $_.Substring(5).Trim() })
    $script:productStatements = @($output | Where-Object { $_ -match '^PRODUCT\|' } | ForEach-Object { $_.Substring(8).Trim() })
    $found = @($output | Where-Object { $_ -match '^events=' })
    Invoke-Sql "ALTER EVENT SESSION P2Audit ON SERVER STATE=STOP; DROP EVENT SESSION P2Audit ON SERVER;" | Out-Null
    if ($found.Count -ne 1) { throw "audit result missing" }
    return $found[0].Trim()
}

function Test-OrderPredicate([string]$statement) {
    return $statement -match 'TENANTID'
}

function Add-ProductSql([string]$label) {
    $count = @($script:productStatements).Count
    if ($count -gt 0) {
        $sample = $script:productStatements[0]
        if ($sample.Length -gt 180) { $sample = $sample.Substring(0, 180) }
        Add-Summary ("product_sql_" + $label + "=FAIL count=" + $count + " sample=" + $sample)
        $script:exitCode = 1
    } else {
        Add-Summary ("product_sql_" + $label + "=0")
    }
}

function Get-Fingerprint {
    $orders = @(Invoke-Sql "SELECT CONCAT('orders=',COUNT_BIG(*),':',CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT Id,IsDeleted,Status,OrderNumber,TotalAmount,NetAmount,GrossMargin FROM ErpP2Synthetic.dbo.SalesOrders WHERE OrderNumber LIKE 'P2-SO-%' ORDER BY OrderNumber FOR JSON PATH, INCLUDE_NULL_VALUES)),2)) FROM ErpP2Synthetic.dbo.SalesOrders WHERE OrderNumber LIKE 'P2-SO-%';" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^orders=4:[0-9A-F]{64}$' })
    $items = @(Invoke-Sql "SELECT CONCAT('items=',COUNT_BIG(*),':',CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT i.Id,i.Quantity,i.UnitPrice,i.LineTotal FROM ErpP2Synthetic.dbo.SalesOrderItems i INNER JOIN ErpP2Synthetic.dbo.SalesOrders o ON o.Id=i.SalesOrderId WHERE o.OrderNumber LIKE 'P2-SO-%' ORDER BY i.Id FOR JSON PATH, INCLUDE_NULL_VALUES)),2)) FROM ErpP2Synthetic.dbo.SalesOrderItems i INNER JOIN ErpP2Synthetic.dbo.SalesOrders o ON o.Id=i.SalesOrderId WHERE o.OrderNumber LIKE 'P2-SO-%';" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^items=2:[0-9A-F]{64}$' })
    if ($orders.Count -ne 1 -or $items.Count -ne 1) { throw "fixture fingerprint missing" }
    return ($orders[0] + ";" + $items[0])
}

function New-OwnedContainer([string[]]$DockerArgs) {
    $id = & docker @DockerArgs
    if ($LASTEXITCODE -ne 0) { throw "docker run failed" }
    $text = ($id | Select-Object -Last 1).Trim()
    $owned.Add($text)
    return $text
}

function Add-SafeLog([string]$id, [string]$label) {
    & docker logs --tail 40 $id 2>&1 | ForEach-Object { "$_" } |
        Where-Object { $_ -notmatch '(?i)password|secret|token|jwt|pwd=' } |
        Select-Object -Last 8 |
        ForEach-Object { Add-Summary ($label + "=" + $_) }
}

try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw "docker cli missing" }
    New-Item -ItemType Directory -Path $work | Out-Null
    Copy-Item -LiteralPath $source -Destination (Join-Path $work "p2_probe.py")
    $baseline = Test-Image $BaselineImage
    Add-Summary ("baseline_image=" + $(if ($baseline) { $baseline } else { "ABSENT" }))
    if ($baseline -ne $BaselineImageId) { throw "baseline image is not the signed P0 id" }
    foreach ($name in @($SqlImage, $QdrantImage, $PythonImage)) {
        $present = Test-Image $name
        Add-Summary ("image=" + $name + " " + $(if ($present) { "present" } else { "ABSENT" }))
        if (-not $present) { throw "required local image missing: $name" }
    }
    $runtime = Test-Image $JavaRuntimeImage
    Add-Summary ("java_runtime=" + $JavaRuntimeImage + " " + $(if ($runtime) { "present" } else { "ABSENT" }))
    $selfLines = Invoke-PrepareProbe @("self-check")
    $self = Get-ProbeObject $selfLines
    if (-not $self -or $self.selfCheck -ne "PASS") {
        $tail = (($selfLines | Select-Object -Last 4) -join " | ")
        throw "probe self-check failed: $tail"
    }
    Add-Summary ("self_check=PASS cases=" + $self.cases + " denyCalls=" + $self.denyCalls + " namedOrders=" + $self.namedOrders + " crossTenantRow=" + $self.crossTenantRow)
    $plan = Get-ProbeObject (Invoke-PrepareProbe @("plan"))
    if (-not $plan -or [int]$plan.cases -lt 11) { throw "plan is below 11" }
    Add-Summary ("paired_plan=" + $plan.cases)
    $sqlPath = Join-Path $work "fixture.sql"
    $sqlLines = Invoke-PrepareProbe @("emit-sql")
    if ($script:ProbeExit -ne 0) { throw "emit-sql failed" }
    $sqlLines | Set-Content -LiteralPath $sqlPath -Encoding ascii
    $sqlText = Get-Content -LiteralPath $sqlPath -Raw
    foreach ($marker in @("P2-SO-PARTIAL", "P2-SO-EMPTY", "P2-SO-DELETED", "P2-SO-OTHER", "9999999999999999.99", "0001-01-01T00:00:00", "9999-12-31T23:59:59")) {
        if ($sqlText -notlike "*$marker*") { throw "fixture marker missing: $marker" }
    }
    if ($sqlText -match '(?i)password|xp_|localhost|http://') { throw "fixture sql failed the safety check" }
    Add-Summary "fixture_sql=PASS"
    Add-Summary ("work=" + $work)
    Add-Summary ("tries_left=" + $script:triesLeft)
    if ($PrepareOnly) {
        Add-Summary "prepare=PASS"
        Add-Summary "G2=UNVERIFIED"
        Add-Summary "full_run=not_started"
        return
    }
    if (-not $JavaJar) { throw "full run requires -JavaJar from the Lead build" }
    if (-not (Test-Path -LiteralPath $JavaJar)) { throw "JavaJar not found" }
    Copy-Item -LiteralPath $JavaJar -Destination (Join-Path $work "app.jar")
    if (-not $runtime) {
        & docker pull $JavaRuntimeImage
        if ($LASTEXITCODE -ne 0) { throw "java runtime image pull failed" }
    }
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
    $script:net = "erp-p2-" + $runId
    $script:sqlName = "erp-p2-sql-" + $runId
    $networkId = (& docker network create --internal --label "ai.erp.p2=$runId" $script:net | Select-Object -Last 1).Trim()
    if ($LASTEXITCODE -ne 0) { throw "network create failed" }
    New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $script:sqlName, "--network", $script:net, "--network-alias", "p0-sql",
        "--label", "ai.erp.p2=$runId", "-e", "ACCEPT_EULA=Y", "-e", "MSSQL_PID=Developer",
        "-e", "MSSQL_SA_PASSWORD=$($script:saPassword)", $SqlImage
    ) | Out-Null
    New-OwnedContainer @(
        "run", "-d", "--rm", "--name", ("erp-p2-vec-" + $runId), "--network", $script:net, "--network-alias", "p0-vec",
        "--label", "ai.erp.p2=$runId", $QdrantImage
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
    $apiName = "erp-p2-api-" + $runId
    $script:apiId = New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $apiName, "--network", $script:net, "--network-alias", "p0-api",
        "--label", "ai.erp.p2=$runId",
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
    Invoke-Sql "USE ErpP2Synthetic; ALTER ROLE db_owner DROP MEMBER erp_p2_dotnet; GRANT SELECT ON dbo.Customers TO erp_p2_dotnet; GRANT SELECT ON dbo.Products TO erp_p2_dotnet; GRANT SELECT ON dbo.SalesOrders TO erp_p2_dotnet; GRANT SELECT ON dbo.SalesOrderItems TO erp_p2_dotnet; GRANT SELECT ON dbo.Customers TO erp_p2_java; GRANT SELECT ON dbo.Products TO erp_p2_java; GRANT SELECT ON dbo.SalesOrders TO erp_p2_java; GRANT SELECT ON dbo.SalesOrderItems TO erp_p2_java; DENY INSERT, UPDATE, DELETE TO erp_p2_dotnet; DENY INSERT, UPDATE, DELETE TO erp_p2_java;" | Out-Null
    $dotnetPerm = Get-SqlPerms "erp_p2_dotnet"
    $javaPerm = Get-SqlPerms "erp_p2_java"
    Add-Summary ("dotnet_sql_perms=" + $dotnetPerm)
    Add-Summary ("java_sql_perms=" + $javaPerm)
    $expectedPerm = "Customers=1,0,0,0,0,0;Products=1,0,0,0,0,0;SalesOrders=1,0,0,0,0,0;SalesOrderItems=1,0,0,0,0,0"
    if ($dotnetPerm -ne $expectedPerm -or $javaPerm -ne $expectedPerm) { throw "read-only permission precondition failed" }
    Invoke-SqlFile $sqlPath
    $before = Get-Fingerprint
    Add-Summary ("fingerprint_before=" + $before)
    $javaName = "erp-p2-java-" + $runId
    $script:javaId = New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $javaName, "--network", $script:net, "--network-alias", "p2-java",
        "--label", "ai.erp.p2=$runId",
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
    Start-Audit "java"
    $deny = Get-ProbeObject (Invoke-Probe "deny" "http://p2-java:8080")
    $denyAudit = Get-Audit
    Add-Summary ("deny=" + $deny.deny + " failed=" + $deny.failed)
    Add-Summary ("audit_java_deny=" + $denyAudit)
    if ($script:ProbeExit -ne 0 -or $deny.deny -ne "PASS") { $exitCode = 1 }
    if ($denyAudit -notmatch 'order_select=0,dml_ddl=0$') { $exitCode = 1; Add-Summary "audit_java_deny=FAIL" }
    Add-ProductSql "deny"
    Start-Audit "java"
    $cross = Get-ProbeObject (Invoke-Probe "cross" "http://p2-java:8080")
    $crossAudit = Get-Audit
    $crossBad = @($script:auditStatements | Where-Object { -not (Test-OrderPredicate $_) })
    $crossSample = ""
    if ($script:auditStatements.Count -gt 0) {
        $crossSample = $script:auditStatements[0]
        if ($crossSample.Length -gt 220) { $crossSample = $crossSample.Substring(0, 220) }
    }
    Add-Summary ("cross=" + $cross.cross + " status=" + $cross.status + " title=" + $cross.title + " detail=" + $cross.detail)
    Add-Summary ("audit_java_cross=" + $crossAudit + " statements=" + $script:auditStatements.Count + " bad=" + $crossBad.Count)
    Add-Summary ("cross_sql_sample=" + $crossSample)
    if ($script:ProbeExit -ne 0 -or $cross.cross -ne "PASS") { $exitCode = 1 }
    if ($crossAudit -notmatch 'order_select=[1-9][0-9]*,dml_ddl=0$' -or $crossBad.Count -gt 0) { $exitCode = 1; Add-Summary "audit_java_cross=FAIL" }
    Add-ProductSql "cross"
    Start-Audit "java"
    $allow = Get-ProbeObject (Invoke-Probe "allow" "http://p2-java:8080")
    $allowAudit = Get-Audit
    Add-Summary ("allow=" + $allow.allow + " list=" + $allow.listStatus + " fulfillment=" + $allow.fulfillmentStatus)
    Add-Summary ("audit_java_allow=" + $allowAudit)
    if ($script:ProbeExit -ne 0 -or $allow.allow -ne "PASS") { $exitCode = 1 }
    if ($allowAudit -notmatch 'order_select=[1-9][0-9]*,dml_ddl=0$') { $exitCode = 1; Add-Summary "audit_java_allow=FAIL" }
    Add-ProductSql "allow"
    Start-Audit "both"
    $batch = Get-ProbeObject (Invoke-Probe "batch" "http://p0-api" "http://p2-java:8080" "/work/cases.jsonl")
    $roundAudit = Get-Audit
    Add-Summary ("batch=" + $batch.batch + " count=" + $batch.count + " failed=" + $batch.failed)
    Add-Summary ("audit_round=" + $roundAudit)
    if ($batch.lead) { Add-Summary ("lead_open=" + ($batch.lead -join ",")) }
    if ($script:ProbeExit -ne 0 -or $batch.batch -ne "PASS") { $exitCode = 1 }
    if ($roundAudit -notmatch 'dml_ddl=0$') { $exitCode = 1; Add-Summary "audit_round=FAIL" }
    Add-ProductSql "round"
    $after = Get-Fingerprint
    Add-Summary ("fingerprint_after=" + $after)
    if ($before -ne $after) { $exitCode = 1; Add-Summary "fingerprint=CHANGED" } else { Add-Summary "fingerprint=STABLE" }
    $published = @()
    foreach ($id in $owned) {
        $ports = & docker inspect --format "{{json .HostConfig.PortBindings}}" $id 2>$null
        if ($ports -and $ports -ne "{}" -and $ports -ne "null") { $published += $ports }
    }
    if ($published.Count -gt 0) { $exitCode = 1; Add-Summary ("published_port=" + ($published -join ",")) } else { Add-Summary "published_port=none" }
    Add-Summary "G2=UNVERIFIED"
    Add-Summary ("result=" + $(if ($exitCode -eq 0) { "MEASURED_CHECKS_PASS" } else { "MEASURED_CHECKS_FAIL" }))
}
catch {
    $exitCode = 2
    $msg = $_.Exception.Message
    foreach ($secret in @($script:saPassword, $script:dotnetPass, $script:javaPass, $env:P2_JWT_SECRET, $env:ERP_SQLSERVER_PASSWORD, $env:Jwt__SecretKey)) {
        if ($secret) { $msg = $msg.Replace($secret, "***") }
    }
    Add-Summary ("blocked=" + $msg)
    Add-Summary "G2=UNVERIFIED"
}
finally {
    foreach ($id in $owned) {
        $ports = & docker inspect --format "{{json .HostConfig.PortBindings}}" $id 2>$null
        if ($ports -and $ports -ne "{}" -and $ports -ne "null") {
            $script:exitCode = 1
            Add-Summary ("published_port=" + $ports)
        }
        & docker stop --time 3 $id 2>$null | Out-Null
    }
    if ($networkId) { & docker network rm $networkId 2>$null | Out-Null }
    if ($runId) {
        & docker ps -aq --filter "label=ai.erp.p2=$runId" 2>$null | ForEach-Object { & docker stop --time 3 $_ 2>$null | Out-Null }
        & docker network ls --filter "label=ai.erp.p2=$runId" -q 2>$null | ForEach-Object { & docker network rm $_ 2>$null | Out-Null }
    }
    Remove-Item Env:P2_JWT_SECRET, Env:P2_JWT_ISSUER, Env:P2_JWT_AUDIENCE, Env:P2_ALLOWED_IDENTITIES, Env:ERP_SALES_PILOT_JWT_SECRET, Env:ERP_SALES_PILOT_JWT_ISSUER, Env:ERP_SALES_PILOT_JWT_AUDIENCE, Env:ERP_SALES_PILOT_ALLOWED_IDENTITIES, Env:ERP_SQLSERVER_PASSWORD, Env:ERP_SQLSERVER_URL, Env:Jwt__SecretKey, Env:ConnectionStrings__DefaultConnection -ErrorAction SilentlyContinue
    Add-Summary "cleanup_attempted"
    if ($work -and (Test-Path -LiteralPath $work)) {
        $summary | Set-Content -LiteralPath (Join-Path $work "summary.txt") -Encoding utf8NoBOM
    }
}
exit $exitCode
