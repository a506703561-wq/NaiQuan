#Requires -Version 7.2
[CmdletBinding(DefaultParameterSetName='Build')]
param(
    [Parameter(ParameterSetName='Build')][switch]$SkipCompile,
    [Parameter(ParameterSetName='Build')][switch]$NoZip,
    [Parameter(ParameterSetName='Archive',Mandatory)][switch]$ZipOnly,
    [switch]$TestProfile
)
$ErrorActionPreference = 'Stop'
$pc = Split-Path -Parent $PSScriptRoot
$meta = Get-Content -LiteralPath "$pc/package.json" -Raw -Encoding utf8 | ConvertFrom-Json
$version = $meta.version
if ($version -notmatch '^\d+\.\d+\.\d+$') { throw "Bad PC version: $version" }
$tag = if ($TestProfile) { '-test' } else { '' }
$title = if ($TestProfile) { '奶拳测试版' } else { '奶拳' }
$launcher = "$title.exe"
$name = "NaiQuan-PC-$version$tag-win-x64"
$out = "$pc/dist/$name"
$list = "$pc/build/$name.files"
$entries = [Collections.Generic.List[string]]::new()
$app = 'resources/app'
$seed = 'build/seed/profile.properties'
if (!$TestProfile -and (Test-Path -LiteralPath "$out/$app/$seed")) {
    throw 'Unexpected test profile in production directory. Use a clean staging directory.'
}

function Copy-ChangedFile([string]$Source, [string]$Destination) {
    $src = Get-Item -LiteralPath $Source
    $dst = [IO.FileInfo]::new($Destination)
    if ($dst.Exists -and $dst.Length -eq $src.Length -and $dst.LastWriteTimeUtc -eq $src.LastWriteTimeUtc) { return }
    $null = [IO.Directory]::CreateDirectory($dst.DirectoryName)
    [IO.File]::Copy($src.FullName, $dst.FullName, $true)
}

function Add-PackageFile([string]$Source, [string]$Relative) {
    Copy-ChangedFile $Source "$out/$Relative"
    $entries.Add($Relative)
}

