<#
  墨阅 Android 构建脚本（离线工具链：aapt2 -> javac -> d8 -> zipalign -> apksigner）

  用法：
    .\build.ps1                 # 构建 release APK 到 dist\moyue-reader-v1.2.0.apk
    .\build.ps1 -Mode debug     # 构建 debug 签名版本（用于本地开发安装）
    .\build.ps1 -Mode debug -Install
#>
param(
  [string]$Sdk = 'C:\Android\Sdk',
  [string]$Jdk = 'C:\Android\jdk17-extract\jdk17.0.21_1',
  [ValidateSet('debug', 'release')]
  [string]$Mode = 'release',
  [switch]$Install
)

# 说明：Windows PowerShell 5 会把原生程序写到 stderr 的普通提示（如 javac 的过时 API 说明）
# 当成终止错误，因此这里用 Continue，所有关键步骤都显式检查 $LASTEXITCODE 并 throw。
$ErrorActionPreference = 'Continue'
$root = $PSScriptRoot
$appDir = Join-Path $root 'app'
$buildDir = Join-Path $root 'build'
$distDir = Join-Path $root 'dist'
$bt = Join-Path $Sdk 'build-tools\34.0.0'
$androidJar = Join-Path $Sdk 'platforms\android-34\android.jar'
$www = Join-Path $appDir 'assets\www'

if (-not (Test-Path $androidJar)) { throw "找不到 android.jar：$androidJar" }
if (-not (Test-Path (Join-Path $bt 'aapt2.exe'))) { throw "找不到 build-tools：$bt" }
if (-not (Test-Path (Join-Path $Jdk 'bin\javac.exe'))) { throw "找不到 JDK：$Jdk" }
foreach ($f in 'index.html', 'css\app.css', 'css\reader.css', 'js\icons.js', 'js\app.js', 'js\reader.js') {
  if (-not (Test-Path (Join-Path $www $f))) { throw "前端资源缺失：$f" }
}
$env:JAVA_HOME = $Jdk
$env:PATH = "$Jdk\bin;$env:PATH"

$aapt2 = Join-Path $bt 'aapt2.exe'
$javac = Join-Path $Jdk 'bin\javac.exe'
$keytool = Join-Path $Jdk 'bin\keytool.exe'
$d8 = Join-Path $bt 'd8.bat'
$zipalign = Join-Path $bt 'zipalign.exe'
$apksigner = Join-Path $bt 'apksigner.bat'

Write-Host "[1/6] 清理并编译资源 ($Mode) ..." -ForegroundColor Cyan
if (Test-Path $buildDir) { Remove-Item $buildDir -Recurse -Force }
New-Item -ItemType Directory -Force $buildDir, $distDir | Out-Null
New-Item -ItemType Directory -Force (Join-Path $buildDir 'gen'), (Join-Path $buildDir 'dex'), (Join-Path $buildDir 'classes') | Out-Null

Push-Location $appDir
try {
  & $aapt2 compile --dir 'res' -o '..\build\res.zip'
  if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }
  $linkArgs = @(
    'link', '-o', '..\build\base.apk', '-I', $androidJar,
    '--manifest', 'AndroidManifest.xml', '-R', '..\build\res.zip',
    '--java', '..\build\gen', '--auto-add-overlay'
  )
  if ($Mode -eq 'debug') { $linkArgs += '--debug-mode' }
  & $aapt2 @linkArgs
  if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }
} finally { Pop-Location }

