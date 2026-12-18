# Compile the optional OpenXR path of the single mirror. No network or device access.
[CmdletBinding()]
param([string]$NdkRoot = $env:ANDROID_NDK_HOME)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
# Gradle may inherit PowerShell 7's module path while launching Windows PowerShell.
$env:PSModulePath = "$PSHOME\Modules;" + $env:PSModulePath
function Get-MirrorSourceDigest([string]$filePath) {
    $hasher = [Security.Cryptography.SHA256]::Create()
    $stream = [IO.File]::OpenRead($filePath)
    try { return [BitConverter]::ToString($hasher.ComputeHash($stream)).Replace('-','') }
    finally { $stream.Dispose(); $hasher.Dispose() }
}
$project = Split-Path -Path $PSScriptRoot -Parent
$archive = Join-Path $project 'app\libs\openxr_loader_for_android-1.1.65.aar'
$expected = 'A298C326085B09181C85235FB04D37510939BD30938ED4322C093C09780E8643'
if ((Get-MirrorSourceDigest $archive) -ne $expected) {
    throw 'The Khronos OpenXR loader AAR differs from the pinned release.'
}
$sources = Join-Path $project 'app\src\main\cpp'
$output = Join-Path $project 'app\src\main\jniLibs\arm64-v8a'
$work = Join-Path $project 'app\build\mirror-native'
$inputFiles = @(Get-ChildItem -LiteralPath $sources -File | Where-Object Extension -In '.cpp','.h' | Sort-Object Name)
if ($inputFiles.Count -eq 0) { throw 'Missing mirror sources' }
$signature = @($expected, (Get-MirrorSourceDigest $PSCommandPath))
foreach ($file in $inputFiles) {
    $signature += $file.Name + '=' + (Get-MirrorSourceDigest $file.FullName)
}
$signaturePath = Join-Path $project 'app\libs\mirror-arm64.sha256'
$binary = Join-Path $output 'libnaimirror.so'
if ((Test-Path -LiteralPath $signaturePath) -and (Test-Path -LiteralPath $binary)) {
    $previous = @(Get-Content -LiteralPath $signaturePath)
    $actual = $signature + (Get-MirrorSourceDigest $binary)
    if (($actual -join ',') -ceq ($previous -join ',')) { return }
}
$roots = @($NdkRoot, $env:ANDROID_NDK_ROOT, (Join-Path $project '.scratch\ndk-tools\android-ndk-r28c'))
foreach ($sdk in @($env:ANDROID_SDK_ROOT, $env:ANDROID_HOME, (Join-Path $env:LOCALAPPDATA 'Android\Sdk'))) {
    if ($sdk) { $roots += Join-Path $sdk 'ndk\28.2.13676358' }
}
$toolchain = $null
foreach ($root in $roots) {
    if (-not $root) { continue }
    $candidate = Join-Path $root 'toolchains\llvm\prebuilt\windows-x86_64'
    if (Test-Path -LiteralPath (Join-Path $candidate 'bin\clang++.exe')) { $toolchain = $candidate; break }
}
if (-not $toolchain) { throw 'Set ANDROID_NDK_HOME to the Android NDK r28c directory to rebuild libnaimirror.so.' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$null = New-Item -ItemType Directory -Path (Join-Path $work 'include\openxr'),$output -Force
$zip = [IO.Compression.ZipFile]::OpenRead($archive)
try {
    foreach ($file in 'openxr.h','openxr_platform.h','openxr_platform_defines.h') {
        $entry = $zip.GetEntry("prefab/modules/headers/include/openxr/$file")
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, (Join-Path $work "include\openxr\$file"), $true)
    }
    $entry = $zip.GetEntry('jni/arm64-v8a/libopenxr_loader.so')
    [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, (Join-Path $work 'libopenxr_loader.so'), $true)
} finally { $zip.Dispose() }
$cpp = @($inputFiles | Where-Object Extension -EQ '.cpp' | ForEach-Object FullName)
$built = Join-Path $work 'libnaimirror.so'
$flags = @('--target=aarch64-linux-android35', "--sysroot=$toolchain\sysroot", '-std=c++17',
    '-O2', '-fPIC', '-fvisibility=hidden', '-fvisibility-inlines-hidden', '-shared', '-static-libstdc++',
    '-Wall', '-Wextra', '-Wno-missing-field-initializers', '-Wl,--no-undefined', '-Wl,--exclude-libs,ALL',
    '-Wl,-z,max-page-size=16384', '-Wl,-soname,libnaimirror.so', '-Wl,--build-id=sha1', '-Wl,--strip-all',
    "-I$work\include", "-L$work")
& (Join-Path $toolchain 'bin\clang++.exe') @flags @cpp -lopenxr_loader -lEGL -lGLESv3 -llog -landroid -ldl -o $built
if ($LASTEXITCODE -ne 0) { throw 'OpenXR mirror compilation failed.' }
Copy-Item -LiteralPath $built -Destination $binary -Force
$signature += (Get-MirrorSourceDigest $binary)
Set-Content -LiteralPath $signaturePath -Value $signature -Encoding ASCII
