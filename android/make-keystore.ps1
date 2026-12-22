# One-time: creates the release signing key for Plank for Android.
# The key lives outside the repo in %LOCALAPPDATA%\Plank-signing; its password is random and
# stored only DPAPI-encrypted (readable by this Windows user only). Back up that folder:
# without it, future versions can't be installed as updates over this one.
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Security
$dir = Join-Path $env:LOCALAPPDATA 'Plank-signing'
$ks = Join-Path $dir 'plank-release.jks'
$passFile = Join-Path $dir 'ks-pass.dat'
if (Test-Path $ks) { Write-Host "Key already exists: $ks"; exit 0 }
New-Item -ItemType Directory -Force $dir | Out-Null
$bytes = New-Object byte[] 24
[Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
$pass = [Convert]::ToBase64String($bytes).Replace('+', 'A').Replace('/', 'B').Replace('=', '')
$enc = [Security.Cryptography.ProtectedData]::Protect([Text.Encoding]::UTF8.GetBytes($pass), $null, 'CurrentUser')
[IO.File]::WriteAllBytes($passFile, $enc)
$env:PLANK_KS_PASS = $pass
$keytool = 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe'
& $keytool -genkeypair -keystore $ks -storetype PKCS12 -alias plank -keyalg RSA -keysize 3072 -validity 10000 `
    -dname 'CN=Plank, O=BootyBay Quest' -storepass:env PLANK_KS_PASS -keypass:env PLANK_KS_PASS
Remove-Item Env:PLANK_KS_PASS
if (!(Test-Path $ks)) { throw 'keytool failed' }
Write-Host "Created $ks (password DPAPI-protected in ks-pass.dat). Back up this folder."
