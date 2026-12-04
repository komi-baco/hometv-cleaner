# Builds the Kotlin APK without Gradle: aapt2 -> javac(R) -> kotlinc -> d8 -> zipalign -> apksigner.
#   powershell -File build.ps1
[CmdletBinding()]
param(
    [string]$JdkPath = '',
    [string]$KotlincPath = ''
)

$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$sdk  = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$bt   = Join-Path $sdk 'build-tools\36.0.0'
$androidJar = Join-Path $sdk 'platforms\android-37.0\android.jar'
$lib  = Join-Path $root 'tools\lib'
$build = Join-Path $root 'build'
$dist  = Join-Path $root 'dist'
$ks    = Join-Path $root 'keystore\debug.keystore'

if (-not (Test-Path $androidJar)) { throw "android.jar not found: $androidJar" }

if (-not $JdkPath) { $JdkPath = $env:JAVA_HOME }
if (-not $JdkPath) {
    $found = Get-ChildItem (Join-Path $root 'tools') -Directory -Filter 'jdk*' -ErrorAction SilentlyContinue |
             Select-Object -First 1
    if ($found) { $JdkPath = $found.FullName }
}
if (-not $JdkPath) { throw 'JDK 17 not found: set JAVA_HOME or extract a JDK into tools\jdk-*' }

if (-not $KotlincPath) { $KotlincPath = $env:KOTLINC }
if (-not $KotlincPath) {
    $found = Get-ChildItem (Join-Path $root 'tools') -Directory -Filter 'kotlinc' -ErrorAction SilentlyContinue |
             Select-Object -First 1
    if ($found) { $KotlincPath = $found.FullName }
}
if (-not $KotlincPath) { throw 'kotlinc not found: set KOTLINC or extract kotlin-compiler into tools\kotlinc' }

$env:JAVA_HOME = $JdkPath
$env:PATH = "$JdkPath\bin;$($KotlincPath)\bin;$bt;$env:PATH"

function Step($n) { Write-Host "`n== $n" -ForegroundColor Cyan }

$jars = @(
    (Join-Path $lib 'dadb-1.2.10.jar'),
    (Join-Path $lib 'okio-2.10.0.jar'),
    (Join-Path $lib 'kotlin-stdlib-2.0.21.jar'),
    (Join-Path $lib 'annotations-13.0.jar')
)
foreach ($j in $jars) { if (-not (Test-Path $j)) { throw "missing jar: $j" } }
$cp = $jars -join ';'

Remove-Item $build -Recurse -Force -ErrorAction SilentlyContinue
$gen = Join-Path $build 'gen'
$rcls = Join-Path $build 'rclasses'
$ktcls = Join-Path $build 'ktclasses'
$dexDir = Join-Path $build 'dex'
New-Item -ItemType Directory -Force -Path $build, $gen, $rcls, $ktcls, $dexDir | Out-Null

Step 'aapt2 compile'
& "$bt\aapt2.exe" compile --dir (Join-Path $root 'app\src\main\res') -o (Join-Path $build 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Step 'aapt2 link'
$base = Join-Path $build 'base.apk'
& "$bt\aapt2.exe" link -o $base -I $androidJar `
    --manifest (Join-Path $root 'app\src\main\AndroidManifest.xml') `
    -R (Join-Path $build 'res.zip') --java $gen `
    --min-sdk-version 26 --target-sdk-version 34 --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Step 'javac (R.java)'
$rSrc = Get-ChildItem -Path $gen -Recurse -Filter *.java | ForEach-Object { $_.FullName }
$javacArgs = @('-encoding', 'UTF-8', '-source', '8', '-target', '8', '-nowarn',
               '-cp', $androidJar, '-d', $rcls) + $rSrc
& "$JdkPath\bin\javac.exe" @javacArgs
if ($LASTEXITCODE -ne 0) { throw 'javac R.java failed' }

Step 'kotlinc'
$kSrc = Get-ChildItem -Path (Join-Path $root 'app\src\main\java') -Recurse -Filter *.kt |
        ForEach-Object { $_.FullName }
$compilerJar = Join-Path $KotlincPath 'lib\kotlin-compiler.jar'
if (-not (Test-Path $compilerJar)) { throw "kotlin-compiler.jar not found: $compilerJar" }
$ktCp = "$androidJar;$rcls;$cp"
$ktArgs = @('-cp', $compilerJar, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
            '-no-stdlib', '-nowarn', '-classpath', $ktCp, '-d', $ktcls) + $kSrc
& "$JdkPath\bin\java.exe" @ktArgs
if ($LASTEXITCODE -ne 0) { throw 'kotlinc failed' }

Step 'd8'
$classFiles = @()
$classFiles += Get-ChildItem -Path $ktcls -Recurse -Filter *.class | ForEach-Object { $_.FullName }
$classFiles += Get-ChildItem -Path $rcls -Recurse -Filter *.class | ForEach-Object { $_.FullName }
$d8args = @('--min-api', '26', '--lib', $androidJar, '--output', $dexDir) + $classFiles + $jars
& "$bt\d8.bat" @d8args
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Step 'package + sign'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open($base, 'Update')
try {
    $entry = $zip.CreateEntry('classes.dex', [System.IO.Compression.CompressionLevel]::Optimal)
    $s = $entry.Open()
    $bytes = [IO.File]::ReadAllBytes((Join-Path $dexDir 'classes.dex'))
    $s.Write($bytes, 0, $bytes.Length)
    $s.Close()
} finally { $zip.Dispose() }

$aligned = Join-Path $build 'aligned.apk'
& "$bt\zipalign.exe" -f 4 $base $aligned
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

if (-not (Test-Path $ks)) {
    New-Item -ItemType Directory -Force -Path (Split-Path $ks) | Out-Null
    & "$JdkPath\bin\keytool.exe" -genkeypair -keystore $ks -storepass android -keypass android `
        -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" `
        -keyalg RSA -keysize 2048 -validity 10000
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
}

New-Item -ItemType Directory -Force -Path $dist | Out-Null
$out = Join-Path $dist 'hometv.apk'
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $out $aligned
if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

Step 'verify'
& "$bt\apksigner.bat" verify $out
$badging = & "$bt\aapt2.exe" dump badging $out
$badging | Select-String -Pattern 'package:|launchable-activity' | ForEach-Object { $_.Line }

$m = [regex]::Match(($badging -join "`n"), "launchable-activity: name='([^']+)'")
if (-not $m.Success) { throw 'manifest has no launchable activity' }
$launch = $m.Groups[1].Value
$tmpDex = Join-Path $build 'check.dex'
$zr = [System.IO.Compression.ZipFile]::OpenRead($out)
try {
    $e = $zr.GetEntry('classes.dex')
    $st = $e.Open()
    $fs = [IO.File]::Create($tmpDex)
    $st.CopyTo($fs)
    $fs.Close(); $st.Close()
} finally { $zr.Dispose() }
$dump = (& "$bt\dexdump.exe" -f $tmpDex) -join "`n"
if (-not $dump.Contains('L' + $launch.Replace('.', '/') + ';')) {
    throw "activity '$launch' is declared but missing in classes.dex"
}
Write-Host ("`nAPK: {0} ({1:N1} MB), activity {2} found in dex" -f $out, ((Get-Item $out).Length / 1MB), $launch) -ForegroundColor Green
