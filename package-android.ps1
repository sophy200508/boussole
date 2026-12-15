$ErrorActionPreference = 'Stop'
$taskProjectRoot = Join-Path $PSScriptRoot 'android-app'
$taskOutputRoot = Join-Path (Split-Path $PSScriptRoot -Parent) 'outputs'
$taskArchivePath = Join-Path $taskOutputRoot 'Boussole-Android-0.7.3-sources.zip'
$taskApkPath = Join-Path $taskOutputRoot 'Boussole-Android-0.7.3-essai.apk'
Copy-Item -LiteralPath (Join-Path $taskProjectRoot 'app/build/outputs/apk/debug/app-debug.apk') -Destination $taskApkPath -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$taskZipStream = [System.IO.File]::Open($taskArchivePath, [System.IO.FileMode]::Create)
$taskZip = [System.IO.Compression.ZipArchive]::new($taskZipStream, [System.IO.Compression.ZipArchiveMode]::Create)
$taskCount = 0
try {
    foreach ($taskFile in [System.IO.Directory]::EnumerateFiles($taskProjectRoot, '*', [System.IO.SearchOption]::AllDirectories)) {
        $taskRelative = [System.IO.Path]::GetRelativePath($taskProjectRoot, $taskFile).Replace('\','/')
        if ($taskRelative -match '(^|/)(build|\.gradle|\.idea|\.git)/' -or $taskRelative -eq 'local.properties' -or $taskRelative -match '\.(jks|keystore)$') { continue }
        [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, $taskFile, ('BoussoleAndroid/' + $taskRelative), [System.IO.Compression.CompressionLevel]::Optimal) | Out-Null
        $taskCount++
    }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, (Join-Path $PSScriptRoot 'android-jvm-tests/results.txt'), 'BoussoleAndroid/verification/crypto-results.txt') | Out-Null
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, (Join-Path $PSScriptRoot 'android-jvm-tests/CryptoJvmTest.java'), 'BoussoleAndroid/verification/CryptoJvmTest.java') | Out-Null
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, (Join-Path $PSScriptRoot 'android-jvm-tests/sync-results.txt'), 'BoussoleAndroid/verification/sync-results.txt') | Out-Null
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, (Join-Path $PSScriptRoot 'android-jvm-tests/SyncJvmTest.java'), 'BoussoleAndroid/verification/SyncJvmTest.java') | Out-Null
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, (Join-Path $PSScriptRoot 'android-jvm-tests/screen-time-results.txt'), 'BoussoleAndroid/verification/screen-time-results.txt') | Out-Null
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, (Join-Path $PSScriptRoot 'android-jvm-tests/ScreenTimeJvmTest.java'), 'BoussoleAndroid/verification/ScreenTimeJvmTest.java') | Out-Null
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, (Join-Path $PSScriptRoot 'android-jvm-tests/app-usage-results.txt'), 'BoussoleAndroid/verification/app-usage-results.txt') | Out-Null
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($taskZip, (Join-Path $PSScriptRoot 'android-jvm-tests/AppUsageJvmTest.java'), 'BoussoleAndroid/verification/AppUsageJvmTest.java') | Out-Null
} finally { $taskZip.Dispose(); $taskZipStream.Dispose() }
Get-Item -LiteralPath $taskApkPath,$taskArchivePath | Select-Object Name,Length
Get-FileHash -LiteralPath $taskApkPath,$taskArchivePath -Algorithm SHA256 | Select-Object Path,Hash
Write-Output ('Source files packaged: ' + $taskCount)
