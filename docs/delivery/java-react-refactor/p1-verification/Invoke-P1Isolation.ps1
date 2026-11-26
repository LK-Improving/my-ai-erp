# Isolated P1 sales-snapshot comparison. Synthetic data only. Does not sign G1.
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
$runId = (Get-Date -Format "yyMMddHHmmss") + (Get-Random -Maximum 65535).ToString("x4")
$work = Join-Path $env:TEMP ("ainativeerp-p1-" + $runId)
$source = Join-Path $PSScriptRoot "p1_probe.py"
$owned = New-Object System.Collections.Generic.List[string]
$networkId = $null
$summary = New-Object System.Collections.Generic.List[string]
$exitCode = 0

function Add-Summary([string]$line) {
    $summary.Add($line)
    Write-Output $line
}

function Test-Image([string]$name) {
    $id = & docker image inspect --format "{{.Id}}" $name 2>$null
    if ($LASTEXITCODE -ne 0) { return $null }
    return $id.Trim()
}

function Invoke-Probe {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$ProbeArgs)
    $output = & docker run --rm --network $net `
        -e P1_JWT_SECRET -e P1_JWT_ISSUER -e P1_JWT_AUDIENCE `
        --mount "type=bind,source=$work,target=/work" `
        $PythonImage python /work/p1_probe.py @ProbeArgs
    $script:ProbeExit = $LASTEXITCODE
    return @($output)
}

function Get-ProbeObject([string[]]$lines) {
    $json = @($lines | Where-Object { $_ -match '^\{' } | Select-Object -Last 1)
    if (-not $json) { return $null }
    return ($json | ConvertFrom-Json)
}

function Invoke-Sql([string]$query) {
    $output = & docker exec -e "SQLCMDPASSWORD=$env:MSSQL_SA_PASSWORD" $sqlName `
        /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -W -h -1 -Q "SET NOCOUNT ON; $query"
    if ($LASTEXITCODE -ne 0) { throw "sqlcmd failed" }
    return @($output)
}

function Invoke-SqlFile([string]$path) {
    $remote = "/tmp/" + [IO.Path]::GetFileName($path)
    & docker cp $path "${sqlName}:$remote" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "docker cp failed" }
    & docker exec -e "SQLCMDPASSWORD=$env:MSSQL_SA_PASSWORD" $sqlName `
        /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -i $remote | Out-Null
    if ($LASTEXITCODE -ne 0) { throw "sql file failed" }
}

function Get-Fingerprint {
    $query = "SELECT CONCAT(COUNT_BIG(*),':',CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM ErpP1Synthetic.dbo.SalesDashboards ORDER BY StatDate FOR JSON PATH, INCLUDE_NULL_VALUES)),2)) FROM ErpP1Synthetic.dbo.SalesDashboards;"
    $found = @(Invoke-Sql $query | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^\d+:(?:[0-9A-F]{64})?$' })
    if ($found.Count -ne 1) { throw "snapshot fingerprint missing" }
    return $found[0]
}

function Get-SqlPerms([string]$user) {
    $query = "USE ErpP1Synthetic; EXECUTE AS USER = '$user'; SELECT CONCAT('sql_perms=',COALESCE(HAS_PERMS_BY_NAME('dbo.SalesDashboards','OBJECT','SELECT'),-1),',',COALESCE(HAS_PERMS_BY_NAME('dbo.SalesDashboards','OBJECT','INSERT'),-1),',',COALESCE(HAS_PERMS_BY_NAME('dbo.SalesDashboards','OBJECT','UPDATE'),-1),',',COALESCE(HAS_PERMS_BY_NAME('dbo.SalesDashboards','OBJECT','DELETE'),-1),',',COALESCE(HAS_PERMS_BY_NAME(DB_NAME(),'DATABASE','CREATE TABLE'),-1),',',COALESCE(HAS_PERMS_BY_NAME('dbo.SalesDashboards','OBJECT','ALTER'),-1)); REVERT;"
    $found = @(Invoke-Sql $query | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^sql_perms=' })
    if ($found.Count -ne 1) { throw "permission probe failed for $user" }
    return $found[0]
}

function Start-Audit([string]$appName = "ErpP1Java") {
    if ($appName -notmatch '^[A-Za-z0-9]+$') { throw "audit app name rejected" }
    Invoke-Sql "IF EXISTS (SELECT 1 FROM sys.server_event_sessions WHERE name='P1Audit') BEGIN ALTER EVENT SESSION P1Audit ON SERVER STATE=STOP; DROP EVENT SESSION P1Audit ON SERVER; END" | Out-Null
    $query = @"
CREATE EVENT SESSION P1Audit ON SERVER
 ADD EVENT sqlserver.sql_statement_starting (ACTION(sqlserver.client_app_name) WHERE (sqlserver.client_app_name=N'$appName')),
 ADD EVENT sqlserver.sp_statement_starting (ACTION(sqlserver.client_app_name) WHERE (sqlserver.client_app_name=N'$appName'))
 ADD TARGET package0.ring_buffer WITH (MAX_DISPATCH_LATENCY=1 SECONDS);
ALTER EVENT SESSION P1Audit ON SERVER STATE=START;
"@
    Invoke-Sql $query | Out-Null
}

function Get-Audit {
    Start-Sleep -Seconds 3
    $query = @"
DECLARE @events xml;
SELECT @events=CAST(t.target_data AS xml) FROM sys.dm_xe_session_targets t
JOIN sys.dm_xe_sessions s ON t.event_session_address=s.address
WHERE s.name='P1Audit' AND t.target_name='ring_buffer';
WITH statements AS (
 SELECT UPPER(e.payload.value('(data[@name=''statement'']/value/text())[1]','nvarchar(4000)')) AS statement
 FROM @events.nodes('/RingBufferTarget/event') e(payload)
)
SELECT CONCAT('events=', COUNT(*), ',sales_select=', COALESCE(SUM(CASE WHEN statement LIKE '%SELECT%SALESDASHBOARDS%' THEN 1 ELSE 0 END),0),
 ',dml_ddl=', COALESCE(SUM(CASE WHEN statement LIKE '%INSERT %' OR statement LIKE '%UPDATE %' OR statement LIKE '%DELETE %' OR statement LIKE '%MERGE %' OR statement LIKE '%CREATE %' OR statement LIKE '%ALTER %' OR statement LIKE '%DROP %' OR statement LIKE '%TRUNCATE %' OR statement LIKE '%SELECT % INTO %' THEN 1 ELSE 0 END),0))
FROM statements;
"@
    $output = & docker exec -e "SQLCMDPASSWORD=$env:MSSQL_SA_PASSWORD" $sqlName `
        /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -W -h -1 -I -Q "SET QUOTED_IDENTIFIER ON; SET NOCOUNT ON; $query"
    if ($LASTEXITCODE -ne 0) { throw "audit query failed" }
    $found = @($output | Where-Object { $_ -match '^events=' })
    Invoke-Sql "ALTER EVENT SESSION P1Audit ON SERVER STATE=STOP; DROP EVENT SESSION P1Audit ON SERVER;" | Out-Null
    if ($found.Count -ne 1) { throw "audit result missing" }
    return $found[0].Trim()
}

