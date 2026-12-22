# Builds dist\Plank.apk without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Needs the Android SDK (platform android-36, build-tools 36.0.0) and Android Studio's bundled JDK.
# Run make-keystore.ps1 once first (or pass -Debug to sign with the SDK debug key).
param([switch]$DebugKey)
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot
$sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$bt = Join-Path $sdk 'build-tools\36.0.0'
$jar = Join-Path $sdk 'platforms\android-36\android.jar'
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$jbin = Join-Path $env:JAVA_HOME 'bin'
$versionCode = 1; $versionName = '1.0.0'

$b = Join-Path $here 'build'
if (Test-Path $b) { Remove-Item -Recurse -Force $b }
New-Item -ItemType Directory -Force "$b\gen", "$b\classes", "$b\dex" | Out-Null

function Run($exe, [string[]]$a) {
    $ErrorActionPreference = 'Continue'   # tools print notes on stderr; only the exit code counts
    & $exe @a 2>&1 | ForEach-Object { "$_" }
    if ($LASTEXITCODE -ne 0) { throw "$exe failed ($LASTEXITCODE)" }
}

Run "$bt\aapt2.exe" @('compile', '--dir', "$here\res", '-o', "$b\res.zip")
Run "$bt\aapt2.exe" @('link', '-o', "$b\base.apk", '-I', $jar, '--manifest', "$here\AndroidManifest.xml", '--java', "$b\gen",
    '--min-sdk-version', '26', '--target-sdk-version', '35', '--version-code', "$versionCode", '--version-name', $versionName, "$b\res.zip")

$src = @(Get-ChildItem -Recurse "$here\src", "$b\gen" -Filter *.java | ForEach-Object { $_.FullName })
Run "$jbin\javac.exe" (@('--release', '11', '-encoding', 'UTF-8', '-Xlint:-options', '-classpath', $jar, '-d', "$b\classes") + $src)
Run "$jbin\jar.exe" @('cf', "$b\classes.jar", '-C', "$b\classes", '.')
Run "$bt\d8.bat" @('--release', '--min-api', '26', '--lib', $jar, '--output', "$b\dex", "$b\classes.jar")

# add classes.dex to the resource apk (other entries untouched, resources.arsc stays uncompressed)
Copy-Item "$b\base.apk" "$b\unsigned.apk"
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$z = [IO.Compression.ZipFile]::Open("$b\unsigned.apk", 'Update')
[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, "$b\dex\classes.dex", 'classes.dex', 'Optimal') | Out-Null
$z.Dispose()
Run "$bt\zipalign.exe" @('-p', '-f', '4', "$b\unsigned.apk", "$b\aligned.apk")

$dist = Join-Path $here 'dist'; New-Item -ItemType Directory -Force $dist | Out-Null
$apk = Join-Path $dist 'Plank.apk'
if ($DebugKey) {
    Run "$bt\apksigner.bat" @('sign', '--ks', "$env:USERPROFILE\.android\debug.keystore", '--ks-pass', 'pass:android', '--ks-key-alias', 'androiddebugkey', '--out', $apk, "$b\aligned.apk")
} else {
    Add-Type -AssemblyName System.Security
    $dir = Join-Path $env:LOCALAPPDATA 'Plank-signing'
    $enc = [IO.File]::ReadAllBytes((Join-Path $dir 'ks-pass.dat'))
    $env:PLANK_KS_PASS = [Text.Encoding]::UTF8.GetString([Security.Cryptography.ProtectedData]::Unprotect($enc, $null, 'CurrentUser'))
    try {
        Run "$bt\apksigner.bat" @('sign', '--ks', (Join-Path $dir 'plank-release.jks'), '--ks-key-alias', 'plank', '--ks-pass', 'env:PLANK_KS_PASS', '--key-pass', 'env:PLANK_KS_PASS', '--out', $apk, "$b\aligned.apk")
    } finally { Remove-Item Env:PLANK_KS_PASS -ErrorAction SilentlyContinue }
}
Run "$bt\apksigner.bat" @('verify', $apk)
$len = (Get-Item $apk).Length
Write-Host ("Built {0} ({1:N0} bytes)" -f $apk, $len)