Write-Host '[2/6] 编译 Java ...' -ForegroundColor Cyan
Push-Location $appDir
try {
  $srcList = @(Get-ChildItem 'src' -Recurse -Filter *.java | ForEach-Object { 'src\' + ($_.FullName.Substring((Resolve-Path 'src').Path.Length + 1)) })
  $genList = @(Get-ChildItem '..\build\gen' -Recurse -Filter *.java | ForEach-Object { '..\build\gen\' + ($_.FullName.Substring((Resolve-Path '..\build\gen').Path.Length + 1)) })
  $all = $srcList + $genList
  if ($all.Count -eq 0) { throw '没有找到 Java 源文件' }
  $javacLog = '..\build\javac.log'
  & $javac -encoding UTF-8 --release 8 -nowarn -classpath $androidJar -d '..\build\classes' $all 2> $javacLog
  if ($LASTEXITCODE -ne 0) { Get-Content $javacLog -ErrorAction SilentlyContinue | Select-Object -Last 20; throw 'javac failed' }
} finally { Pop-Location }

Write-Host '[3/6] d8 生成 dex ...' -ForegroundColor Cyan
Push-Location $appDir
try {
  $classes = @(Get-ChildItem '..\build\classes' -Recurse -Filter *.class | ForEach-Object {
    '..\build\classes\' + ($_.FullName.Substring((Resolve-Path '..\build\classes').Path.Length + 1))
  })
  if ($Mode -eq 'release') {
    & $d8 --release --lib $androidJar --min-api 24 --output '..\build\dex' $classes
  } else {
    & $d8 --debug --lib $androidJar --min-api 24 --output '..\build\dex' $classes
  }
  if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }
} finally { Pop-Location }

Write-Host '[4/6] 打包 dex 与前端资源 ...' -ForegroundColor Cyan
$apkPath = Join-Path $buildDir 'base.apk'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Add-BytesToZip($zip, [string]$entryName, [byte[]]$bytes) {
  $existing = $zip.GetEntry($entryName)
  if ($existing) { $existing.Delete() }
  $entry = $zip.CreateEntry($entryName, [System.IO.Compression.CompressionLevel]::Optimal)
  $stream = $entry.Open()
  try { $stream.Write($bytes, 0, $bytes.Length) } finally { $stream.Dispose() }
}

$zip = [System.IO.Compression.ZipFile]::Open($apkPath, 'Update')
try {
  # 清理 aapt2 可能误加的反斜杠条目
  $bad = @($zip.Entries | Where-Object { $_.FullName.Contains('\') })
  foreach ($entry in $bad) {
    $newName = $entry.FullName -replace '\\', '/'
    $ms = New-Object System.IO.MemoryStream
    $es = $entry.Open()
    try { $es.CopyTo($ms) } finally { $es.Dispose() }
    $bytes = $ms.ToArray()
    $entry.Delete()
    Add-BytesToZip $zip $newName $bytes
  }

  $dex = Join-Path $buildDir 'dex\classes.dex'
  if (-not (Test-Path $dex)) { throw 'd8 未生成 classes.dex' }
  Add-BytesToZip $zip 'classes.dex' ([System.IO.File]::ReadAllBytes($dex))

  # 将 assets/www 写入 APK（统一使用正斜杠）
  $wwwRoot = (Resolve-Path $www).Path
  $assetFiles = Get-ChildItem $wwwRoot -Recurse -File
  foreach ($f in $assetFiles) {
    $rel = $f.FullName.Substring($wwwRoot.Length + 1) -replace '\\', '/'
    if ($rel -match '(^|/)\.') { continue }
    Add-BytesToZip $zip ('assets/www/' + $rel) ([System.IO.File]::ReadAllBytes($f.FullName))
  }
  Write-Host ("  写入 assets/www 文件数：" + $assetFiles.Count)
} finally { $zip.Dispose() }

Write-Host '[5/6] 对齐 / 签名 ...' -ForegroundColor Cyan
Push-Location $buildDir
try {
  & $zipalign -f 4 'base.apk' 'aligned.apk'
  if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

  $ksDir = Join-Path $root 'keystore'
  $ks = Join-Path $ksDir 'moyue.keystore'
  $ksAlias = if ($env:MOYUE_KEY_ALIAS) { $env:MOYUE_KEY_ALIAS } else { 'moyue' }
  $ksPass = $env:MOYUE_KEYSTORE_PASS
  $keyPass = $env:MOYUE_KEY_PASS
  $signCfg = Join-Path $ksDir 'signing.properties'
  if (Test-Path $signCfg) {
    foreach ($line in Get-Content $signCfg -Encoding UTF8) {
      $t = $line.Trim()
      if ($t -match '^alias\s*=\s*(.+)$') { $ksAlias = $Matches[1].Trim() }
      elseif ($t -match '^storePass\s*=\s*(.+)$') { $ksPass = $Matches[1].Trim() }
      elseif ($t -match '^keyPass\s*=\s*(.+)$') { $keyPass = $Matches[1].Trim() }
    }
  }
  if (-not $keyPass) { $keyPass = $ksPass }
  if (-not (Test-Path $ks) -or -not $ksPass) {
    throw '缺少签名密钥或口令：请将 keystore/moyue.keystore 放入 keystore 目录，并在 keystore/signing.properties 或环境变量 MOYUE_KEYSTORE_PASS / MOYUE_KEY_ALIAS / MOYUE_KEY_PASS 中配置；keystore 与 signing.properties 不要提交到仓库。'
  }

  $outName = if ($Mode -eq 'debug') { 'moyue-debug.apk' } else { 'moyue-reader-v1.2.0.apk' }
  $outApk = Join-Path $distDir $outName
  if (Test-Path $outApk) { Remove-Item $outApk -Force }
  & $apksigner sign --ks $ks --ks-key-alias $ksAlias `
    --ks-pass "pass:$ksPass" --key-pass "pass:$keyPass" `
    --out $outApk 'aligned.apk'
  if ($LASTEXITCODE -ne 0) { throw 'apksigner sign failed' }

  & $apksigner verify --print-certs $outApk | Select-Object -First 4
} finally { Pop-Location }

Write-Host '[6/6] 完成 ...' -ForegroundColor Cyan
$size = [math]::Round((Get-Item $outApk).Length / 1MB, 2)
$sha = (Get-FileHash $outApk -Algorithm SHA256).Hash.Substring(0, 16)
Write-Host "APK：$outApk  ($size MB, sha256 $sha...)" -ForegroundColor Green

if ($Install) {
  $adb = Join-Path $Sdk 'platform-tools\adb.exe'
  & $adb install -r $outApk
  if ($LASTEXITCODE -ne 0) { throw 'adb install failed（检查手机是否已授权 USB 调试）' }
  Write-Host '已安装到设备' -ForegroundColor Green
}
