param([switch]$Offline)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$version = '8.9'
if (-not $env:JAVA_HOME) {
    $studioJava = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
    if (Test-Path "$studioJava\bin\java.exe") { $env:JAVA_HOME = $studioJava }
}
if (-not $env:ANDROID_HOME -and -not $env:ANDROID_SDK_ROOT -and -not (Test-Path 'local.properties')) {
    $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
    if (Test-Path $sdk) { $env:ANDROID_HOME = $sdk } else { throw 'Install Android Studio and Android SDK Platform 35 first.' }
}
$toolsDir = Join-Path $env:LOCALAPPDATA 'FlatScanBuild'
$gradle = Join-Path $toolsDir "gradle-$version\bin\gradle.bat"
if (-not (Test-Path $gradle)) {
    if ($Offline) { throw 'Gradle is not cached. Run once without -Offline.' }
    New-Item -ItemType Directory -Force $toolsDir | Out-Null
    $zip = Join-Path $toolsDir "gradle-$version-bin.zip"
    $url = "https://services.gradle.org/distributions/gradle-$version-bin.zip"
    Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing
    $sha = (Invoke-WebRequest -Uri "$url.sha256" -UseBasicParsing).Content.Trim()
    if ($sha -notmatch '^[a-fA-F0-9]{64}$' -or (Get-FileHash $zip -Algorithm SHA256).Hash -ne $sha) { throw 'Gradle checksum mismatch.' }
    Expand-Archive -Path $zip -DestinationPath $toolsDir -Force
    Remove-Item $zip
}
$opts = @(':app:assembleDebug','--no-daemon')
if ($Offline) { $opts += '--offline' }
& $gradle @opts
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed ($LASTEXITCODE)." }
Write-Host "APK: $PSScriptRoot\app\build\outputs\apk\debug\app-debug.apk"
