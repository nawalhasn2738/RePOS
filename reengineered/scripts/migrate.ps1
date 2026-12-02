$ErrorActionPreference = "Stop"

$migrationDir = Join-Path $PSScriptRoot "..\src\main\resources\db\migration"
$migrationDir = [System.IO.Path]::GetFullPath($migrationDir)

if (-not $env:REPOS_DB_URL) {
    throw "REPOS_DB_URL environment variable is missing."
}
if (-not $env:REPOS_DB_USER) {
    throw "REPOS_DB_USER environment variable is missing."
}
if (-not $env:REPOS_DB_PASSWORD) {
    throw "REPOS_DB_PASSWORD environment variable is missing."
}

$urlMatch = [regex]::Match(
    $env:REPOS_DB_URL,
    '^jdbc:postgresql://(?<host>\[[^\]]+\]|[^/:?]+)(?::(?<port>\d+))?/(?<database>[^?]+)'
)

if (-not $urlMatch.Success) {
    throw "Unsupported PostgreSQL JDBC URL format."
}

$dbHost = $urlMatch.Groups["host"].Value.Trim("[", "]")
$dbPort = if ($urlMatch.Groups["port"].Success) {
    $urlMatch.Groups["port"].Value
} else {
    "5432"
}
$dbName = [System.Uri]::UnescapeDataString(
    $urlMatch.Groups["database"].Value
)

$psqlCommand = Get-Command "psql.exe" -ErrorAction SilentlyContinue

if ($psqlCommand) {
    $psql = $psqlCommand.Source
} else {
    $psql = Join-Path $env:ProgramFiles "PostgreSQL\19\bin\psql.exe"
}

if (-not (Test-Path $psql)) {
    throw "psql.exe was not found. Check the PostgreSQL installation path."
}

if (-not (Test-Path $migrationDir)) {
    throw "Migration directory not found: $migrationDir"
}

$files = @(Get-ChildItem $migrationDir -Filter "V*.sql" -File)
$migrations = @()

