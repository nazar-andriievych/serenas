# Creates the release signing key (D92). Run it yourself in your own terminal:
#   powershell -ExecutionPolicy Bypass -File android\create-release-key.ps1
# The script generates a random password, puts it on the clipboard for you to
# save in your password manager, then asks you to paste it back from there.
# The password is never shown on screen or written to disk.

$ErrorActionPreference = 'Stop'
$keytool = 'D:\Program Files\JetBrains\Android Studio\jbr\bin\keytool.exe'
$dir = Join-Path $env:USERPROFILE '.serenas-signing'
$keystore = Join-Path $dir 'serenas-release.p12'

if (Test-Path $keystore) {
    Write-Host "A key already exists: $keystore. Not overwriting it."
    exit 1
}

function ConvertFrom-Secure([Security.SecureString]$s) {
    $b = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($s)
    try { [Runtime.InteropServices.Marshal]::PtrToStringBSTR($b) }
    finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($b) }
}

# 1. Random password: 24 bytes from a cryptographic generator, URL-safe Base64.
$bytes = New-Object byte[] 24
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$password = [Convert]::ToBase64String($bytes).Replace('+', '-').Replace('/', '_')
Set-Clipboard -Value $password

Write-Host 'A new password is on the clipboard.'
Write-Host 'Save it in Google Password Manager now:'
Write-Host '  passwords.google.com -> Add -> site: serenas.app, username: release-key, password: Ctrl+V'
Read-Host 'Press Enter when it is saved'

# 2. Make sure it really is in the password manager: clear the clipboard and
#    ask for it to be copied back from there.
Set-Clipboard -Value ' '
Write-Host ''
Write-Host 'The clipboard is cleared. Copy the password from Google Password Manager'
$check = ConvertFrom-Secure (Read-Host 'and paste it here (right click)' -AsSecureString)
if ($check -ne $password) {
    Write-Host 'The pasted password does not match. Nothing was created; run the script again.'
    exit 1
}
Set-Clipboard -Value ' '

# 3. Create the key. 100 years: Android does not check expiry of installed
#    apps, Google Play only needs validity past 2033.
New-Item -ItemType Directory -Force $dir | Out-Null
$env:SERENAS_NEW_KEY_PASSWORD = $password
try {
    & $keytool -genkeypair -keystore $keystore -storetype PKCS12 -alias serenas `
        -keyalg RSA -keysize 4096 -validity 36525 -dname 'CN=Serenas' `
        -storepass:env SERENAS_NEW_KEY_PASSWORD -keypass:env SERENAS_NEW_KEY_PASSWORD
    $code = $LASTEXITCODE
} finally {
    Remove-Item Env:SERENAS_NEW_KEY_PASSWORD -ErrorAction SilentlyContinue
}
if ($code -ne 0) { exit $code }

Write-Host ''
Write-Host "Key created: $keystore"
Write-Host 'Now keep a copy of this file outside the computer (Google Drive and a USB stick).'
Write-Host 'The file is useless without the password, and the password without the file.'
Start-Process explorer.exe $dir
