# SPDX-License-Identifier: GPL-3.0-or-later
# 适配对象：a709560839/StatusBarMonitor（作者 jj, GPLv3）
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$bt="$env:ANDROID_HOME\build-tools\34.0.0"
$android="$env:ANDROID_HOME\platforms\android-34\android.jar"
$api=$env:XPOSED_API
if (!$api) { $api=(Get-ChildItem "$HOME\.gradle\caches\modules-2\files-2.1\de.robv.android.xposed\api\82" -Filter api-82.jar -Recurse | Select-Object -First 1).FullName }
if (!$api) { throw 'Set XPOSED_API to your Xposed api-82.jar path' }
$build=Join-Path $PSScriptRoot 'build'
New-Item -ItemType Directory -Force "$build\classes" | Out-Null
function Test-BuildStatus { if ($LASTEXITCODE -ne 0) {throw "Build failed ($LASTEXITCODE)"} }
& "$bt\aapt2.exe" compile --dir res -o "$build\res.zip"
Test-BuildStatus
& "$bt\aapt2.exe" link -o "$build\base.apk" --manifest AndroidManifest.xml -I $android -A assets "$build\res.zip"
Test-BuildStatus
javac --release 8 -encoding UTF-8 -cp "$android;$api" -d "$build\classes" Fix.java
Test-BuildStatus
jar cf "$build\code.jar" -C "$build\classes" .
Test-BuildStatus
& "$bt\d8.bat" --lib $android --classpath $api --min-api 31 --output $build "$build\code.jar"
Test-BuildStatus
jar uf "$build\base.apk" -C $build classes.dex
Test-BuildStatus
& "$bt\zipalign.exe" -f 4 "$build\base.apk" "$build\aligned.apk"
Test-BuildStatus
if (!(Test-Path "$build\local.p12")) {
  $pw=[guid]::NewGuid().ToString('N')
  $pw | Set-Content "$build\local.pass" -Encoding ascii
  keytool -genkeypair -keystore "$build\local.p12" -alias sbmfix -storepass:file "$build\local.pass" -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=OPD2413 Local Monitor Fix'
  Test-BuildStatus
}
& "$bt\apksigner.bat" sign --ks "$build\local.p12" --ks-pass "file:$build\local.pass" --out "$build\OPD2413-SBM-Fix.apk" "$build\aligned.apk"
Test-BuildStatus
& "$bt\apksigner.bat" verify --verbose "$build\OPD2413-SBM-Fix.apk"
Test-BuildStatus
