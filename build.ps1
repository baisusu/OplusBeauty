# OplusBeauty 构建脚本（不依赖 Gradle / Android Studio）
# 用法： pwsh -File build.ps1
#       pwsh -File build.ps1 -SdkRoot D:\Android\Sdk -JdkHome D:\jdk17
# 注意：aapt2 无法处理含中文的绝对路径，所以全程用相对路径

param(
    [string]$SdkRoot = $env:ANDROID_SDK_ROOT,
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$BuildToolsVersion = '36.0.0'
)

$ErrorActionPreference = 'Stop'

if (-not $SdkRoot) { $SdkRoot = "$env:LOCALAPPDATA\Android\Sdk" }
if (-not $JdkHome) { throw '请设置 JAVA_HOME（JDK 17）或传 -JdkHome' }

$SDK = $SdkRoot
$BT  = "$SDK\build-tools\$BuildToolsVersion"
$JAR = "$SDK\platforms\android-36\android.jar"
$JDK = $JdkHome
$PROJ = $PSScriptRoot
$KS = 'debug.keystore'
$env:JAVA_HOME = $JDK

Push-Location $PROJ
try {
    if (Test-Path build) { Remove-Item build -Recurse -Force }
    New-Item -ItemType Directory -Path build | Out-Null

    Write-Host '[1/6] aapt2 compile'
    & "$BT\aapt2.exe" compile --dir res -o build\res.zip
    if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

    Write-Host '[2/6] aapt2 link'
    & "$BT\aapt2.exe" link -o build\base.apk -I $JAR `
        --manifest AndroidManifest.xml -A assets build\res.zip `
        --min-sdk-version 35 --target-sdk-version 36 `
        --version-code 2 --version-name 0.1.1
    if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }


    Write-Host '[3/6] javac'
    $sources = Get-ChildItem src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
    New-Item -ItemType Directory -Path build\classes | Out-Null
    & "$JDK\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -nowarn `
        -bootclasspath $JAR -cp "libs\api-82.jar" -d build\classes $sources
    if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

    Write-Host '[4/6] d8'
    $classFiles = Get-ChildItem build\classes -Recurse -Filter *.class | ForEach-Object { $_.FullName }
    & "$BT\d8.bat" --lib $JAR --min-api 35 --output build $classFiles
    if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

    Write-Host '[5/6] package'
    Copy-Item build\base.apk build\unsigned.apk -Force
    & "$JDK\bin\jar.exe" uf build\unsigned.apk -C build classes.dex
    if ($LASTEXITCODE -ne 0) { throw 'packaging failed' }
    & "$BT\zipalign.exe" -f 4 build\unsigned.apk build\aligned.apk
    if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

    Write-Host '[6/6] sign'
    if (-not (Test-Path $KS)) {
        & "$JDK\bin\keytool.exe" -genkeypair -keystore $KS -alias oplusbeauty `
            -keyalg RSA -keysize 2048 -validity 10000 `
            -storepass android -keypass android `
            -dname 'CN=OplusBeauty, O=local, C=CN'
        if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
    }
    & "$BT\apksigner.bat" sign --ks $KS --ks-pass pass:android --key-pass pass:android `
        --out build\OplusBeauty.apk build\aligned.apk
    if ($LASTEXITCODE -ne 0) { throw 'apksigner failed' }

    Write-Host ''
    Write-Host 'OK -> build\OplusBeauty.apk'
    Get-Item build\OplusBeauty.apk | Select-Object Name, Length
} finally {
    Pop-Location
}


