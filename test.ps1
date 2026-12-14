param(
    [string]$Schema = "schema.txt"
)

$ErrorActionPreference = "Stop"
$root = $PSScriptRoot
$out = Join-Path $root "out"

New-Item -ItemType Directory -Force -Path $out | Out-Null

$sources = Get-ChildItem -Path (Join-Path $root "src") -Recurse -Filter *.java | ForEach-Object { $_.FullName }
& javac -encoding UTF-8 -d $out $sources
if ($LASTEXITCODE -ne 0) {
    Write-Host "Компиляция не удалась." -ForegroundColor Red
    exit 1
}

Push-Location $root
try {
    & java "-Dstdout.encoding=UTF-8" -cp $out ru.multitool.sm.SelfTest
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
