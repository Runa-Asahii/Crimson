$tools=Join-Path $PSScriptRoot "..\build\win-tools"
if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) { $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr" }
if ([string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) { $env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk" }
if(Test-Path "$tools\cargo\bin\cargo.exe"){
 $env:CARGO_HOME="$tools\cargo"
 $env:RUSTUP_HOME="$tools\rustup"
 $vcRoot="$tools\VS\VC\Tools\MSVC"
 $vcDir=Get-ChildItem -LiteralPath $vcRoot -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
 $vc=if($vcDir){$vcDir.FullName}else{"$vcRoot\14.44.35207"}
 $sdk="$tools\SDK\Windows Kits\10"
 $sdkDir=Get-ChildItem -LiteralPath "$sdk\Include" -Directory -ErrorAction SilentlyContinue | Where-Object { $_.Name -match '^\d+\.\d+\.\d+\.\d+$' } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
 $v=if($sdkDir){$sdkDir.Name}else{'10.0.26100.0'}
 $env:Path="$env:CARGO_HOME\bin;$vc\bin\Hostx64\x64;$sdk\bin\$v\x64;$env:Path"
 $env:LIB="$vc\lib\x64;$sdk\Lib\$v\um\x64;$sdk\Lib\$v\ucrt\x64"
 $env:INCLUDE="$vc\include;$sdk\Include\$v\shared;$sdk\Include\$v\ucrt;$sdk\Include\$v\um;$sdk\Include\$v\winrt"
 $env:WindowsSdkDir="$sdk\"
 $env:WindowsSDKVersion="$v\"
 $env:VCToolsInstallDir="$vc\"
 $env:CC="cl.exe"
 $env:CXX="cl.exe"
 $env:RC="$sdk\bin\$v\x64\rc.exe"
 $env:CARGO_TARGET_X86_64_PC_WINDOWS_MSVC_LINKER="$vc\bin\Hostx64\x64\link.exe"
 $env:CARGO_BUILD_JOBS="6"
}
