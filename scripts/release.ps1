# Crimson 本地一键打包与发版脚本（Windows PowerShell 5.1）
# 用法：
#   .\scripts\release.ps1            运行全量测试并构建整理 release-assets\v<版本>\ 与 SHA256SUMS.txt
#   .\scripts\release.ps1 -SkipTests 跳过测试直接构建打包
#   .\scripts\release.ps1 -Publish   额外调用 gh release create 上传（可选 -Draft 创建草稿）
param(
    [switch]$Publish,
    [switch]$Draft,
    [switch]$SkipTests,
    [string]$Slug = 'crimson',
    [string]$Repo = 'Runa-Asahii/Crimson'
)
$ErrorActionPreference = 'Stop'
if (-not [string]::IsNullOrWhiteSpace($env:CRIMSON_KEYSTORE)) {
    if (-not (Test-Path -LiteralPath $env:CRIMSON_KEYSTORE -PathType Leaf)) { throw "找不到密钥库文件：$env:CRIMSON_KEYSTORE" }
    $env:CRIMSON_KEYSTORE = (Resolve-Path -LiteralPath $env:CRIMSON_KEYSTORE).ProviderPath
}
$root = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $root

function Assert-Exit([string]$step) {
    if ($LASTEXITCODE -ne 0) { throw "$step 失败（退出码 $LASTEXITCODE）" }
}

# 1. 四处版本号必须一致，并提示 Android versionCode
$tauriVer = (Get-Content -LiteralPath 'desktop\src-tauri\tauri.conf.json' -Raw -Encoding UTF8 | ConvertFrom-Json).version
$pkgVer = (Get-Content -LiteralPath 'desktop\package.json' -Raw -Encoding UTF8 | ConvertFrom-Json).version
$cargoText = Get-Content -LiteralPath 'desktop\src-tauri\Cargo.toml' -Raw -Encoding UTF8
$cargoVer = [regex]::Match($cargoText, '(?m)^version\s*=\s*"([^"]+)"').Groups[1].Value
$gradleText = Get-Content -LiteralPath 'app\build.gradle.kts' -Raw -Encoding UTF8
$androidVer = [regex]::Match($gradleText, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
$androidCode = [regex]::Match($gradleText, 'versionCode\s*=\s*(\d+)').Groups[1].Value
if (-not $androidCode -or [int]$androidCode -lt 1) { throw "无效的 Android versionCode：$androidCode" }
$versions = @($tauriVer, $pkgVer, $cargoVer, $androidVer)
if (($versions | Where-Object { $_ -ne $tauriVer }).Count -gt 0 -or -not $tauriVer) {
    throw "版本号不一致：tauri.conf.json=$tauriVer package.json=$pkgVer Cargo.toml=$cargoVer build.gradle.kts=$androidVer"
}
$ver = $tauriVer
Write-Host "Crimson 发版版本：$ver (Android versionCode=$androidCode)"

# 2. Android Release 签名环境变量必须存在（密钥文件不入库）
foreach ($name in 'CRIMSON_KEYSTORE', 'CRIMSON_STORE_PASS', 'CRIMSON_KEY_PASS') {
    $value = [Environment]::GetEnvironmentVariable($name)
    if ([string]::IsNullOrWhiteSpace($value)) { throw "缺少环境变量 $name，无法进行 Release 签名。" }
}
if (-not (Test-Path -LiteralPath $env:CRIMSON_KEYSTORE -PathType Leaf)) { throw "找不到密钥库文件：$env:CRIMSON_KEYSTORE" }
if ($Publish) {
    if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw '未找到 gh CLI，无法发布。' }
    $prevPref = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        & gh auth status 2>&1 | Out-Null
        $authExit = $LASTEXITCODE
        $viewOut = (& gh release view "v$ver" --repo $Repo 2>&1 | Out-String)
        $viewExit = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prevPref
    }
    if ($authExit -ne 0) { throw "gh auth status 失败（退出码 $authExit）" }
    if ($viewExit -eq 0) {
        throw "GitHub Release v$ver 已存在。如需覆盖上传请使用 gh release upload --clobber，或先递增版本号。"
    }
    if ($viewOut -notmatch 'release not found|no releases found|not found|404') {
        throw "检查 GitHub Release 失败：$($viewOut.Trim())"
    }
}

# 3. Windows 测试与构建
Push-Location 'desktop'
try {
    . .\environment.ps1
    if (-not $SkipTests) {
        Push-Location 'src-tauri'
        try {
            cargo test
            Assert-Exit 'cargo test'
            cargo build --example interop
            Assert-Exit 'cargo build --example interop'
        } finally { Pop-Location }
    }
    npm run typecheck
    Assert-Exit 'npm run typecheck'
    npm run tauri build
    Assert-Exit 'npm run tauri build'
} finally { Pop-Location }
if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) { $env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr' }
if ([string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }

# 4. Android 测试、Release 构建与验签（动态查找最新 build-tools）
if (-not (Test-Path -LiteralPath 'app\build\test-results\testDebugUnitTest')) { New-Item -ItemType Directory -Path 'app\build\test-results\testDebugUnitTest' -Force | Out-Null }
if (-not $SkipTests) {
    $interopXmlPath = 'app\build\test-results\testDebugUnitTest\TEST-com.barroute.app.SyncInteropTest.xml'
    if (Test-Path -LiteralPath $interopXmlPath) { Remove-Item -LiteralPath $interopXmlPath -Force }
    .\gradlew.bat :core-engine:test :core-network:test :app:testDebugUnitTest --no-daemon
    Assert-Exit 'gradlew test'
    if (-not (Test-Path -LiteralPath $interopXmlPath -PathType Leaf)) { throw "缺少跨端联调测试报告：$interopXmlPath" }
    $interopXml = [xml](Get-Content -LiteralPath $interopXmlPath -Raw -Encoding UTF8)
    if ([int]$interopXml.testsuite.skipped -ne 0 -or [int]$interopXml.testsuite.failures + [int]$interopXml.testsuite.errors -ne 0) {
        throw "SyncInteropTest 未完整执行（skipped=$($interopXml.testsuite.skipped) failures=$($interopXml.testsuite.failures) errors=$($interopXml.testsuite.errors)）"
    }
}
.\gradlew.bat :app:assembleRelease --no-daemon
Assert-Exit 'gradlew assembleRelease'
$apk = 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path -LiteralPath $apk -PathType Leaf)) { throw "缺少 Release APK：$apk" }
$buildToolsDir = Get-ChildItem -LiteralPath (Join-Path $env:ANDROID_HOME 'build-tools') -Directory -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } |
    Sort-Object { [version]$_.Name } -Descending |
    Select-Object -First 1
