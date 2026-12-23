# 行程足迹 APK 一键构建脚本（零第三方依赖，不用 Gradle）
# 用法：pwsh -File build_apk.ps1 [-Sdk "D:\AndroidBuild\sdk"] [-Jdk "D:\AndroidBuild\jdk\jdk-17.0.21.1+2"] [-OutApk "输出路径.apk"]
# 说明：aapt2 在 Windows 下不支持中文路径，脚本会自动在 C:\Users\Public 下建一个 ASCII 目录联接再构建，无需手工处理。
param(
    [string]$Sdk = "D:\AndroidBuild\sdk",
    [string]$Jdk = "D:\AndroidBuild\jdk\jdk-17.0.21.1+2",
    [string]$OutApk = "",
    [switch]$FromLink
)
$ErrorActionPreference = "Stop"
$proj = Split-Path -Parent $MyInvocation.MyCommand.Path

if (-not $FromLink -and ($proj -match '[^\x00-\x7F]')) {
    $link = Join-Path $env:PUBLIC "tripfoot_proj"
    if (Test-Path $link) { cmd /c rmdir "$link" | Out-Null }
    New-Item -ItemType Junction -Path $link -Target $proj | Out-Null
    $a = @("-NoProfile", "-File", "$link\build_apk.ps1", "-Sdk", $Sdk, "-Jdk", $Jdk, "-FromLink")
    if ($OutApk) { $a += @("-OutApk", $OutApk) }
    & pwsh @a
    if ($LASTEXITCODE -ne 0) { throw "构建失败" }
    return
}

$src = Join-Path $proj "app\src\main"
$out = Join-Path $proj "build"
$BT = Join-Path $Sdk "build-tools\34.0.0"
$PLAT = Join-Path $Sdk "platforms\android-34\android.jar"
if (-not $OutApk) { $OutApk = Join-Path $proj "行程足迹-v1.1.apk" }

$env:JAVA_HOME = $Jdk
$env:Path = (Join-Path $Jdk "bin") + ";" + $env:Path

Remove-Item $out -Recurse -Force -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $out, "$out\gen", "$out\classes", "$out\dex" | Out-Null

Write-Host "[1/6] aapt2 compile ..."
& "$BT\aapt2.exe" compile --dir "$src\res" -o "$out\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile 失败" }

Write-Host "[2/6] aapt2 link ..."
& "$BT\aapt2.exe" link -o "$out\base.apk" -I $PLAT --manifest "$src\AndroidManifest.xml" `
    "$out\res.zip" --java "$out\gen" --min-sdk-version 26 --target-sdk-version 34 `
    --version-code 2 --version-name 1.1
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败" }

Write-Host "[3/6] javac ..."
$files = @(Get-ChildItem -Recurse "$src\java", "$out\gen" -Filter *.java | ForEach-Object { $_.FullName })
& "$Jdk\bin\javac.exe" -encoding UTF-8 -source 8 -target 8 -bootclasspath $PLAT -classpath $PLAT -d "$out\classes" @files
if ($LASTEXITCODE -ne 0) { throw "javac 失败" }

Write-Host "[4/6] d8 ..."
$classes = @(Get-ChildItem -Recurse "$out\classes" -Filter *.class | ForEach-Object { $_.FullName })
& "$BT\d8.bat" --min-api 26 --lib $PLAT --output "$out\dex" @classes
if ($LASTEXITCODE -ne 0) { throw "d8 失败" }

Write-Host "[5/6] 打包 classes.dex + zipalign ..."
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$out\base.apk", 'Update')
$e = $zip.CreateEntry("classes.dex")
$s = $e.Open()
$bytes = [System.IO.File]::ReadAllBytes("$out\dex\classes.dex")
$s.Write($bytes, 0, $bytes.Length)
$s.Close(); $zip.Dispose()
& "$BT\zipalign.exe" -f -p 4 "$out\base.apk" "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败" }

Write-Host "[6/6] 签名 ..."
$ks = Join-Path $proj "debug.keystore"
if (-not (Test-Path $ks)) {
    & "$Jdk\bin\keytool.exe" -genkeypair -keystore $ks -alias androiddebugkey -storepass android -keypass android `
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
    if ($LASTEXITCODE -ne 0) { throw "keytool 失败" }
}
& "$BT\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out $OutApk "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner 失败" }
& "$BT\apksigner.bat" verify "$OutApk"
Write-Host ("完成：" + $OutApk + "  " + [math]::Round((Get-Item $OutApk).Length / 1KB, 1) + " KB")