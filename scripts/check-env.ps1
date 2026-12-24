$ErrorActionPreference = 'Stop'

Write-Host 'Tomato Live environment check'
Write-Host '------------------------------'

$envFile = Join-Path (Get-Location) '.env'
$dbUrl = $null
if (Test-Path $envFile) {
    $dbUrlLine = Get-Content $envFile | Where-Object { $_ -match '^DB_URL=' } | Select-Object -First 1
    if ($dbUrlLine) {
        $dbUrl = $dbUrlLine.Substring('DB_URL='.Length)
    }
}

if ($dbUrl) {
    Write-Host ("DB_URL: {0}" -f $dbUrl)
    if ($dbUrl -match '^jdbc:mysql://(?<host>[^:/]+):(?<port>\d+)/') {
        $dbHost = $matches.host
        $dbPort = [int]$matches.port
        try {
            $dbTest = Test-NetConnection -ComputerName $dbHost -Port $dbPort -WarningAction SilentlyContinue
            if ($dbTest.TcpTestSucceeded) {
                Write-Host ("MySQL TCP: reachable at {0}:{1}" -f $dbHost, $dbPort)
            } else {
                Write-Host ("MySQL TCP: NOT reachable at {0}:{1}" -f $dbHost, $dbPort)
            }
        } catch {
            Write-Host ("MySQL TCP: check failed for {0}:{1}" -f $dbHost, $dbPort)
        }
    } else {
        Write-Host 'MySQL TCP: skipped (DB_URL format not recognized)'
    }
} else {
    Write-Host 'DB_URL: not found in .env'
}

$javaOk = $false
try {
    $javaVersionLine = & java -version 2>&1 | Select-Object -First 1
    Write-Host ("Java: {0}" -f $javaVersionLine)
    if ($javaVersionLine -match '"(?<major>\d+)') {
        $major = [int]$matches.major
        $javaOk = $major -ge 21
    }
} catch {
    Write-Host 'Java: not found in PATH'
}

$mvnwPath = Join-Path (Get-Location) 'mvnw.cmd'
if (Test-Path $mvnwPath) {
    Write-Host 'Maven Wrapper: found'
} else {
    Write-Host 'Maven Wrapper: missing'
}

$dockerOk = $false
try {
    $dockerVersion = & docker version --format '{{.Server.Version}}' 2>$null
    if ($LASTEXITCODE -eq 0 -and $dockerVersion) {
        $dockerOk = $true
        Write-Host ("Docker Server: {0}" -f $dockerVersion)
    } else {
        Write-Host 'Docker Server: unavailable'
    }
} catch {
    Write-Host 'Docker Server: unavailable'
}

Write-Host ''
if (-not $javaOk) {
    Write-Host 'ERROR: JDK 21+ is required. Set JAVA_HOME to JDK 21.'
    exit 1
}

if (-not $dockerOk) {
    Write-Host 'WARN: Docker is unavailable, so Testcontainers integration tests may be skipped.'
}

Write-Host 'Environment check passed for local development.'
