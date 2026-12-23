[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$openSshRoot = Join-Path $PSScriptRoot '..\..\packaging\windows\openssh'
$installScript = Join-Path $openSshRoot 'install-aegis-openssh.ps1'
$inspectScript = Join-Path $openSshRoot 'inspect-aegis-openssh.ps1'
$uninstallScript = Join-Path $openSshRoot 'uninstall-aegis-openssh.ps1'

foreach ($path in @($installScript, $inspectScript, $uninstallScript)) {
    $source = Get-Content -LiteralPath $path -Raw
    if ($source -match '(?im)\bSet-NetAdapter(PowerManagement|AdvancedProperty)\b') {
        throw "TST-7201: WOL observation script invokes a power-management setter: $path"
    }
}

$tokens = $null
$parseErrors = $null
$ast = [System.Management.Automation.Language.Parser]::ParseFile($inspectScript, [ref]$tokens, [ref]$parseErrors)
if ($parseErrors.Count -gt 0) {
    throw "TST-7202: inspector could not be parsed: $($parseErrors[0].Message)"
}

$requiredFunctions = @('Get-Ipv4BroadcastAddress', 'Get-WakeOnLanConfigs')
$functionSource = foreach ($name in $requiredFunctions) {
    $function = $ast.FindAll(
        {
            param($node)
            $node -is [System.Management.Automation.Language.FunctionDefinitionAst] -and $node.Name -eq $name
        },
        $true
    ) | Select-Object -First 1
    if (-not $function) { throw "TST-7203: inspector does not define $name." }
    $function.Extent.Text
}
. ([scriptblock]::Create(($functionSource -join [Environment]::NewLine)))

$script:wolFixture = $null
function Get-NetAdapter {
    [CmdletBinding()]
    param([switch]$Physical)
    return @($script:wolFixture.adapter)
}

function Get-NetIPAddress {
    [CmdletBinding()]
    param([int]$InterfaceIndex, [string]$AddressFamily)
    if ($script:wolFixture.hasIp) {
        return [pscustomobject]@{ IPAddress = '192.168.40.23'; PrefixLength = 24 }
    }
    return @()
}

function Get-NetAdapterPowerManagement {
    [CmdletBinding()]
    param([string]$Name)
    if ($script:wolFixture.queryFails) { throw 'simulated power query failure' }
    return [pscustomobject]@{ WakeOnMagicPacket = $script:wolFixture.wakeState }
}

function Get-NetAdapterAdvancedProperty {
    [CmdletBinding()]
    param([string]$Name, [switch]$AllProperties, [string]$RegistryKeyword)
    if (-not $AllProperties -or $RegistryKeyword -ne '*WakeOnMagicPacket') { throw 'invalid lookup' }
    return @(
        [pscustomobject]@{ Name = 'Other'; RegistryKeyword = '*WakeOnMagicPacket'; RegistryValue = @('1') }
        [pscustomobject]@{ Name = $Name; RegistryKeyword = 'DisableWakeOnMagic'; RegistryValue = @('0') }
        [pscustomobject]@{ Name = $Name; RegistryKeyword = '*WakeOnMagicPacket'; RegistryValue = @($script:wolFixture.driverValue) }
    )
}

function Get-ObservedWolConfig([string]$WakeState, [switch]$QueryFails, [switch]$WithoutIp, [string]$DriverValue) {
    $script:wolFixture = [pscustomobject]@{
        adapter = [pscustomobject]@{
            Name = 'Ethernet Test'
            InterfaceIndex = 7
            InterfaceGuid = '11111111-2222-3333-4444-555555555555'
            MacAddress = '00-11-22-33-44-55'
            Status = 'Down'
        }
        wakeState = $WakeState
        driverValue = $DriverValue
        queryFails = $QueryFails.IsPresent
        hasIp = -not $WithoutIp.IsPresent
    }
    return @(Get-WakeOnLanConfigs)[0]
}

$enabled = Get-ObservedWolConfig 'Enabled'
if ($enabled.capability -ne 'Supported' -or $enabled.capabilityReason -ne $null) {
    throw 'TST-7204: Enabled adapter was not reported as supported.'
}
if ($enabled.macAddress.value -ne '00:11:22:33:44:55' -or
    $enabled.ipAddress -ne '192.168.40.23' -or
    $enabled.prefixLength -ne 24 -or
    $enabled.broadcastAddress -ne '192.168.40.255' -or
    $enabled.adapterStatus -ne 'Down') {
    throw 'TST-7205: observed adapter metadata is incomplete or incorrect.'
}

$disabled = Get-ObservedWolConfig 'Disabled'
if ($disabled.capability -eq 'Supported' -or
    $disabled.capability -ne 'Unknown' -or
    $disabled.capabilityReason -notmatch 'WOL-7204 MAGIC_PACKET_WAKE_DISABLED') {
    throw 'TST-7206: Disabled adapter was not reported as unavailable or unconfigured.'
}

$unsupported = Get-ObservedWolConfig 'Unsupported'
if ($unsupported.capability -ne 'Unsupported' -or
    $unsupported.capabilityReason -notmatch 'WOL-7201 ADAPTER_NOT_WAKE_CAPABLE') {
    throw 'TST-7207: Unsupported adapter was not reported as unsupported.'
}

$queryFailed = Get-ObservedWolConfig 'Enabled' -QueryFails -WithoutIp
if ($queryFailed.capability -ne 'Unknown' -or
    $queryFailed.capabilityReason -notmatch 'WOL-7203 CAPABILITY_QUERY_UNAVAILABLE' -or
    $queryFailed.capabilityReason -notmatch 'WOL-7205 DIRECTED_BROADCAST_UNAVAILABLE') {
    throw 'TST-7208: failed WOL query was not reported as unknown with diagnostics.'
}

$driverEnabled = Get-ObservedWolConfig 'Unknown' -QueryFails -DriverValue '1'
$driverDisabled = Get-ObservedWolConfig 'Unknown' -QueryFails -DriverValue '0'
$driverInvalid = Get-ObservedWolConfig 'Unknown' -QueryFails -DriverValue '10'
if ($driverEnabled.capability -ne 'Supported' -or $driverDisabled.capabilityReason -notmatch 'WOL-7204' -or
    $driverInvalid.capabilityReason -notmatch 'WOL-7203') {
    throw 'TST-7209: the standardized Magic Packet fallback was not classified correctly.'
}

if ((Get-ObservedWolConfig 'Disabled' -DriverValue '1').capability -ne 'Unknown' -or
    (Get-ObservedWolConfig 'Unsupported' -DriverValue '1').capability -ne 'Unsupported') {
    throw 'TST-7210: a driver setting overrode an explicit negative power-management result.'
}

Write-Host 'WOL observation tests passed for primary queries and the read-only driver fallback.' -ForegroundColor Green
