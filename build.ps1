param(
    [switch]$Release,
    [string]$Keystore = "",
    [string]$KeystorePass = "",
    [string]$KeyAlias = ""
)

$ErrorActionPreference = "Stop"
$ProjectDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $ProjectDir

# Locate JDK 17+
function Find-Jdk {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    $roots = @(
        "C:\Program Files\Eclipse Adoptium",
        "C:\Program Files\Microsoft",
        "C:\Program Files\Java",
        "C:\Program Files\Zulu",
        "C:\Program Files\Amazon Corretto"
    )
    foreach ($r in $roots) {
        if (Test-Path $r) {
            Get-ChildItem $r -Directory | Sort-Object Name -Descending | ForEach-Object {
                $candidates += $_.FullName
            }
        }
    }
    foreach ($c in $candidates) {
        $javac = Join-Path $c "bin\javac.exe"
        if (Test-Path $javac) {
            return $c
        }
    }
    throw "JDK 17+ (javac.exe) not found. Install Temurin JDK 17+ or set JAVA_HOME."
}

# Locate Android SDK
function Find-AndroidSdk {
    $candidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA "Android\Sdk"), "C:\Android\Sdk") | Where-Object { $_ -and (Test-Path $_) }
    $candidates = @($candidates)
    if ($candidates.Count -eq 0) {
        throw "Android SDK not found. Run: android sdk install platforms/android-35 build-tools/35.0.0 platform-tools"
    }
    return $candidates[0]
}

$JdkHome = Find-Jdk
$SdkRoot = Find-AndroidSdk

$BuildToolsDir = Get-ChildItem (Join-Path $SdkRoot "build-tools") -Directory | Sort-Object Name -Descending | Select-Object -First 1
if (-not $BuildToolsDir) { throw "No build-tools found in $SdkRoot\build-tools" }

$PlatformDir = Get-ChildItem (Join-Path $SdkRoot "platforms") -Directory | Where-Object { $_.Name -match "^android-(3[4-9]|[4-9]\d)$" } | Sort-Object Name -Descending | Select-Object -First 1
if (-not $PlatformDir) {
    $PlatformDir = Get-ChildItem (Join-Path $SdkRoot "platforms") -Directory | Sort-Object Name -Descending | Select-Object -First 1
}
if (-not $PlatformDir) { throw "No android platform found in $SdkRoot\platforms" }

$Javac = Join-Path $JdkHome "bin\javac.exe"
$Keytool = Join-Path $JdkHome "bin\keytool.exe"
$Aapt2 = Join-Path $BuildToolsDir.FullName "aapt2.exe"
$D8 = Join-Path $BuildToolsDir.FullName "d8.bat"
$Zipalign = Join-Path $BuildToolsDir.FullName "zipalign.exe"
$Apksigner = Join-Path $BuildToolsDir.FullName "apksigner.bat"
$AndroidJar = Join-Path $PlatformDir.FullName "android.jar"

Write-Host "JDK:         $JdkHome"
Write-Host "Build-Tools: $($BuildToolsDir.FullName)"
Write-Host "Platform:    $($PlatformDir.FullName)"

$BuildDir = Join-Path $ProjectDir "build"
$GenDir = Join-Path $BuildDir "gen"
$ObjDir = Join-Path $BuildDir "obj"
$ResFlat = Join-Path $BuildDir "res.zip"
$DexDir = Join-Path $BuildDir "dex"
$UnalignedApk = Join-Path $BuildDir "airtv-unaligned.apk"
$AlignedApk = Join-Path $BuildDir "airtv-aligned.apk"
$FinalApk = Join-Path $BuildDir "airtv-launcher.apk"

if (Test-Path $BuildDir) { Remove-Item $BuildDir -Recurse -Force }
New-Item -ItemType Directory -Path $GenDir, $ObjDir, $DexDir | Out-Null

# Ensure Java 17 is on PATH for d8.bat / apksigner.bat
$env:JAVA_HOME = $JdkHome
$env:PATH = "$(Join-Path $JdkHome 'bin');$env:PATH"

Write-Host "[1/5] Compiling resources with aapt2..."
& $Aapt2 compile --dir (Join-Path $ProjectDir "res") -o $ResFlat
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

