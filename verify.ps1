# Use a temporary ASCII directory for the Gradle test worker on GBK Windows hosts.
$ErrorActionPreference='Stop'
$original=$PSScriptRoot
$tempPath=Join-Path $env:TEMP ('NaiQuanTests-'+[guid]::NewGuid().ToString('N'))
if ($original -match '[^\x00-\x7F]') {
    New-Item -ItemType Junction -Path $tempPath -Target $original | Out-Null
    $source=$tempPath
} else { $source=$original }
Push-Location -LiteralPath $source
try {
    & .\gradlew.bat --offline --console=plain :app:testDebugUnitTest
    if($LASTEXITCODE){ throw "Tests failed ($LASTEXITCODE)" }
} finally {
    Pop-Location
    if ($source -eq $tempPath) {
        $link=Get-Item -LiteralPath $tempPath
        if($link.LinkType -eq 'Junction' -and $link.Target -eq $original) {
            [System.IO.Directory]::Delete($tempPath)
        }
    }
}
