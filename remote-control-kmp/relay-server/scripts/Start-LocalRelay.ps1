#requires -Version 7.4
<#
.SYNOPSIS
    Runs an in-memory Aegis relay for local development on this PC only.
.DESCRIPTION
    Build with :relay-server:relay-main:installDist first. The listener is
    restricted to 127.0.0.1, has no persistent store and never starts at boot.
    Stop the returned process with Stop-Process -InputObject $relay.
#>
[CmdletBinding()]
param([ValidateRange(1024,65535)][int]$Port = 18080)

$ErrorActionPreference = 'Stop'
$lib = Join-Path $PSScriptRoot '../relay-main/build/install/relay-main/lib'
if (!(Test-Path -LiteralPath $lib -PathType Container)) {
    throw 'Run gradlew :relay-server:relay-main:installDist before starting the local relay.'
}
$java = (Get-Command java.exe -CommandType Application | Select-Object -First 1).Source
$origin = "http://127.0.0.1:$Port"
$settings = @{
    PORT = "$Port"
    AEGIS_RELAY_DEVELOPMENT_MODE = 'true'
    AEGIS_RELAY_LOOPBACK_ONLY = 'true'
    AEGIS_RELAY_ORIGIN = $origin
    AEGIS_RELAY_TOKEN_HMAC_SECRET = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
}
foreach ($variable in Get-ChildItem Env:AEGIS_*) {
    if (!$settings.ContainsKey($variable.Name)) { $settings[$variable.Name] = $null }
}
if (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue) {
    throw "Port $Port is already in use."
}
$process = Start-Process -FilePath $java -WindowStyle Hidden -PassThru -Environment $settings `
    -WorkingDirectory $lib -ArgumentList '-Xmx192m', '-cp', '*', 'dev.aegis.remote.relay.MainKt'
try {
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        if ($process.HasExited) { throw "Local relay exited ($($process.ExitCode)). Check that Java 21 is installed." }
        try {
            $response = Invoke-WebRequest "$origin/ready" -NoProxy -MaximumRedirection 0 -TimeoutSec 1
        } catch {
            Start-Sleep -Milliseconds 350
            continue
        }
        $listeners = @(Get-NetTCPConnection -LocalPort $Port -State Listen -OwningProcess $process.Id)
        if ($listeners.Count -ne 1 -or $listeners[0].LocalAddress -ne '127.0.0.1') {
            throw 'Expected a single loopback listener.'
        }
        if ($response.StatusCode -eq 200) {
            Write-Verbose "Local relay ready on $origin"
            return $process
        }
    }
    throw 'Local relay did not become ready.'
} catch {
    if (!$process.HasExited) { Stop-Process -InputObject $process }
    throw
}
