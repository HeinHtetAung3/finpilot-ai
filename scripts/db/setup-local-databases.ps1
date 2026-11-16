<#
.SYNOPSIS
  One-time creation of the FinPilot role and databases on the local Windows PostgreSQL.

.DESCRIPTION
  Reads DB_PASSWORD (and DB_HOST / DB_PORT) from the git-ignored .env file in the repository root,
  passes the password to psql only through a process environment variable, and runs
  setup-local-databases.sql as the PostgreSQL administrator role.

  psql will prompt for the ADMINISTRATOR password (e.g. of `postgres`). Type it into this terminal
  only — never paste it into chat or into a file.

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\db\setup-local-databases.ps1
  powershell -ExecutionPolicy Bypass -File scripts\db\setup-local-databases.ps1 -AdminUser postgres -PsqlPath "C:\Program Files\PostgreSQL\18\bin\psql.exe"
#>
param(
    [string]$AdminUser = 'postgres',
    [string]$PsqlPath = 'C:\Program Files\PostgreSQL\18\bin\psql.exe'
)

$ErrorActionPreference = 'Stop'
$repoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..')
$envFile = Join-Path $repoRoot '.env'

if (-not (Test-Path $envFile)) { throw ".env not found at $envFile. Copy .env.example to .env and set DB_PASSWORD first." }
if (-not (Test-Path $PsqlPath)) { throw "psql not found at $PsqlPath. Pass -PsqlPath with the correct location." }

# Minimal .env parser: KEY=VALUE lines, ignoring blanks and comments.
$settings = @{}
foreach ($line in Get-Content $envFile) {
    if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') { $settings[$Matches[1]] = $Matches[2].Trim() }
}

$password = $settings['DB_PASSWORD']
if ([string]::IsNullOrWhiteSpace($password) -or $password -eq 'replace_me_locally' -or $password.Length -lt 12) {
    throw 'DB_PASSWORD in .env must be set to a real value of at least 12 characters.'
}
$dbHost = if ($settings['DB_HOST']) { $settings['DB_HOST'] } else { 'localhost' }
$dbPort = if ($settings['DB_PORT']) { $settings['DB_PORT'] } else { '5432' }

if ($dbHost -notin @('localhost', '127.0.0.1', '::1')) { throw "Refusing to run against non-local host '$dbHost'." }

Write-Host "Running FinPilot DB setup on ${dbHost}:${dbPort} as '$AdminUser'."
Write-Host "psql will prompt for the '$AdminUser' password. The app password is passed via environment and is not displayed."

$env:FINPILOT_DB_PASSWORD = $password
try {
    & $PsqlPath -h $dbHost -p $dbPort -U $AdminUser -d postgres -v ON_ERROR_STOP=1 -f (Join-Path $PSScriptRoot 'setup-local-databases.sql')
    if ($LASTEXITCODE -ne 0) { throw "psql exited with code $LASTEXITCODE" }
}
finally {
    Remove-Item Env:FINPILOT_DB_PASSWORD -ErrorAction SilentlyContinue
}