if (-not $buildToolsDir) { throw '未找到 Android build-tools 目录' }
$apksigner = Join-Path $buildToolsDir.FullName 'apksigner.bat'
& $apksigner verify --verbose $apk
Assert-Exit 'apksigner verify'
$certs = & $apksigner verify --print-certs $apk
Assert-Exit 'apksigner print-certs'
if (($certs | Out-String) -match 'Android Debug') { throw 'Release APK 仍为 Debug 签名，已中止。' }

# 5. 整理资产
$out = Join-Path $root "release-assets\v$ver"
if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out -Recurse -Force }
New-Item -ItemType Directory -Path $out -Force | Out-Null
$setupSrc = "desktop\src-tauri\target\release\bundle\nsis\Crimson_${ver}_x64-setup.exe"
if (-not (Test-Path -LiteralPath $setupSrc -PathType Leaf)) { throw "缺少 NSIS 安装包：$setupSrc" }
$setupName = "$Slug-v$ver-windows-x64-setup.exe"
Copy-Item -LiteralPath $setupSrc -Destination (Join-Path $out $setupName) -Force
$apkName = "$Slug-v$ver-android-universal.apk"
Copy-Item -LiteralPath $apk -Destination (Join-Path $out $apkName) -Force

$portableDir = Join-Path $out 'portable'
New-Item -ItemType Directory -Path $portableDir -Force | Out-Null
try {
    $exeSrc = 'desktop\src-tauri\target\release\bar-route.exe'
    if (-not (Test-Path -LiteralPath $exeSrc -PathType Leaf)) { throw "缺少桌面可执行文件：$exeSrc" }
    Copy-Item -LiteralPath $exeSrc -Destination (Join-Path $portableDir 'crimson.exe') -Force
    [IO.File]::WriteAllBytes((Join-Path $portableDir 'portable.flag'), [byte[]]@())
    $portableReadme = @"
Crimson $ver Windows 便携版说明

1. 将本压缩包解压到任意可写目录（例如 D:\Crimson），不要放在 Program Files 等只读目录。
2. 双击 crimson.exe 启动。同目录存在 portable.flag 时，所有数据保存在同目录的 data\ 文件夹中，不会写入 %APPDATA%\BarRoute。
3. 升级时：先在应用内导出 ZIP 备份，关闭程序，然后用新版 crimson.exe 覆盖旧文件；请保留 portable.flag 与 data\ 文件夹。
4. 便携版与安装版的数据目录相互独立，可通过 ZIP 备份互相迁移。
5. 运行需要 Microsoft Edge WebView2 Runtime（Windows 10/11 通常已内置）。
"@
    # 使用 ASCII 文件名避免 PowerShell 5.1 Compress-Archive 在非 CP936 环境下出现条目名乱码
    [IO.File]::WriteAllText((Join-Path $portableDir 'README-PORTABLE.txt'), $portableReadme, (New-Object Text.UTF8Encoding($true)))
    $zipName = "$Slug-v$ver-windows-x64-portable.zip"
    $portableFiles = @(Get-ChildItem -LiteralPath $portableDir -Force | ForEach-Object { $_.FullName })
    Compress-Archive -LiteralPath $portableFiles -DestinationPath (Join-Path $out $zipName) -Force
} finally {
    if (Test-Path -LiteralPath $portableDir) { Remove-Item -LiteralPath $portableDir -Recurse -Force }
}

# 6. SHA256SUMS.txt：小写 64 位十六进制，UTF-8 无 BOM，每行 "<64hex>  <filename>"
$lines = foreach ($name in @($setupName, $zipName, $apkName)) {
    $hash = (Get-FileHash -LiteralPath (Join-Path $out $name) -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $name"
}
[IO.File]::WriteAllText((Join-Path $out 'SHA256SUMS.txt'), (($lines -join [char]10) + [char]10), (New-Object Text.UTF8Encoding($false)))
Get-ChildItem -LiteralPath $out | Select-Object Name, Length | Format-Table -AutoSize
Get-Content -LiteralPath (Join-Path $out 'SHA256SUMS.txt')

# 7. 可选发布
if ($Publish) {
    $assets = @($setupName, $zipName, $apkName, 'SHA256SUMS.txt') | ForEach-Object { Join-Path $out $_ }
    $ghArgs = @('release', 'create', "v$ver", '--repo', $Repo, '--title', "Crimson v$ver", '--generate-notes')
    if ($Draft) { $ghArgs += '--draft' }
    & gh @ghArgs @assets
    Assert-Exit 'gh release create'
}