function New-OwnedContainer([string[]]$DockerArgs) {
    $id = & docker @DockerArgs
    if ($LASTEXITCODE -ne 0) { throw "docker run failed" }
    $text = ($id | Select-Object -Last 1).Trim()
    $owned.Add($text)
    return $text
}

try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { throw "docker cli missing" }
    New-Item -ItemType Directory -Path $work | Out-Null
    Copy-Item -LiteralPath $source -Destination (Join-Path $work "p1_probe.py")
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
    $sampleRoot = Join-Path $env:TEMP "ainativeerp-p0-a6bc7aa-20261125"
    foreach ($file in @("sample.py", "sample-audit.ps1", "http-final.jsonl")) {
        $path = Join-Path $sampleRoot $file
        Add-Summary ("p0_sample=" + $file + " " + $(if (Test-Path -LiteralPath $path) { "present" } else { "ABSENT" }))
    }
    $self = & docker run --rm --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p1_probe.py self-check
    if ($LASTEXITCODE -ne 0) { $self; throw "probe self-check failed" }
    Add-Summary (($self | Where-Object { $_ -match '^\{' } | Select-Object -Last 1))
    $plan = & docker run --rm --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p1_probe.py plan-count
    if ($LASTEXITCODE -ne 0) { throw "plan-count failed" }
    $planObject = Get-ProbeObject $plan
    Add-Summary ("paired_plan=" + $planObject.pairedRequests)
    if ([int]$planObject.pairedRequests -lt 100) { throw "paired plan is below 100" }
    Add-Summary ("work=" + $work)
    if ($PrepareOnly) {
        Add-Summary "prepare=PASS"
        Add-Summary "G1=UNVERIFIED"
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
    $env:MSSQL_SA_PASSWORD = "P1a" + [guid]::NewGuid().ToString("N")
    $dotnetPass = "P1b" + [guid]::NewGuid().ToString("N")
    $javaPass = "P1c" + [guid]::NewGuid().ToString("N")
    $env:P1_JWT_SECRET = [guid]::NewGuid().ToString("N") + [guid]::NewGuid().ToString("N")
    $env:P1_JWT_ISSUER = "erp-p1-synthetic"
    $env:P1_JWT_AUDIENCE = "erp-p1-synthetic"
    $env:ERP_SALES_PILOT_JWT_SECRET = $env:P1_JWT_SECRET
    $env:ERP_SALES_PILOT_JWT_ISSUER = $env:P1_JWT_ISSUER
    $env:ERP_SALES_PILOT_JWT_AUDIENCE = $env:P1_JWT_AUDIENCE
    $env:P1_ALLOWED_IDENTITIES = "pilot.reader@tenant-a,other.reader@tenant-b"
    $env:ERP_SALES_PILOT_ALLOWED_IDENTITIES = $env:P1_ALLOWED_IDENTITIES
    $env:ERP_SQLSERVER_PASSWORD = $javaPass
    $env:Jwt__SecretKey = $env:P1_JWT_SECRET
    $javaUrl = "jdbc:sqlserver://p0-sql:1433;databaseName=ErpP1Synthetic;encrypt=true;trustServerCertificate=true;applicationName=ErpP1Java"
    $env:ERP_SQLSERVER_URL = $javaUrl
    $env:ConnectionStrings__DefaultConnection = "Server=p0-sql,1433;Database=ErpP1Synthetic;User Id=erp_p0_app;Password=$dotnetPass;TrustServerCertificate=True;Connect Timeout=8;Application Name=ErpP0Baseline"
    $net = "erp-p1-" + $runId
    $sqlName = "erp-p1-sql-" + $runId
    $networkId = (& docker network create --internal --label "ai.erp.p1=$runId" $net).Trim()
    if ($LASTEXITCODE -ne 0) { throw "network create failed" }
    New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $sqlName, "--network", $net, "--network-alias", "p0-sql",
        "--label", "ai.erp.p1=$runId", "-e", "ACCEPT_EULA=Y", "-e", "MSSQL_PID=Developer", "-e", "MSSQL_SA_PASSWORD",
        $SqlImage
    ) | Out-Null
    New-OwnedContainer @(
        "run", "-d", "--rm", "--name", ("erp-p1-vec-" + $runId), "--network", $net, "--network-alias", "p0-vec",
        "--label", "ai.erp.p1=$runId", $QdrantImage
    ) | Out-Null
    $sqlReady = $false
    foreach ($n in 1..30) {
        & docker exec -e "SQLCMDPASSWORD=$env:MSSQL_SA_PASSWORD" $sqlName /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C -b -l 2 -Q "SELECT 1" 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $sqlReady = $true; break }
        Start-Sleep -Seconds 2
    }
    if (-not $sqlReady) { throw "isolated SQL Server did not become ready" }
    Invoke-Sql "CREATE DATABASE ErpP1Synthetic;" | Out-Null
    Invoke-Sql "CREATE LOGIN erp_p0_app WITH PASSWORD='$dotnetPass'; CREATE LOGIN erp_p1_java WITH PASSWORD='$javaPass';" | Out-Null
    Invoke-Sql "USE ErpP1Synthetic; CREATE USER erp_p0_app FOR LOGIN erp_p0_app; ALTER ROLE db_owner ADD MEMBER erp_p0_app; CREATE USER erp_p1_java FOR LOGIN erp_p1_java;" | Out-Null
    $vectorReady = $false
    foreach ($n in 1..20) {
        & docker run --rm --network $net $PythonImage python -c "import urllib.request; urllib.request.urlopen('http://p0-vec:6333/readyz', timeout=2)" 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $vectorReady = $true; break }
        Start-Sleep -Seconds 2
    }
    if (-not $vectorReady) { throw "isolated qdrant did not become ready" }
    $apiName = "erp-p1-api-" + $runId
    $script:apiId = New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $apiName, "--network", $net, "--network-alias", "p0-api",
        "--label", "ai.erp.p1=$runId",
        "-e", "ASPNETCORE_ENVIRONMENT=Production",
        "-e", "ConnectionStrings__DefaultConnection",
        "-e", "Jwt__SecretKey", "-e", "Jwt__Issuer=$env:P1_JWT_ISSUER", "-e", "Jwt__Audience=$env:P1_JWT_AUDIENCE",
        "-e", "Chat__Provider=Ollama", "-e", "Chat__Ollama__Endpoint=http://127.0.0.1:11434",
        "-e", "Embedding__Provider=Ollama", "-e", "Embedding__Endpoint=http://127.0.0.1:11434",
        "-e", "Qdrant__Endpoint=http://p0-vec:6333", "-e", "Qdrant__GrpcEndpoint=http://p0-vec:6334",
        "-e", "Infrastructure__Cache__Provider=Memory", "-e", "Infrastructure__EventBus__Provider=InMemory",
        $BaselineImage
    )
    $apiReady = $null
    foreach ($n in 1..40) {
        $apiReady = Get-ProbeObject (Invoke-Probe "once" "http://p0-api/api/SalesDashboard/latest" "anonymous")
        if ($apiReady -and $apiReady.status -eq 401 -and $apiReady.bodyBytes -eq 0 -and $apiReady.bearerChallenge) { break }
        $apiReady = $null
        Start-Sleep -Seconds 3
    }
    if (-not $apiReady) { throw "isolated baseline API did not become ready" }
    Add-Summary "dotnet_ready=401"
    Invoke-Sql "USE ErpP1Synthetic; ALTER ROLE db_owner DROP MEMBER erp_p0_app; GRANT SELECT ON dbo.SalesDashboards TO erp_p0_app; GRANT SELECT ON dbo.SalesDashboards TO erp_p1_java; DENY INSERT, UPDATE, DELETE TO erp_p0_app; DENY INSERT, UPDATE, DELETE TO erp_p1_java;" | Out-Null
    $dotnetPerm = Get-SqlPerms "erp_p0_app"
    $javaPerm = Get-SqlPerms "erp_p1_java"
    Add-Summary ("dotnet_" + $dotnetPerm)
    Add-Summary ("java_" + $javaPerm)
    if ($dotnetPerm -ne "sql_perms=1,0,0,0,0,0" -or $javaPerm -ne "sql_perms=1,0,0,0,0,0") {
        throw "read-only permission precondition failed"
    }

    function Start-Mode([string]$profiles) {
        $modeName = "erp-p1-mode-" + $runId
        $dockerArgs = @(
            "run", "-d", "--rm", "--name", $modeName, "--network", $net, "--network-alias", "p1-mode",
            "--label", "ai.erp.p1=$runId",
            "--mount", "type=bind,source=$work\app.jar,target=/tmp/ainativeerp.jar,readonly"
        )
        if ($profiles) { $dockerArgs += @("-e", "SPRING_PROFILES_ACTIVE=$profiles") }
        $dockerArgs += @(
            "-e", "ERP_SQLSERVER_URL", "-e", "ERP_SQLSERVER_USERNAME=erp_p1_java", "-e", "ERP_SQLSERVER_PASSWORD",
            "-e", "ERP_SALES_PILOT_JWT_SECRET", "-e", "ERP_SALES_PILOT_JWT_ISSUER",
            "-e", "ERP_SALES_PILOT_JWT_AUDIENCE", "-e", "ERP_SALES_PILOT_ALLOWED_IDENTITIES",
            $JavaRuntimeImage, "java", "-jar", "/tmp/ainativeerp.jar"
        )
        return New-OwnedContainer $dockerArgs
    }
    function Test-ModeDenied([string]$label, [string]$profiles) {
        $id = Start-Mode $profiles
        $exposed = $false
        $seen = "no-response"
        foreach ($n in 1..15) {
            $probe = Get-ProbeObject (Invoke-Probe "once" "http://p1-mode:8080/api/SalesDashboard/latest" "approved-a")
            if ($probe -and -not $probe.error) {
                $seen = [string]$probe.status
                $title = ""
                if ($probe.values) { $title = [string]$probe.values.title }
                if ($probe.pilotShape) { $exposed = $true; break }
                if ($probe.status -eq 403) { break }
            }
            $state = (& docker inspect --format "{{.State.Status}}" $id 2>$null)
            if ($state -eq "exited") { $seen = "exited"; break }
            Start-Sleep -Seconds 2
        }
        docker stop --time 3 $id | Out-Null
        $result = if ($exposed) { "FAIL" } else { "PASS" }
        Add-Summary ("mode_" + $label + "=" + $result + " seen=" + $seen)
        if ($exposed) { $script:exitCode = 1 }
    }
    Test-ModeDenied "default" ""
    Test-ModeDenied "sqlserver" "sqlserver"
    Test-ModeDenied "sales-pilot" "sales-pilot"

    $javaName = "erp-p1-java-" + $runId
    $script:javaId = New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $javaName, "--network", $net, "--network-alias", "p1-java",
        "--label", "ai.erp.p1=$runId",
        "-e", "SPRING_PROFILES_ACTIVE=sqlserver,sales-pilot",
        "-e", "ERP_SQLSERVER_URL", "-e", "ERP_SQLSERVER_USERNAME=erp_p1_java", "-e", "ERP_SQLSERVER_PASSWORD",
        "-e", "ERP_SALES_PILOT_JWT_SECRET", "-e", "ERP_SALES_PILOT_JWT_ISSUER",
        "-e", "ERP_SALES_PILOT_JWT_AUDIENCE", "-e", "ERP_SALES_PILOT_ALLOWED_IDENTITIES",
        "--mount", "type=bind,source=$work\app.jar,target=/tmp/ainativeerp.jar,readonly",
        $JavaRuntimeImage, "java", "-jar", "/tmp/ainativeerp.jar"
    )
    $javaReady = $null
    foreach ($n in 1..40) {
        $javaReady = Get-ProbeObject (Invoke-Probe "once" "http://p1-java:8080/api/SalesDashboard/latest" "anonymous")
        if ($javaReady -and $javaReady.status -eq 401 -and $javaReady.bodyBytes -eq 0 -and $javaReady.bearerChallenge) { break }
        $javaReady = $null
        Start-Sleep -Seconds 3
    }
    if (-not $javaReady) {
        & docker logs --tail 40 $script:javaId 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -notmatch '(?i)password|secret|token|jwt' } | Select-Object -Last 12 | ForEach-Object { Add-Summary ("java_log=" + $_) }
        throw "pilot API did not become ready"
    }
    Add-Summary "java_ready=401"
    $contractFailed = 0
    $contractCount = 0
    foreach ($phase in @("populated", "boundary", "empty", "missing")) {
        if ($phase -eq "populated" -or $phase -eq "boundary") {
            $sqlPath = Join-Path $work ($phase + ".sql")
            & docker run --rm --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p1_probe.py emit-sql $phase |
                Set-Content -LiteralPath $sqlPath -Encoding Ascii
            Invoke-SqlFile $sqlPath
        } elseif ($phase -eq "empty") {
            Invoke-Sql "DELETE FROM ErpP1Synthetic.dbo.SalesDashboards;" | Out-Null
        } else {
            Invoke-Sql "USE ErpP1Synthetic; IF OBJECT_ID('dbo.SalesDashboardsP1Held') IS NOT NULL DROP TABLE dbo.SalesDashboardsP1Held; EXEC sp_rename 'dbo.SalesDashboards','SalesDashboardsP1Held';" | Out-Null
        }
        if ($phase -eq "missing") {
            $before = "missing"
            $batch = Get-ProbeObject (Invoke-Probe "batch" $phase "http://p0-api/api/SalesDashboard/latest" "http://p1-java:8080/api/SalesDashboard/latest" ("/work/" + $phase + ".jsonl"))
            $held = @(Invoke-Sql "SELECT CONCAT('held=',COUNT_BIG(*)) FROM ErpP1Synthetic.dbo.SalesDashboardsP1Held;" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^held=' })
            $absent = @(Invoke-Sql "SELECT CONCAT('absent=',CASE WHEN OBJECT_ID('ErpP1Synthetic.dbo.SalesDashboards') IS NULL THEN 1 ELSE 0 END);" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match '^absent=' })
            Add-Summary ("batch_missing=" + $batch.count + " failed=" + $batch.failed + " " + $held[0] + " " + $absent[0])
            if ($held[0] -ne "held=0" -or $absent[0] -ne "absent=1") { throw "missing-table fixture changed" }
        } else {
            $before = Get-Fingerprint
            $batch = Get-ProbeObject (Invoke-Probe "batch" $phase "http://p0-api/api/SalesDashboard/latest" "http://p1-java:8080/api/SalesDashboard/latest" ("/work/" + $phase + ".jsonl"))
            $after = Get-Fingerprint
            if ($before -ne $after) { throw "snapshot changed during $phase" }
            Add-Summary ("batch_" + $phase + "=" + $batch.count + " failed=" + $batch.failed + " fingerprint_stable=true")
        }
        $contractCount += [int]$batch.count
        $contractFailed += [int]$batch.failed
        if ($ProbeExit -ne 0) { $script:exitCode = 1 }
    }
    Add-Summary ("paired_executed=" + $contractCount + " failed=" + $contractFailed)
    if ($contractCount -lt 100) { throw "executed paired requests below 100" }

    Invoke-Sql "USE ErpP1Synthetic; EXEC sp_rename 'dbo.SalesDashboardsP1Held','SalesDashboards';" | Out-Null
    $sqlPath = Join-Path $work "populated-restore.sql"
    & docker run --rm --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p1_probe.py emit-sql populated |
        Set-Content -LiteralPath $sqlPath -Encoding Ascii
    Invoke-SqlFile $sqlPath
    Start-Audit
    foreach ($identity in @("missing-name", "missing-tenant", "stranger", "role-wildcard")) {
        Invoke-Probe "once" "http://p1-java:8080/api/SalesDashboard/latest" $identity | Out-Null
    }
    $denyOnly = Get-Audit
    Add-Summary ("audit_java_deny=" + $denyOnly)
    if ($denyOnly -notmatch 'sales_select=0,dml_ddl=0$') { $script:exitCode = 1; Add-Summary "audit_java_deny=FAIL" }
    Start-Audit
    foreach ($n in 1..3) {
        Invoke-Probe "once" "http://p1-java:8080/api/SalesDashboard/latest" "hs384" | Out-Null
    }
    $hs384Audit = Get-Audit
    Add-Summary ("audit_java_hs384=" + $hs384Audit)
    if ($hs384Audit -notmatch 'sales_select=0,dml_ddl=0$') { $script:exitCode = 1; Add-Summary "audit_java_hs384=FAIL" }
    Start-Audit
    Invoke-Probe "once" "http://p1-java:8080/api/SalesDashboard/latest" "approved-a" | Out-Null
    $allowAudit = Get-Audit
    Add-Summary ("audit_java_allow=" + $allowAudit)
    if ($allowAudit -notmatch 'sales_select=[1-9][0-9]*,dml_ddl=0$') { $script:exitCode = 1; Add-Summary "audit_java_allow=FAIL" }

    Invoke-Probe "perf" "http://p0-api/api/SalesDashboard/latest" "/work/perf-dotnet.json" | Out-Null
    Invoke-Probe "perf" "http://p1-java:8080/api/SalesDashboard/latest" "/work/perf-java.json" | Out-Null
    $perfDotnet = Get-Content -LiteralPath (Join-Path $work "perf-dotnet.json") -Raw | ConvertFrom-Json
    $perfJava = Get-Content -LiteralPath (Join-Path $work "perf-java.json") -Raw | ConvertFrom-Json
    Add-Summary ("perf_dotnet_p95=" + $perfDotnet.p95Ms + " fiveXxRatio=" + $perfDotnet.fiveXxRatio + " credible=" + $perfDotnet.credible)
    Add-Summary ("perf_java_p95=" + $perfJava.p95Ms + " fiveXxRatio=" + $perfJava.fiveXxRatio + " credible=" + $perfJava.credible)
    if ($perfDotnet.credible -and $perfJava.credible) {
        $limit = [math]::Ceiling([double]$perfDotnet.p95Ms * 1.2)
        $hot = if ([double]$perfJava.p95Ms -le $limit -and [double]$perfJava.fiveXxRatio -le [double]$perfDotnet.fiveXxRatio) { "PASS" } else { "FAIL" }
        Add-Summary ("perf_hot=" + $hot + " limitMs=" + $limit)
        if ($hot -eq "FAIL") { $script:exitCode = 1 }
    } else {
        Add-Summary "perf_hot=UNVERIFIED"
    }
    function Test-Entry([string]$identity, [int]$expectStatus, [string]$expectGate, [string]$expectUpstream) {
        $probe = Get-ProbeObject (Invoke-Probe "once" "http://p1-gate/api/SalesDashboard/latest" $identity "entry")
        $upstream = ""
        if ($probe -and $null -ne $probe.upstream) { $upstream = [string]$probe.upstream }
        $ok = $probe -and ([int]$probe.status -eq $expectStatus) -and ([string]$probe.gate -eq $expectGate) -and ($upstream -eq $expectUpstream)
        if ($expectStatus -eq 401 -and $probe) {
            $ok = $ok -and ([int]$probe.bodyBytes -eq 0) -and [bool]$probe.bearerChallenge -and -not $probe.mediaType
        }
        return [bool]$ok
    }
    function Reset-PopulatedFixture {
        $sqlPath = Join-Path $work "cold-populated.sql"
        & docker run --rm --mount "type=bind,source=$work,target=/work,readonly" $PythonImage python /work/p1_probe.py emit-sql populated |
            Set-Content -LiteralPath $sqlPath -Encoding Ascii
        Invoke-SqlFile $sqlPath
    }
    function Wait-Anonymous([string]$url) {
        $sw = [Diagnostics.Stopwatch]::StartNew()
        $ready = $null
        foreach ($n in 1..40) {
            $ready = Get-ProbeObject (Invoke-Probe "once" $url "anonymous")
            if ($ready -and $ready.status -eq 401 -and $ready.bodyBytes -eq 0 -and $ready.bearerChallenge) { break }
            $ready = $null
            Start-Sleep -Seconds 3
        }
        $sw.Stop()
        return @{ Ready = [bool]$ready; Ms = [int]$sw.ElapsedMilliseconds }
    }
    function Start-BaselineApi([string]$name) {
        return New-OwnedContainer @(
            "run", "-d", "--rm", "--name", $name, "--network", $net, "--network-alias", "p0-api",
            "--label", "ai.erp.p1=$runId",
            "-e", "ASPNETCORE_ENVIRONMENT=Production",
            "-e", "ConnectionStrings__DefaultConnection",
            "-e", "Jwt__SecretKey", "-e", "Jwt__Issuer=$env:P1_JWT_ISSUER", "-e", "Jwt__Audience=$env:P1_JWT_AUDIENCE",
            "-e", "Chat__Provider=Ollama", "-e", "Chat__Ollama__Endpoint=http://127.0.0.1:11434",
            "-e", "Embedding__Provider=Ollama", "-e", "Embedding__Endpoint=http://127.0.0.1:11434",
            "-e", "Qdrant__Endpoint=http://p0-vec:6333", "-e", "Qdrant__GrpcEndpoint=http://p0-vec:6334",
            "-e", "Infrastructure__Cache__Provider=Memory", "-e", "Infrastructure__EventBus__Provider=InMemory",
            $BaselineImage
        )
    }
    function Start-PilotJava([string]$name) {
        return New-OwnedContainer @(
            "run", "-d", "--rm", "--name", $name, "--network", $net, "--network-alias", "p1-java",
            "--label", "ai.erp.p1=$runId",
            "-e", "SPRING_PROFILES_ACTIVE=sqlserver,sales-pilot",
            "-e", "ERP_SQLSERVER_URL", "-e", "ERP_SQLSERVER_USERNAME=erp_p1_java", "-e", "ERP_SQLSERVER_PASSWORD",
            "-e", "ERP_SALES_PILOT_JWT_SECRET", "-e", "ERP_SALES_PILOT_JWT_ISSUER",
            "-e", "ERP_SALES_PILOT_JWT_AUDIENCE", "-e", "ERP_SALES_PILOT_ALLOWED_IDENTITIES",
            "--mount", "type=bind,source=$work\app.jar,target=/tmp/ainativeerp.jar,readonly",
            $JavaRuntimeImage, "java", "-jar", "/tmp/ainativeerp.jar"
        )
    }

    $gateName = "erp-p1-gate-" + $runId
    [System.IO.File]::WriteAllText((Join-Path $work "target.txt"), "java")
    "" | Set-Content -LiteralPath (Join-Path $work "gate.jsonl") -Encoding Ascii
    $gateId = New-OwnedContainer @(
        "run", "-d", "--rm", "--name", $gateName, "--network", $net, "--network-alias", "p1-gate",
        "--label", "ai.erp.p1=$runId",
        "-e", "P1_JWT_SECRET", "-e", "P1_JWT_ISSUER", "-e", "P1_JWT_AUDIENCE", "-e", "P1_ALLOWED_IDENTITIES",
        "--mount", "type=bind,source=$work,target=/work",
        $PythonImage, "python", "/work/p1_probe.py", "gate", "80", "/work/target.txt",
        "http://p1-java:8080", "http://p0-api:80", "/work/gate.jsonl"
    )
    $published = & docker port $gateId
    if ($published) { throw "test entry published a host port" }
    $hs384Before = Test-Entry "hs384" 401 "denied" ""
    Add-Summary ("rollback_hs384_before=" + $(if ($hs384Before) { "401_not_forwarded" } else { "FAIL" }))
    $beforeOk = (Test-Entry "approved-a" 200 "forwarded" "java") -and (Test-Entry "stranger" 403 "denied" "") -and (Test-Entry "anonymous" 401 "denied" "") -and $hs384Before
    if (-not $beforeOk) { $script:exitCode = 1; Add-Summary "rollback_before=FAIL" } else { Add-Summary "rollback_before=approved200_boundary_held" }
    $watch = [Diagnostics.Stopwatch]::StartNew()
    [System.IO.File]::WriteAllText((Join-Path $work "target.txt"), "dotnet")
    $afterApproved = $false
    foreach ($n in 1..10) {
        if (Test-Entry "approved-a" 200 "forwarded" "dotnet") { $afterApproved = $true; break }
        Start-Sleep -Seconds 1
    }
    $watch.Stop()
    $hs384After = Test-Entry "hs384" 401 "denied" ""
    Add-Summary ("rollback_hs384_after=" + $(if ($hs384After) { "401_not_forwarded" } else { "FAIL" }))
    $afterBoundary = (Test-Entry "stranger" 403 "denied" "") -and (Test-Entry "anonymous" 401 "denied" "") -and $hs384After
    $rolled = $afterApproved -and $afterBoundary -and ($watch.ElapsedMilliseconds -le 300000)
    Add-Summary ("rollback_ms=" + $watch.ElapsedMilliseconds + " approved200=" + $afterApproved + " boundary=" + $afterBoundary + " ok=" + $rolled)
    if (-not $rolled) { $script:exitCode = 1 }
    Invoke-Probe "gate-negatives" "http://p1-gate" | Out-Null
    if ($ProbeExit -ne 0) { $script:exitCode = 1; Add-Summary "gate_negatives=FAIL" } else { Add-Summary "gate_negatives=PASS" }
    $audit = Get-ProbeObject (Invoke-Probe "gate-audit" "/work/gate.jsonl")
    Add-Summary ("gate_forwards=" + $audit.forwarded + " unexpected=" + $audit.unexpectedForwards + " targets=" + ($audit.targets -join ",") + " ok=" + $audit.ok)
    if (-not $audit.ok) { $script:exitCode = 1 }

    $coldOk = $true
    foreach ($round in 1..2) {
        if ($script:apiId) { & docker stop --time 3 $script:apiId | Out-Null }
        Invoke-Sql "USE ErpP1Synthetic; REVOKE INSERT, UPDATE, DELETE FROM erp_p0_app; ALTER ROLE db_owner ADD MEMBER erp_p0_app;" | Out-Null
        $script:apiId = Start-BaselineApi ("erp-p1-api-" + $runId + "-c" + $round)
        $boot = Wait-Anonymous "http://p0-api/api/SalesDashboard/latest"
        if (-not $boot.Ready) { $coldOk = $false; Add-Summary ("cold_dotnet_round=" + $round + " ready=FAIL"); continue }
        Invoke-Sql "USE ErpP1Synthetic; ALTER ROLE db_owner DROP MEMBER erp_p0_app; DENY INSERT, UPDATE, DELETE TO erp_p0_app; GRANT SELECT ON dbo.SalesDashboards TO erp_p0_app;" | Out-Null
        $perm = Get-SqlPerms "erp_p0_app"
        Reset-PopulatedFixture
        $before = Get-Fingerprint
        Start-Audit "ErpP0Baseline"
        $query = Get-ProbeObject (Invoke-Probe "once" "http://p0-api/api/SalesDashboard/latest" "approved-a")
        $after = Get-Fingerprint
        $coldAudit = Get-Audit
        $roundOk = ($perm -eq "sql_perms=1,0,0,0,0,0") -and ($before -eq $after) -and $query -and ($query.status -eq 200) -and ($coldAudit -match "sales_select=[1-9][0-9]*,dml_ddl=0$")
        if (-not $roundOk) { $coldOk = $false }
        $queryMs = "none"
        if ($query -and $null -ne $query.elapsedMs) { $queryMs = $query.elapsedMs }
        Add-Summary ("cold_dotnet_round=" + $round + " processMs=" + $boot.Ms + " queryMs=" + $queryMs + " audit=" + $coldAudit + " ok=" + $roundOk)
    }
    foreach ($round in 1..2) {
        if ($script:javaId) { & docker stop --time 3 $script:javaId | Out-Null }
        $script:javaId = Start-PilotJava ("erp-p1-java-" + $runId + "-c" + $round)
        $boot = Wait-Anonymous "http://p1-java:8080/api/SalesDashboard/latest"
        if (-not $boot.Ready) { $coldOk = $false; Add-Summary ("cold_java_round=" + $round + " ready=FAIL"); continue }
        $perm = Get-SqlPerms "erp_p1_java"
        Reset-PopulatedFixture
        $before = Get-Fingerprint
        Start-Audit "ErpP1Java"
        $query = Get-ProbeObject (Invoke-Probe "once" "http://p1-java:8080/api/SalesDashboard/latest" "approved-a")
        $after = Get-Fingerprint
        $coldAudit = Get-Audit
        $roundOk = ($perm -eq "sql_perms=1,0,0,0,0,0") -and ($before -eq $after) -and $query -and ($query.status -eq 200) -and ($coldAudit -match "sales_select=[1-9][0-9]*,dml_ddl=0$")
        if (-not $roundOk) { $coldOk = $false }
        $queryMs = "none"
        if ($query -and $null -ne $query.elapsedMs) { $queryMs = $query.elapsedMs }
        Add-Summary ("cold_java_round=" + $round + " processMs=" + $boot.Ms + " queryMs=" + $queryMs + " audit=" + $coldAudit + " ok=" + $roundOk)
    }
    if ($coldOk) { Add-Summary "perf_cold_paired=PASS" } else { $script:exitCode = 1; Add-Summary "perf_cold_paired=FAIL" }
    Add-Summary "G1=UNVERIFIED"
    Add-Summary ("result=" + $(if ($exitCode -eq 0) { "MEASURED_CHECKS_PASS" } else { "MEASURED_CHECKS_FAIL" }))
}
catch {
    $exitCode = 2
    Add-Summary ("blocked=" + $_.Exception.Message)
    Add-Summary "G1=UNVERIFIED"
}
finally {
    for ($i = $owned.Count - 1; $i -ge 0; $i--) {
        & docker stop --time 3 $owned[$i] 2>$null | Out-Null
    }
    if ($networkId) { & docker network rm $networkId 2>$null | Out-Null }
    Remove-Item Env:MSSQL_SA_PASSWORD, Env:P1_JWT_SECRET, Env:P1_JWT_ISSUER, Env:P1_JWT_AUDIENCE, Env:P1_ALLOWED_IDENTITIES, Env:ERP_SALES_PILOT_JWT_SECRET, Env:ERP_SALES_PILOT_JWT_ISSUER, Env:ERP_SALES_PILOT_JWT_AUDIENCE, Env:ERP_SALES_PILOT_ALLOWED_IDENTITIES, Env:ERP_SQLSERVER_PASSWORD, Env:ERP_SQLSERVER_URL, Env:Jwt__SecretKey, Env:ConnectionStrings__DefaultConnection -ErrorAction SilentlyContinue
    Add-Summary "cleanup_attempted"
    if ($work -and (Test-Path -LiteralPath $work)) {
        $summary | Set-Content -LiteralPath (Join-Path $work "summary.txt") -Encoding Ascii
    }
}
exit $exitCode
