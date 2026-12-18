$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
& "$env:JAVA_HOME\bin\java.exe" -version
.\gradlew.bat :core-engine:test :core-network:test --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$reports = Get-ChildItem -Path 'core-engine\build\test-results\test\TEST-*.xml','core-network\build\test-results\test\TEST-*.xml'
$suites = @($reports | ForEach-Object { ([xml](Get-Content -LiteralPath $_.FullName -Raw -Encoding UTF8)).testsuite })
$suites | Select-Object name,tests,failures,errors,skipped | Format-Table -AutoSize
if ($suites.Count -ne 8 -or ($suites | Where-Object { [int]$_.failures + [int]$_.errors + [int]$_.skipped -ne 0 -or [int]$_.tests -lt 1 })) { throw 'Core test matrix incomplete.' }
.\gradlew.bat :app:assembleDebug --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
$apk = 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) { throw 'Missing debug APK.' }
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose $apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
& "$env:ANDROID_HOME\build-tools\35.0.0\aapt.exe" dump badging $apk | Select-String '^(package:|sdkVersion:|targetSdkVersion:|application-label:|launchable-activity:)'
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
Get-Item -LiteralPath $apk | Select-Object FullName, Length, LastWriteTime | Format-List
Get-FileHash -LiteralPath $apk -Algorithm SHA256 | Format-List
& "$env:ANDROID_HOME\platform-tools\adb.exe" devices -l