Write-Host "[2/5] Linking resources & generating R.java..."
$AssetsDir = Join-Path $ProjectDir "assets"
$LinkArgs = @(
    "link",
    "-I", $AndroidJar,
    "--manifest", (Join-Path $ProjectDir "AndroidManifest.xml"),
    "--java", $GenDir,
    "--min-sdk-version", "26",
    "--target-sdk-version", "35",
    "--version-code", "13",
    "--version-name", "6.0.1",
    "-o", $UnalignedApk
)
if (Test-Path $AssetsDir) { $LinkArgs += @("-A", $AssetsDir) }
$LinkArgs += $ResFlat
& $Aapt2 @LinkArgs
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/5] Compiling Java sources..."
$JavaFiles = @(Get-ChildItem (Join-Path $ProjectDir "src") -Filter "*.java" -Recurse | ForEach-Object { $_.FullName })
$JavaFiles += @(Get-ChildItem $GenDir -Filter "*.java" -Recurse | ForEach-Object { $_.FullName })
$SourcesList = Join-Path $BuildDir "sources.txt"
$JavaFiles | Set-Content -Path $SourcesList -Encoding ASCII

$JavacFlags = @("--release", "11", "-encoding", "UTF-8", "-cp", $AndroidJar, "-d", $ObjDir, "-Xlint:deprecation", "@$SourcesList")
if ($Release) {
    $JavacFlags = @("-g:none") + $JavacFlags
}
& $Javac @JavacFlags
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

Write-Host "[4/5] Dexing bytecode with d8 (min-api 26)..."
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$ClassesJar = Join-Path $BuildDir "classes.jar"
[System.IO.Compression.ZipFile]::CreateFromDirectory($ObjDir, $ClassesJar)
$D8Args = @("--min-api", "26", "--lib", $AndroidJar, "--output", $DexDir)
if ($Release) { $D8Args += "--release" }
$D8Args += $ClassesJar
& $D8 @D8Args
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Write-Host "[5/5] Packaging, aligning, and signing APK..."
$Zip = [System.IO.Compression.ZipFile]::Open($UnalignedApk, [System.IO.Compression.ZipArchiveMode]::Update)
try {
    Get-ChildItem $DexDir -Filter "*.dex" | ForEach-Object {
        $existing = $Zip.GetEntry($_.Name)
        if ($existing) { $existing.Delete() }
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($Zip, $_.FullName, $_.Name, [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
} finally {
    $Zip.Dispose()
}

& $Zipalign -f -p 4 $UnalignedApk $AlignedApk
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

$DebugKeystore = Join-Path $env:USERPROFILE ".android\debug.keystore"
$ReleaseKeystore = Join-Path $ProjectDir "keystore\airtv-release.jks"
$ReleasePassFile = Join-Path $ProjectDir "keystore\keystore.pass"

if ($Keystore -and (Test-Path $Keystore)) {
    & $Apksigner sign --ks $Keystore --ks-pass "pass:$KeystorePass" --ks-key-alias $KeyAlias --out $FinalApk $AlignedApk
} elseif ($Release -and (Test-Path $ReleaseKeystore) -and (Test-Path $ReleasePassFile)) {
    $rkPass = (Get-Content $ReleasePassFile -Raw).Trim()
    & $Apksigner sign --ks $ReleaseKeystore --ks-pass "pass:$rkPass" --ks-key-alias "airtv" --key-pass "pass:$rkPass" --out $FinalApk $AlignedApk
} else {
    if (-not (Test-Path $DebugKeystore)) {
        New-Item -ItemType Directory -Path (Split-Path $DebugKeystore) -Force | Out-Null
        & $Keytool -genkey -v -keystore $DebugKeystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=AirTV Debug,O=AirTV,C=RU"
    }
    & $Apksigner sign --ks $DebugKeystore --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android --out $FinalApk $AlignedApk
}
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

& $Apksigner verify --print-certs $FinalApk | Out-Null
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

$SizeKB = [math]::Round((Get-Item $FinalApk).Length / 1024, 1)
Write-Host ""
Write-Host "BUILD SUCCEEDED: $FinalApk ($SizeKB KB)" -ForegroundColor Green