foreach ($file in $files) {
    if ($file.BaseName -notmatch '^V(?<number>\d+)__(?<description>[A-Za-z0-9_]+)$') {
        throw "Invalid migration filename: $($file.Name)"
    }

    $migrations += [PSCustomObject]@{
        VersionNumber = [int]$Matches["number"]
        Version       = "V$($Matches["number"])"
        Description   = $Matches["description"]
        File          = $file
        Checksum      = (Get-FileHash $file.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    }
}

$migrations = @($migrations | Sort-Object VersionNumber)

if ($migrations.Count -eq 0) {
    throw "No valid migration files found."
}

$previousPassword = $env:PGPASSWORD
$env:PGPASSWORD = $env:REPOS_DB_PASSWORD

try {
    & $psql -X -v ON_ERROR_STOP=1 -h $dbHost -p $dbPort -U $env:REPOS_DB_USER -d $dbName -c @"
CREATE TABLE IF NOT EXISTS schema_migrations (
    version VARCHAR(32) PRIMARY KEY,
    description TEXT NOT NULL,
    checksum CHAR(64) NOT NULL,
    applied_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
"@
    if ($LASTEXITCODE -ne 0) { throw 'Could not initialise schema_migrations. Check database connectivity and permissions.' }
    Write-Host "`n========== DATABASE CONNECTION ==========" -ForegroundColor Cyan
    Write-Host "Host: $dbHost"
    Write-Host "Port: $dbPort"
    Write-Host "Database: $dbName"

    $query = "SELECT version || '|' || description || '|' || btrim(checksum) FROM schema_migrations ORDER BY version;"

    $queryOutput = @(
        & $psql -X -A -t -F "|" -v ON_ERROR_STOP=1 `
            -h $dbHost -p $dbPort `
            -U $env:REPOS_DB_USER `
            -d $dbName `
            -c $query 2>&1
    )

    if ($LASTEXITCODE -ne 0) {
        throw "Could not read schema_migrations: $($queryOutput -join ' ')"
    }

    $applied = @{}

    foreach ($line in $queryOutput) {
        $line = "$line".Trim()
        if (-not $line) { continue }

        $parts = $line -split '\|', 3
        if ($parts.Count -ne 3) {
            throw "Unexpected migration history record: $line"
        }

        $applied[$parts[0]] = [PSCustomObject]@{
            Description = $parts[1]
            Checksum = $parts[2].ToLowerInvariant()
        }
    }

    foreach ($version in $applied.Keys) {
        if (-not ($migrations | Where-Object { $_.Version -eq $version })) {
            throw "Database contains migration $version, but its SQL file is missing."
        }
    }

    Write-Host "`n========== CHECKING MIGRATION CHECKSUMS ==========" -ForegroundColor Cyan

    $pending = @()

    foreach ($migration in $migrations) {
        if ($applied.ContainsKey($migration.Version)) {
            $record = $applied[$migration.Version]

            if ($record.Description -ne $migration.Description) {
                throw "Description mismatch for $($migration.Version)."
            }

            if ($record.Checksum -ne $migration.Checksum) {
                throw "CHECKSUM MISMATCH for $($migration.Version)! Migration file was changed after application."
            }

            Write-Host "$($migration.Version): VERIFIED - already applied" -ForegroundColor Green
        } else {
            $pending += $migration
            Write-Host "$($migration.Version): PENDING" -ForegroundColor Yellow
        }
    }

    Write-Host "`n========== APPLYING PENDING MIGRATIONS ==========" -ForegroundColor Cyan

    foreach ($migration in $pending) {
        Write-Host "Applying $($migration.Version) - $($migration.Description)..."

        $sql = Get-Content -LiteralPath $migration.File.FullName -Raw

        # Remove standalone transaction statements so the runner
        # can wrap migration SQL and its history record atomically.
        $sql = [regex]::Replace(
            $sql,
            '(?im)^[ \t]*(BEGIN|COMMIT|END)[ \t]*;[ \t]*(?:--[^\r\n]*)?$',
            ''
        )

        $descriptionSql = $migration.Description.Replace("'", "''")
        $checksumSql = $migration.Checksum

        $transactionSql = @"
BEGIN;

SELECT pg_advisory_xact_lock(726391, $($migration.VersionNumber));

$sql

INSERT INTO schema_migrations (version, description, checksum)
VALUES ('$($migration.Version)', '$descriptionSql', '$checksumSql');

COMMIT;
"@

        $tempSql = Join-Path $env:TEMP (
            "repos-migration-" + [guid]::NewGuid().ToString("N") + ".sql"
        )

        try {
            Set-Content -LiteralPath $tempSql -Value $transactionSql -Encoding UTF8

            $migrationOutput = @(
                & $psql -X -v ON_ERROR_STOP=1 `
                    -h $dbHost -p $dbPort `
                    -U $env:REPOS_DB_USER `
                    -d $dbName `
                    -f $tempSql 2>&1
            )

            if ($LASTEXITCODE -ne 0) {
                throw "Migration $($migration.Version) failed: $($migrationOutput -join ' ')"
            }

            Write-Host "$($migration.Version): APPLIED SUCCESSFULLY" -ForegroundColor Green
        }
        finally {
            if (Test-Path $tempSql) {
                Remove-Item $tempSql -Force
            }
        }
    }

    Write-Host "`n========== MIGRATION SUMMARY ==========" -ForegroundColor Cyan
    Write-Host "Migration files: $($migrations.Count)"
    Write-Host "Already applied and verified: $($migrations.Count - $pending.Count)"
    Write-Host "Newly applied: $($pending.Count)"
    Write-Host "Migration runner: SUCCESS" -ForegroundColor Green
}
finally {
    if ($null -eq $previousPassword) {
        Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue
    } else {
        $env:PGPASSWORD = $previousPassword
    }
}
