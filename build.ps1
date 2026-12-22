# Builds dist\Plank.exe with the C# compiler that ships with Windows (.NET Framework 4.x).
# Usage: powershell -ExecutionPolicy Bypass -File build.ps1      (python tools\make_icon.py redraws the logo)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$csc  = Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
$out  = Join-Path $root 'dist'
New-Item -ItemType Directory -Force $out | Out-Null
$exe = Join-Path $out 'Plank.exe'
& $csc /nologo /target:winexe /optimize+ "/win32icon:$(Join-Path $root 'assets\plank.ico')" "/win32manifest:$(Join-Path $root 'app.manifest')" "/out:$exe" `
  /r:System.Web.Extensions.dll /r:System.Windows.Forms.dll /r:System.Drawing.dll /r:System.Net.Http.dll `
  "/resource:$(Join-Path $root 'assets\plank.ico'),plank.ico" "/resource:$(Join-Path $root 'assets\plank.png'),plank.png" `
  (Join-Path $root 'src\Engine.cs') (Join-Path $root 'src\MainForm.cs')
if ($LASTEXITCODE) { throw 'build failed' }
Write-Host "built $exe ($([math]::Round((Get-Item $exe).Length/1KB)) KB)"
