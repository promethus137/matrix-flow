# Creates Matrix Flow's release signing key (once) and keystore.properties for the build.
# Run from this folder:  powershell -ExecutionPolicy Bypass -File .\make-release-key.ps1
# Keep matrix-flow-release.jks and your password safe: every update must be signed with this key.
# Both files are git-ignored.
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$keytool = "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"
if (-not (Test-Path $keytool)) { throw "keytool not found at $keytool" }
if (Test-Path "matrix-flow-release.jks") { throw "matrix-flow-release.jks already exists; not overwriting it." }

function Read-Plain([string]$prompt) {
    $s = Read-Host $prompt -AsSecureString
    [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))
}

$pw = Read-Plain "Choose a password for the release key (at least 6 characters)"
$again = Read-Plain "Type it again"
if ($pw -ne $again) { throw "The passwords don't match. Run the script again." }
if ($pw.Length -lt 6) { throw "The password must be at least 6 characters." }

& $keytool -genkeypair -keystore matrix-flow-release.jks -alias matrixflow -keyalg RSA -keysize 2048 `
    -validity 10000 -storepass $pw -keypass $pw -dname "CN=Matrix Flow" | Out-Null
if ($LASTEXITCODE -ne 0) { throw "keytool failed." }

@"
storeFile=matrix-flow-release.jks
storePassword=$pw
keyAlias=matrixflow
keyPassword=$pw
"@ | Set-Content -Encoding ascii keystore.properties

Write-Host ""
Write-Host "Done: matrix-flow-release.jks and keystore.properties created. Back up the .jks file and your password."
