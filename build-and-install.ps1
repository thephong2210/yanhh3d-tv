# Build and install YanHH3D TV onto Android TV / Google TV over ADB Wi-Fi.
# Usage:
#   .\build-and-install.ps1 -BuildOnly
#   .\build-and-install.ps1 -TvHost <TV_IP>
#   $env:TV_HOST = '<TV_IP>'; .\build-and-install.ps1

param(
    [string]$TvHost = $env:TV_HOST,
    [switch]$BuildOnly
)

$ErrorActionPreference = 'Stop'
$OutputEncoding = New-Object System.Text.UTF8Encoding $false
Set-Location $PSScriptRoot

# Locate JDK 17
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if ($javaCmd) {
        $env:JAVA_HOME = Split-Path (Split-Path $javaCmd.Source -Parent) -Parent
    } else {
        throw 'JAVA_HOME not found. Install JDK 17 and set JAVA_HOME before running this script.'
    }
}

# Locate Android SDK
$sdk = $env:ANDROID_HOME
if (-not $sdk -or -not (Test-Path $sdk)) {
    $sdk = $env:ANDROID_SDK_ROOT
}
if (-not $sdk -or -not (Test-Path $sdk)) {
    $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
}
if (-not (Test-Path $sdk) -and -not (Test-Path 'local.properties')) {
    throw 'Android SDK not found. Set ANDROID_HOME or configure sdk.dir in local.properties.'
}
if (-not (Test-Path 'local.properties') -and (Test-Path $sdk)) {
    "sdk.dir=$($sdk -replace '\\', '\\')" | Out-File -Encoding ascii 'local.properties'
}

Write-Host 'Running unit tests, lint, and release build...'
.\gradlew.bat testDebugUnitTest lintDebug assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Gradle verification failed.' }

$apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $apk)) { throw "APK not found: $apk" }
$sizeKb = [Math]::Round((Get-Item $apk).Length / 1KB, 1)
Write-Host "Built APK: $apk ($sizeKb KB)"

if ($BuildOnly) {
    exit 0
}

if (-not $TvHost) {
    throw 'Missing TV IP address. Pass -TvHost <TV_IP> or set $env:TV_HOST (or use -BuildOnly).'
}

$adb = (Get-Command adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source)
if (-not $adb -and $sdk -and (Test-Path "$sdk\platform-tools\adb.exe")) {
    $adb = "$sdk\platform-tools\adb.exe"
}
if (-not $adb) {
    throw 'adb executable not found. Add Android platform-tools to PATH or set ANDROID_HOME.'
}

Write-Host "Connecting ADB to ${TvHost}:5555..."
& $adb connect "${TvHost}:5555"
& $adb -s "${TvHost}:5555" install -r $apk
if ($LASTEXITCODE -ne 0) { throw 'adb install failed. Make sure TV is on and USB/Network debugging is enabled.' }
& $adb -s "${TvHost}:5555" shell am start -W -n com.yanhh3d.tv/.ui.MainActivity

Write-Host 'YanHH3D TV installed and launched!'
