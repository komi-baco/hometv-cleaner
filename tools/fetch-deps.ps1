# Downloads the jars the build needs (dadb + okio + kotlin-stdlib + annotations).
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$lib = Join-Path $root 'tools\lib'
New-Item -ItemType Directory -Force -Path $lib | Out-Null

$base = 'https://repo1.maven.org/maven2'
$urls = @(
    "$base/dev/mobile/dadb/1.2.10/dadb-1.2.10.jar",
    "$base/com/squareup/okio/okio/2.10.0/okio-2.10.0.jar",
    "$base/org/jetbrains/kotlin/kotlin-stdlib/2.0.21/kotlin-stdlib-2.0.21.jar",
    "$base/org/jetbrains/annotations/13.0/annotations-13.0.jar"
)

foreach ($u in $urls) {
    $f = Join-Path $lib (Split-Path $u -Leaf)
    if (Test-Path $f) {
        Write-Host "already: $f"
    } else {
        Invoke-WebRequest $u -OutFile $f -TimeoutSec 300
        Write-Host "downloaded: $f"
    }
}
