param([switch]$RequireInterop)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) { $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr" }
if ([string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }
& "$env:JAVA_HOME\bin\java.exe" -version
$reportDirs = 'core-engine\build\test-results\test','core-network\build\test-results\test','app\build\test-results\testDebugUnitTest'
foreach ($dir in $reportDirs) {
    if (Test-Path -LiteralPath $dir) { Get-ChildItem -LiteralPath $dir -Filter 'TEST-*.xml' | Remove-Item -Force }
}
.\gradlew.bat :core-engine:test :core-network:test :app:testDebugUnitTest --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$reports = Get-ChildItem -Path 'core-engine\build\test-results\test\TEST-*.xml','core-network\build\test-results\test\TEST-*.xml','app\build\test-results\testDebugUnitTest\TEST-*.xml'
$suites = @($reports | ForEach-Object { ([xml](Get-Content -LiteralPath $_.FullName -Raw -Encoding UTF8)).testsuite })
$suites | Select-Object name,tests,failures,errors,skipped | Format-Table -AutoSize
if ($suites.Count -lt 16 -or ($suites | Where-Object { [int]$_.failures + [int]$_.errors -ne 0 -or ([int]$_.tests - [int]$_.skipped) -lt 1 })) { throw 'Core/App test matrix incomplete.' }
$skippedSuites = @($suites | Where-Object { [int]$_.skipped -gt 0 })
if ($skippedSuites.Count -gt 0) {
    $msg = "Skipped tests detected: " + (($skippedSuites | ForEach-Object { "$($_.name)=$($_.skipped)" }) -join ', ')
    if ($RequireInterop) { throw $msg } else { Write-Warning $msg }
}
.\gradlew.bat :app:assembleDebug --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$apk = 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) { throw 'Missing debug APK.' }
$buildTools = Get-ChildItem -LiteralPath (Join-Path $env:ANDROID_HOME 'build-tools') -Directory |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
    Sort-Object { [version]$_.Name } -Descending |
    Select-Object -First 1
if (-not $buildTools) { throw 'Missing Android build-tools.' }
& (Join-Path $buildTools.FullName 'apksigner.bat') verify --verbose $apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& (Join-Path $buildTools.FullName 'aapt.exe') dump badging $apk | Select-String '^(package:|sdkVersion:|targetSdkVersion:|application-label:|launchable-activity:)'
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Get-Item -LiteralPath $apk | Select-Object FullName, Length, LastWriteTime | Format-List
Get-FileHash -LiteralPath $apk -Algorithm SHA256 | Format-List
& "$env:ANDROID_HOME\platform-tools\adb.exe" devices -l
