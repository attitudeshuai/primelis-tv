# UPDATED_BUILD_MARKER
<#
.SYNOPSIS
  用 Android SDK 命令行工具直接编译 APK（不依赖 Gradle）。

.DESCRIPTION
  顺序：aapt2 compile -> aapt2 link（生成 R.java + 基础 APK）-> javac -> d8 -> 塞 dex -> 对齐签名。
  需要：JDK 17、Android SDK（build-tools + platforms）。

.EXAMPLE
  .\build2.ps1
#>
[CmdletBinding()]
param(
    [string]$SdkRoot = '',
    [string]$BuildTools = '',
    [string]$KeyStore = ''
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $MyInvocation.MyCommand.Path

if (-not $SdkRoot) {
    $candidates = @(
        "$env:ANDROID_HOME", "$env:ANDROID_SDK_ROOT",
        'D:\charles\program\ai\util\.tools\sdk'
    )
    foreach ($c in $candidates) { if ($c -and (Test-Path $c)) { $SdkRoot = $c; break } }
}
if (-not $SdkRoot) { throw "找不到 Android SDK，请用 -SdkRoot 指定" }
if (-not $BuildTools) {
    $BuildTools = Get-ChildItem "$SdkRoot\build-tools" -Directory |
        Sort-Object { [int]($_.Name -split '\.')[0] } -Descending | Select-Object -First 1 | ForEach-Object { $_.FullName }
}
$Platform = Get-ChildItem "$SdkRoot\platforms" -Directory |
    Sort-Object Name -Descending | Select-Object -First 1 | ForEach-Object { $_.FullName }
$androidJar = Join-Path $Platform 'android.jar'

Write-Host "SDK       : $SdkRoot"
Write-Host "build-tools: $BuildTools"
Write-Host "platform  : $Platform"

$out = Join-Path $root 'out'
$gen = Join-Path $out 'gen'
if (Test-Path -LiteralPath $out) {
    $outputDir = Get-Item -LiteralPath $out -Force
    if ($outputDir.FullName -ne $out -or ($outputDir.Attributes -band [IO.FileAttributes]::ReparsePoint)) {
        throw "Unexpected build output directory: $($outputDir.FullName)"
    }
    Remove-Item -LiteralPath $outputDir.FullName -Recurse -Force
}
New-Item -ItemType Directory -Force -Path "$out\classes", "$out\dex", "$gen" | Out-Null

# 1) 资源编译 + 链接（同时生成 R.java）
Write-Host "[1/6] aapt2 compile + link"
& "$BuildTools\aapt2.exe" compile --dir "$root\res" -o "$out\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile 失败" }

& "$BuildTools\aapt2.exe" link -o "$out\base.apk" -I $androidJar `
    --manifest "$root\AndroidManifest.xml" `
    --java "$gen" `
    "$out\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败" }

# 2) Java -> class（含生成的 R.java）
$sources = @(Get-ChildItem "$root\src" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
$sources += @(Get-ChildItem $gen -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Write-Host "[2/6] javac ($($sources.Count) 个源文件)"
& javac -encoding UTF-8 -source 8 -target 8 -classpath $androidJar -d "$out\classes" @sources
if ($LASTEXITCODE -ne 0) { throw "javac 失败" }

# 3) class -> dex
Write-Host "[3/6] d8"
$classes = @(Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object { $_.FullName })
& java -cp "$BuildTools\lib\d8.jar" com.android.tools.r8.D8 --min-api 21 --lib $androidJar --output "$out\dex" @classes
if ($LASTEXITCODE -ne 0 -or -not (Test-Path "$out\dex\classes.dex")) { throw "d8 失败" }

# 4) 把 classes.dex 塞进 APK 根目录
Write-Host "[4/6] 打包 classes.dex"
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::Open("$out\base.apk", [IO.Compression.ZipArchiveMode]::Update)
[IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$out\dex\classes.dex", "classes.dex", [IO.Compression.CompressionLevel]::Optimal) | Out-Null
$zip.Dispose()

# 5) 对齐
Write-Host "[5/6] zipalign"
& "$BuildTools\zipalign.exe" -f -p 4 "$out\base.apk" "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败" }

# 6) 签名
Write-Host "[6/6] apksigner"
$ks = if ($KeyStore) { (Resolve-Path -LiteralPath $KeyStore).Path } else { Join-Path $root 'keystore.jks' }
if (-not (Test-Path $ks)) {
    & keytool -genkeypair -keystore $ks -alias tvkit -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass tvkit123 -keypass tvkit123 -dname "CN=Primelis, O=Personal, C=CN"
    if ($LASTEXITCODE -ne 0) { throw "生成 keystore 失败" }
}
& "$BuildTools\apksigner.bat" sign --ks $ks --ks-pass pass:tvkit123 --key-pass pass:tvkit123 `
    --ks-key-alias tvkit --out "$out\Primelis-TV.apk" "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner 失败" }
& "$BuildTools\apksigner.bat" verify --print-certs "$out\Primelis-TV.apk"
if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed" }

Write-Host "`n产物: $out\Primelis-TV.apk" -ForegroundColor Green
"{0:N1} MB" -f ((Get-Item "$out\Primelis-TV.apk").Length / 1MB)
