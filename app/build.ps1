# Builds Vantage without Android Studio or Gradle (JDK 17, build-tools 34, platform android-34).
# Usage (PowerShell, from this folder):   .\build.ps1 -VersionCode 1 -VersionName 0.1
# Signs with your key if you give -KeyStore and -KsPass (alias "vantage"), else with a throwaway test key.
# An app signed with one key cannot update an app signed with another.
param(
  [Parameter(Mandatory=$true)][int]$VersionCode,
  [Parameter(Mandatory=$true)][string]$VersionName,
  [string]$KeyStore,
  [string]$KsPass,
  [string]$Sdk = "$env:USERPROFILE\Android\Sdk",
  [string]$Jdk = "C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot\bin"
)
# Exit codes are checked after each tool (tools write notes to stderr, which "Stop" would treat as failure)
$ErrorActionPreference = "Continue"
$root = $PSScriptRoot
Set-Location $root
$bt = "$Sdk\build-tools\34.0.0"
$jar = "$Sdk\platforms\android-34\android.jar"
$b = Join-Path $root "build"
if (Test-Path $b) { Remove-Item -Recurse -Force $b -ErrorAction Stop }
New-Item -ItemType Directory -Force "$b\gen","$b\classes","$b\dex","$b\test" | Out-Null

& "$Jdk\javac.exe" -encoding UTF-8 -d "$b\test" src\app\vantage\Maths.java src\app\vantage\Looks.java test\Check.java; if ($LASTEXITCODE) { throw "javac test" }
& "$Jdk\java.exe" -cp "$b\test" app.vantage.Check; if ($LASTEXITCODE) { throw "checks failed" }

& "$bt\aapt2.exe" compile --dir res -o "$b\res.zip"; if ($LASTEXITCODE) { throw "aapt2 compile" }
& "$bt\aapt2.exe" link -o "$b\base.apk" -I $jar --manifest AndroidManifest.xml --java "$b\gen" "$b\res.zip" -A assets `
  --min-sdk-version 30 --target-sdk-version 34 --version-code $VersionCode --version-name $VersionName
if ($LASTEXITCODE) { throw "aapt2 link" }

$srcs = Get-ChildItem -Recurse -Filter *.java src, "$b\gen" | ForEach-Object { $_.FullName }
& "$Jdk\javac.exe" -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 -bootclasspath $jar -classpath "$bt\core-lambda-stubs.jar;libs\ort\classes.jar" -d "$b\classes" $srcs
if ($LASTEXITCODE) { throw "javac" }
& "$Jdk\jar.exe" cf "$b\classes.jar" -C "$b\classes" .
if ($LASTEXITCODE) { throw "jar" }
& "$bt\d8.bat" --release --min-api 30 --lib $jar --output "$b\dex" "$b\classes.jar" libs\ort\classes.jar
if ($LASTEXITCODE) { throw "d8" }

Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem
$z = [System.IO.Compression.ZipFile]::Open("$b\base.apk", "Update")
[System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, "$b\dex\classes.dex", "classes.dex", "Optimal") | Out-Null
foreach ($so in Get-ChildItem libs\ort\jni\arm64-v8a\*.so) {
  [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($z, $so.FullName, "lib/arm64-v8a/$($so.Name)", "Optimal") | Out-Null
}
$z.Dispose()

& "$bt\zipalign.exe" -f -p 4 "$b\base.apk" "$b\aligned.apk"; if ($LASTEXITCODE) { throw "zipalign" }
if (-not $KeyStore) {
  $KeyStore = "$root\test-key.jks"; $KsPass = "android"
  if (-not (Test-Path $KeyStore)) {
    & "$Jdk\keytool.exe" -genkeypair -keystore $KeyStore -alias vantage -storepass $KsPass -keypass $KsPass -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Vantage test"
    if ($LASTEXITCODE) { throw "keytool" }
  }
}
$out = Join-Path $root "Vantage_v$VersionName.apk"
& "$Jdk\java.exe" -jar "$bt\lib\apksigner.jar" sign --ks $KeyStore --ks-key-alias vantage `
  --ks-pass "pass:$KsPass" --out $out "$b\aligned.apk"
if ($LASTEXITCODE) { throw "apksigner" }
& "$Jdk\java.exe" -jar "$bt\lib\apksigner.jar" verify $out
if ($LASTEXITCODE) { throw "verify" }
Remove-Item -Recurse -Force $b
Write-Host "Built $out"
