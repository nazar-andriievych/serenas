# Builds a signed release APK (D92). Run it yourself in your own terminal:
#   powershell -ExecutionPolicy Bypass -File android\release.ps1
# The password is read without echo and lives only in this process's
# environment for the duration of the build.
#
# -Migration (D99, once): also builds the debuggable "migration" APK with the same key,
# used only to move the author's data into the release package. Never publish it.

param([switch]$Migration)

$ErrorActionPreference = 'Stop'
$keystore = Join-Path $env:USERPROFILE '.serenas-signing\serenas-release.p12'
if (-not (Test-Path $keystore)) {
    Write-Host "No key at $keystore. Restore it from your password manager or run create-release-key.ps1."
    exit 1
}

$secure = Read-Host 'Key password' -AsSecureString
$bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
try {
    $env:SERENAS_KEYSTORE = $keystore
    $env:SERENAS_KEY_PASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr)
    $env:JAVA_HOME = 'D:\Program Files\JetBrains\Android Studio\jbr'
    Push-Location $PSScriptRoot
    try {
        $tasks = @(':core:test', ':app:assembleRelease')
        if ($Migration) { $tasks += ':app:assembleMigration' }
        & .\gradlew.bat --no-daemon @tasks
        $code = $LASTEXITCODE
    } finally {
        Pop-Location
    }
} finally {
    Remove-Item Env:SERENAS_KEY_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:SERENAS_KEYSTORE -ErrorAction SilentlyContinue
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr)
}
if ($code -ne 0) { exit $code }

$apk = Get-ChildItem (Join-Path $PSScriptRoot 'app\build\outputs\apk\release\*.apk') | Select-Object -First 1
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk\build-tools'
$apksigner = Get-ChildItem $sdk -Directory | Sort-Object Name | Select-Object -Last 1 |
    ForEach-Object { Join-Path $_.FullName 'apksigner.bat' }
& $apksigner verify --print-certs $apk.FullName | Select-String 'DN|SHA-256'
Write-Host "Signed APK: $($apk.FullName)"
if ($Migration) {
    $migrationApk = Get-ChildItem (Join-Path $PSScriptRoot 'app\build\outputs\apk\migration\*.apk') | Select-Object -First 1
    Write-Host "Migration APK (do not publish): $($migrationApk.FullName)"
}
