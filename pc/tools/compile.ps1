param([switch]$CoreOnly,[switch]$Tests,[string]$Target="game")
$ErrorActionPreference="Stop"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $null = New-Item -ItemType Directory -Path build, .cache -Force
    $artifacts = @(
        "org.jetbrains.kotlin:kotlin-compiler-embeddable:2.1.20",
        "org.jetbrains.kotlin:kotlin-stdlib:2.1.20",
        "org.jetbrains.kotlin:kotlin-script-runtime:2.1.20",
        "org.jetbrains.kotlin:kotlin-reflect:1.6.10",
        "org.jetbrains.intellij.deps:trove4j:1.0.20200330",
        "org.jetbrains:annotations:13.0",
        "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.8.0"
    )
    $jars = foreach ($coordinate in $artifacts){
        $group, $name, $ver = $coordinate.Split(":")
        $file = "$name-$ver.jar"
        $path = "$HOME/.gradle/caches/modules-2/files-2.1/$group/$name/$ver"
        $cached = Get-ChildItem -LiteralPath $path -Recurse -File -Filter $file -ErrorAction SilentlyContinue | Select-Object -First 1
        if ($cached) { $cached.FullName; continue }
        if (!(Test-Path ".cache/$file")){
            $url = "https://repo.maven.apache.org/maven2/$($group.Replace('.','/'))/$name/$ver/$file"
            Invoke-WebRequest $url -OutFile ".cache/$file"
        }
        (Resolve-Path ".cache/$file").Path
    }
    $folders = @("core")
    if ($CoreOnly){ $Target="core" } else { $folders += "src" }
    if ($Tests) { $folders += "tests"; $Target="tests" }
    & java -Xmx2g "-Dfile.encoding=UTF-8" -cp ($jars -join ";") org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath $jars[1] @folders -d "build/$Target.jar"
    if ($LASTEXITCODE) { throw "Kotlin compilation failed" }
    Copy-Item -LiteralPath $jars[1] -Destination build/kotlin-stdlib.jar
} finally { Pop-Location }
