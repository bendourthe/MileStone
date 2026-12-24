<#
.SYNOPSIS
Runs instrumented tests on emulator-5554 and keeps the evidence of every run.

.DESCRIPTION
Each run gets its own dated folder under runs\ and never writes into an existing one. It holds:
- instrument.txt: the raw "am instrument -r" output, with every test name and failure stack.
- logcat.txt: only the test runner and the tags named in -Tags.
- device-report.tar: the files the tests wrote on the emulator (not committed).

The script refuses to run while any device other than emulator-5554 is attached, and it installs with
"adb install -r" only, so it never clears the owner's sign-ins.

.EXAMPLE
powershell -NoProfile -File .\run-instrumented.ps1 -Install -Class com.bendourthe.milestone.sync.webview.ChaseOffersSourceTest
#>
param(
    [string]$Class = '',
    [string]$Label = 'run',
    [string]$ApkRoot = '',
    [string[]]$Tags = @('MileStoneOffers', 'SwipeNavigationTest'),
    [switch]$Install
)
$ErrorActionPreference = 'Continue'
$serial = 'emulator-5554'
$package = 'com.bendourthe.milestone'

$attached = @(& adb devices | Select-Object -Skip 1 | Where-Object { $_.Trim() } | ForEach-Object { ($_ -split '\s+')[0] })
if ($attached.Count -ne 1 -or $attached[0] -ne $serial) {
    Write-Output "REFUSED: attach only $serial (found: $($attached -join ', '))"
    exit 2
}
if ($Class -and $Class -notmatch '^[A-Za-z0-9_.#,]+$') { Write-Output 'REFUSED: unexpected characters in -Class'; exit 2 }
if ($Label -notmatch '^[A-Za-z0-9_-]+$') { Write-Output 'REFUSED: unexpected characters in -Label'; exit 2 }

if (-not $ApkRoot) { $ApkRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..\..\..\..')).Path }
if ($Install) {
    foreach ($apk in 'debug\app-debug.apk', 'androidTest\debug\app-debug-androidTest.apk') {
        $answer = & adb -s $serial install -r -t (Join-Path $ApkRoot "app\build\outputs\apk\$apk")
        if ($LASTEXITCODE -ne 0) { Write-Output "INSTALL FAILED: $apk"; Write-Output $answer; exit 1 }
    }
}

$folder = Join-Path $PSScriptRoot ("runs\{0}-{1}" -f (Get-Date -Format 'yyyyMMdd-HHmmss'), $Label)
if (Test-Path $folder) { Write-Output "REFUSED: $folder exists"; exit 2 }
New-Item -ItemType Directory -Path $folder | Out-Null

& adb -s $serial logcat -c
$command = @('-s', $serial, 'shell', 'am', 'instrument', '-w', '-r')
if ($Class) { $command += @('-e', 'class', $Class) }
$command += "$package.test/androidx.test.runner.AndroidJUnitRunner"
$started = Get-Date
$output = @(& adb $command)
$seconds = [int]((Get-Date) - $started).TotalSeconds
$output | Out-File -FilePath (Join-Path $folder 'instrument.txt') -Encoding utf8

$filters = @('TestRunner:I') + @($Tags | ForEach-Object { "${_}:V" }) + '*:S'
& adb -s $serial logcat -d -v epoch $filters | Out-File -FilePath (Join-Path $folder 'logcat.txt') -Encoding utf8
# One archive instead of loose files: the screenshots' names are longer than Windows paths allow here.
$remote = '/data/local/tmp/milestone-device-report.tar'
& adb -s $serial shell "cd /sdcard/Android/data/$package && tar -cf $remote files" 2>$null | Out-Null
& adb -s $serial pull $remote (Join-Path $folder 'device-report.tar') | Out-Null
if ($LASTEXITCODE -ne 0) { Write-Output 'No device report on the emulator' }
& adb -s $serial shell rm -f $remote | Out-Null

$summary = @($output | Where-Object { $_ -match '^(.*stream=)?(OK \(\d+ tests?\)|Tests run: \d+,\s+Failures: \d+)' })
Write-Output "$($summary -join ' ') in ${seconds}s"
Write-Output "Evidence: $folder"
if ($summary -match 'OK \(\d+ test') { exit 0 }
Write-Output ($output | Where-Object { $_ -match '^INSTRUMENTATION_STATUS: (class|test)=|^\d+\) ' } | Select-Object -Last 4)
exit 1