function Add-PackageTree([string]$Source, [string]$Relative, [switch]$Asset) {
    $base = (Get-Item -LiteralPath $Source).FullName
    foreach ($file in Get-ChildItem -LiteralPath $base -File -Recurse) {
        $path = [IO.Path]::GetRelativePath($base,$file.FullName).Replace('\','/')
        if ($Asset) { Copy-ChangedFile $file.FullName "$pc/$Relative/$path" }
        Add-PackageFile $file.FullName "$app/$Relative/$path"
    }
}

# Store several lossless PNG sizes in the ICO container for Explorer and the taskbar.
function Write-LauncherIcon([string]$Png, [string]$Ico) {
    Add-Type -AssemblyName System.Drawing
    $sizes = @(16,24,32,48,64,128,256)
    $image = [Drawing.Image]::FromFile($Png)
    $writer = [IO.BinaryWriter]::new([IO.File]::Create($Ico))
    try {
        $writer.Write([uint16]0)
        $writer.Write([uint16]1)
        $writer.Write([uint16]$sizes.Count)
        $offset = 6 + $sizes.Count * 16
        foreach ($n in $sizes) {
            $bitmap = [Drawing.Bitmap]::new($n,$n)
            $graphics = [Drawing.Graphics]::FromImage($bitmap)
            $buffer = [IO.MemoryStream]::new()
            try {
                $graphics.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
                $graphics.PixelOffsetMode = [Drawing.Drawing2D.PixelOffsetMode]::HighQuality
                $graphics.DrawImage($image,0,0,$n,$n)
                $bitmap.Save($buffer,[Drawing.Imaging.ImageFormat]::Png)
                $writer.Write([byte]($n % 256))
                $writer.Write([byte]($n % 256))
                $writer.Write([uint16]0)
                $writer.Write([uint16]1)
                $writer.Write([uint16]32)
                $writer.Write([uint32]$buffer.Length)
                $writer.Write([uint32]$offset)
                $next = $writer.BaseStream.Position
                $writer.BaseStream.Position = $offset
                $writer.Write($buffer.ToArray())
                $offset += $buffer.Length
                $writer.BaseStream.Position = $next
            } finally { $buffer.Dispose(); $graphics.Dispose(); $bitmap.Dispose() }
        }
    } finally { $writer.Dispose(); $image.Dispose() }
}

if (!$ZipOnly) {
    if (!$IsWindows -or [Runtime.InteropServices.RuntimeInformation]::OSArchitecture -ne 'X64') {
        throw 'Build on x64 Windows with PowerShell 7.2+, Node.js, and a 64-bit JDK 21.'
    }
    $electron = "$pc/node_modules/electron/dist"
    $editor = "$pc/node_modules/rcedit/bin/rcedit-x64.exe"
    if (!(Test-Path "$electron/electron.exe") -or !(Test-Path $editor)) { throw 'Run npm ci in pc/ first.' }
    if (!$SkipCompile) { & "$PSScriptRoot/compile.ps1" }
    if (!(Test-Path "$pc/runtime/bin/java.exe")) {
        & jlink --add-modules java.base --no-header-files --no-man-pages --strip-debug --compress=zip-6 --output "$pc/runtime"
        if ($LASTEXITCODE) { throw 'jlink failed' }
    }
    foreach ($file in 'main.cjs','preload.cjs','package.json','tools/verify.cjs','build/game.jar','build/kotlin-stdlib.jar') {
        Add-PackageFile "$pc/$file" "$app/$file"
    }
    if ($TestProfile) {
        Add-PackageFile "$pc/$seed" "$app/$seed"
        Add-PackageFile "$pc/测试版说明.txt" '测试版说明.txt'
    }
    Add-PackageTree "$pc/ui" 'ui'
    # The optional camera feature is entirely local, including the model and WASM runtime.
    $model = 'body/pose_landmarker_full.task'
    if ((Get-FileHash -LiteralPath "$pc/$model").Hash -ne '4eaa5eb7a98365221087693fcc286334cf0858e2eb6e15b506aa4a7ecdcec4ad') {
        throw 'Unexpected pose landmark model'
    }
    Add-PackageFile "$pc/$model" "$app/$model"
    $vision = 'node_modules/@mediapipe/tasks-vision'
    foreach ($file in 'LICENSE','NOTICE','vision_bundle.mjs','wasm/vision_wasm_module_internal.js','wasm/vision_wasm_module_internal.wasm') {
        Add-PackageFile "$pc/$vision/$file" "$app/$vision/$file"
    }
    Add-PackageFile "$pc/docs/body.md" 'licenses/body.md'
    Add-PackageTree "$pc/runtime" 'runtime'
    $android = "$pc/../app/src/main"
    foreach ($dir in 'arena','frog') { Add-PackageTree "$android/assets/$dir" "assets/$dir" -Asset }
    Add-PackageTree "$android/res/raw" 'assets/raw' -Asset
    $images = @{
        'icon.png' = 'mipmap-xxxhdpi/ic_spatial_launcher.png'
        'ink_marquee.png' = 'drawable-nodpi/ink_marquee.png'
        'orbit_letters.png' = 'drawable-nodpi/orbit_letters.png'
    }
    foreach ($item in $images.GetEnumerator()) {
        Copy-ChangedFile "$android/res/$($item.Value)" "$pc/assets/$($item.Key)"
        Add-PackageFile "$pc/assets/$($item.Key)" "$app/assets/$($item.Key)"
    }
    $threeFiles = @(
        'LICENSE','build/three.core.js','build/three.module.js','build/three.core.min.js','build/three.module.min.js',
        'examples/jsm/loaders/GLTFLoader.js','examples/jsm/utils/BufferGeometryUtils.js','examples/jsm/utils/SkeletonUtils.js'
    )
    foreach ($file in $threeFiles) { Add-PackageFile "$pc/node_modules/three/$file" "$app/node_modules/three/$file" }
    foreach ($file in Get-ChildItem -LiteralPath $electron -File -Exclude 'electron.exe','LICENSE','version') {
        Add-PackageFile $file.FullName $file.Name
    }
    foreach ($locale in 'zh-CN','zh-TW','en-US') { Add-PackageFile "$electron/locales/$locale.pak" "locales/$locale.pak" }
    foreach ($file in 'LICENSE','THIRD_PARTY.md','ASSETS.md') { Add-PackageFile "$pc/../$file" "licenses/$file" }
    Add-PackageFile "$pc/玩家说明.txt" '玩家说明.txt'
    Add-PackageFile "$electron/LICENSE" 'licenses/Electron.txt'
    # The locked dependency includes the full, unmodified Apache 2.0 text.
    Add-PackageFile "$pc/node_modules/cross-spawn-windows-exe/LICENSE" 'licenses/Apache-2.0.txt'
    @"
奶拳 PC 版 $version · https://github.com/a506703561-wq/NaiQuan

游戏源码及素材说明见 LICENSE、ASSETS.md、THIRD_PARTY.md。
Electron $($meta.devDependencies.electron) 见 Electron.txt，Chromium 组件见 ../LICENSES.chromium.html。
Three.js $($meta.dependencies.three) 见 ../resources/app/node_modules/three/LICENSE。
Kotlin 标准库 2.1.20 © JetBrains 及贡献者，见 Apache-2.0.txt。
MediaPipe Tasks Vision 和 Pose Landmarker Full 的来源及授权见 body.md 和 Apache-2.0.txt。
OpenJDK 运行时由 jlink 生成，版本及许可见 ../resources/app/runtime/release 和 legal/java.base/。
对应 Temurin 源码可在 https://github.com/adoptium/temurin21-binaries/releases 查找。
"@ | Set-Content -LiteralPath "$out/licenses/PC.txt" -Encoding utf8
    $entries.Add('licenses/PC.txt')

    # Avoid rewriting the large executable when only scripts, jars or art change.
    $exe = "$out/$launcher"
    $stamp = "$pc/build/$name.launcher"
    $source = Get-Item -LiteralPath "$electron/electron.exe"
    $signature = "$version $($source.Length) $($source.LastWriteTimeUtc.Ticks) $((Get-FileHash -LiteralPath "$pc/assets/icon.png").Hash)"
    if (!(Test-Path $exe) -or !(Test-Path $stamp) -or (Get-Content -LiteralPath $stamp -Raw).Trim() -ne $signature) {
        $ico = "$pc/build/$name.ico"
        Write-LauncherIcon "$pc/assets/icon.png" $ico
        $tempExe = "$pc/build/$name.exe"
        [IO.File]::Copy($source.FullName,$tempExe,$true)
        & $editor $tempExe --set-icon $ico --set-file-version $version --set-product-version $version @(
            '--set-version-string','ProductName',$title,'--set-version-string','FileDescription',"$title · PC 键鼠版",
            '--set-version-string','CompanyName','NaiQuan','--set-version-string','OriginalFilename',$launcher
        )
        if ($LASTEXITCODE) { throw 'rcedit failed' }
        [IO.File]::Move($tempExe,$exe,$true)
        Set-Content -LiteralPath $stamp -Value $signature -Encoding utf8
    }
    $entries.Add($launcher)
    [IO.File]::WriteAllLines($list,($entries | Sort-Object -Unique))
    Write-Host $exe
}

if (!$NoZip) {
    # Archive only the explicit package manifest. Ignore local tests and stale files.
    $files = [IO.File]::ReadAllLines($list)
    foreach ($required in $launcher,'玩家说明.txt',"$app/ui/index.html","$app/runtime/bin/java.exe","$app/build/game.jar") {
        if ($required -notin $files) { throw "Incomplete build: $required" }
    }
    if (($files -contains "$app/$seed") -ne [bool]$TestProfile -or ($files -contains '测试版说明.txt') -ne [bool]$TestProfile) {
        throw 'Test and production package contents must remain separate.'
    }
    $zip = "$out.zip"
    $stream = [IO.File]::Create("$zip.part")
    $archive = [IO.Compression.ZipArchive]::new($stream,'Create',$false,[Text.Encoding]::UTF8)
    try {
        foreach ($file in $files) {
            if ($file -match '(^/|\\|:|(^|/)\.\.(/|$))') { throw "Invalid package path: $file" }
            $null = [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($archive,"$out/$file","$name/$file",'Optimal')
        }
    } finally { $archive.Dispose(); $stream.Dispose() }
    [IO.File]::Move("$zip.part",$zip,$true)
    Get-FileHash -LiteralPath $zip -Algorithm SHA256
}
