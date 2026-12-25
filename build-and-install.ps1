# Build and install YanHH3D TV onto TCL Android TV / Google TV over Wi-Fi.
# Usage:
#   .\build-and-install.ps1                  # Build release APK only if TV is offline, or install to 192.168.1.12
#   .\build-and-install.ps1 -TvHost 192.168.1.12
#   .\build-and-install.ps1 -BuildOnly

param(
    [string]$TvHost = $(if ($env:TV_HOST) { $env:TV_HOST } else { '192.168.1.12' }),
    [switch]$BuildOnly,
    [switch]$UseTvPy
)

$ErrorActionPreference = 'Stop'
$OutputEncoding = New-Object System.Text.UTF8Encoding $false
Set-Location $PSScriptRoot

# Locate JDK 17
if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $fallbackJdk = 'D:\Projects_Backup\android-tv\jdk-17'
    if (Test-Path "$fallbackJdk\bin\java.exe") {
        $env:JAVA_HOME = $fallbackJdk
    } else {
        throw 'JAVA_HOME not found. Install JDK 17 or point JAVA_HOME to D:\Projects_Backup\android-tv\jdk-17.'
    }
}

# Locate Android SDK
$fallbackSdk = 'D:\Projects_Backup\android-tv\android-sdk'
$sdk = if ($env:ANDROID_HOME -and (Test-Path $env:ANDROID_HOME)) { $env:ANDROID_HOME } elseif (Test-Path $fallbackSdk) { $fallbackSdk } else { "$env:LOCALAPPDATA\Android\Sdk" }
if (-not (Test-Path $sdk)) {
    throw "Android SDK not found at $sdk"
}
if (-not (Test-Path 'local.properties')) {
    "sdk.dir=$($sdk -replace '\\', '\\')" | Out-File -Encoding ascii 'local.properties'
}

Write-Host 'Running unit tests...'
.\gradlew.bat testDebugUnitTest --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Unit tests failed.' }

Write-Host 'Building release APK...'
.\gradlew.bat assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Release build failed.' }

$apk = Join-Path $PSScriptRoot 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $apk)) { throw "APK not found: $apk" }
$sizeKb = [Math]::Round((Get-Item $apk).Length / 1KB, 1)
Write-Host "Built APK: $apk ($sizeKb KB)"

if ($BuildOnly) {
    exit 0
}

$adb = (Get-Command adb -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty Source)
if (-not $adb -and (Test-Path "$sdk\platform-tools\adb.exe")) {
    $adb = "$sdk\platform-tools\adb.exe"
}
if (-not $adb -and (Test-Path 'C:\Users\Phong\.local\platform-tools\adb.exe')) {
    $adb = 'C:\Users\Phong\.local\platform-tools\adb.exe'
}

$tvPy = 'D:\Projects_Backup\android-tv\tools\tv.py'
$b64Push = 'D:\Projects_Backup\android-tv\tools\b64push.py'
$venvPy = 'D:\Projects_Backup\android-tv\tools\venv\Scripts\python.exe'

if ($UseTvPy -or -not $adb) {
    if (-not (Test-Path $venvPy) -or -not (Test-Path $tvPy)) {
        throw 'Neither adb nor android-tv tools/tv.py is available.'
    }
    $env:TV_HOST = $TvHost
    Write-Host "Installing via tv.py to $TvHost..."
    & $venvPy -I $b64Push $apk /data/local/tmp/yanhh3dtv.apk
    if ($LASTEXITCODE -ne 0) { throw 'b64push failed.' }
    $out = & $venvPy -I $tvPy 'chmod 644 /data/local/tmp/yanhh3dtv.apk; pm install -r /data/local/tmp/yanhh3dtv.apk; rm -f /data/local/tmp/yanhh3dtv.apk'
    Write-Host $out
    if ("$out" -notmatch 'Success') { throw 'pm install failed.' }
    & $venvPy -I $tvPy 'am start -W -n com.yanhh3d.tv/.ui.MainActivity'
} else {
    Write-Host "Connecting ADB to ${TvHost}:5555..."
    & $adb connect "${TvHost}:5555"
    & $adb -s "${TvHost}:5555" install -r $apk
    if ($LASTEXITCODE -ne 0) { throw 'adb install failed. Make sure TV is on and USB debugging is enabled.' }
    & $adb -s "${TvHost}:5555" shell am start -W -n com.yanhh3d.tv/.ui.MainActivity
}

Write-Host 'YanHH3D TV installed and launched!'
