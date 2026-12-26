# tradepost Windows build (no Gradle/Loom).
# Compiles the intermediary-named sources directly against the Fabric client-intermediary jar,
# then packages build/libs/tradepost-<version>.jar (fabric.mod.json version substituted).
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\build-windows.ps1
#
# Requirements: JDK 21, a Fabric 1.21.1 instance with fabric-api installed.
param(
    [string]$Instance = 'D:\Minecraft\.minecraft\versions\1.21.1-Fabric 0.19.5',
    [string]$Jdk      = 'C:\Program Files\Java\jdk-21',
    [string]$Libs     = 'D:\Minecraft\.minecraft\libraries',
    [string]$LoaderVersion = '0.19.5',
    [string]$MixinVersion = '0.17.3+mixin.0.8.7',
    [switch]$TestPricing
)
$ErrorActionPreference = 'Stop'
$ROOT  = Split-Path -Parent $PSScriptRoot
$JAVAC = Join-Path $Jdk 'bin\javac.exe'
$JAR   = Join-Path $Jdk 'bin\jar.exe'

$MC     = Join-Path $Instance ".fabric\remappedJars\minecraft-1.21.1-$LoaderVersion\client-intermediary.jar"
$LOADER = Join-Path $Libs "net\fabricmc\fabric-loader\$LoaderVersion\fabric-loader-$LoaderVersion.jar"
$MIXIN  = Join-Path $Libs "net\fabricmc\sponge-mixin\$MixinVersion\sponge-mixin-$MixinVersion.jar"
$BRIG   = Join-Path $Libs 'com\mojang\brigadier\1.3.10\brigadier-1.3.10.jar'
$DFU    = Join-Path $Libs 'com\mojang\datafixerupper\8.0.16\datafixerupper-8.0.16.jar'
$GSON   = Join-Path $Libs 'com\google\code\gson\gson\2.10.1\gson-2.10.1.jar'
$SLF4J  = Join-Path $Libs 'org\slf4j\slf4j-api\2.0.9\slf4j-api-2.0.9.jar'
$NETTY  = @(
    (Get-ChildItem (Join-Path $Libs 'io\netty\netty-buffer') -Recurse -Filter '*.jar' | Select-Object -First 1).FullName
    (Get-ChildItem (Join-Path $Libs 'io\netty\netty-common') -Recurse -Filter '*.jar' | Select-Object -First 1).FullName
) -join ';'

foreach ($f in @($MC, $LOADER, $MIXIN, $BRIG, $DFU, $GSON, $SLF4J)) {
    if (-not (Test-Path $f)) { throw "missing dependency: $f" }
}

$fabricMods = (Get-ChildItem (Join-Path $Instance '.fabric\processedMods') -Filter 'fabric-*.jar' |
    Group-Object { $_.Name -replace '-[0-9a-f]{16}\.jar$', '' } |
    ForEach-Object { $_.Group[0].FullName }) -join ';'
$apiBundle = Get-ChildItem (Join-Path $Instance 'mods') -Filter 'fabric-api-*.jar' -ErrorAction SilentlyContinue |
    Select-Object -First 1
$apiBundle = if ($apiBundle) { $apiBundle.FullName } else { '' }

$jadeApi = Join-Path $Root 'libs\jade-api.jar'
if (-not (Test-Path -LiteralPath $jadeApi)) {
    $installedJade = (Get-ChildItem -LiteralPath (Join-Path $Instance 'mods') -Filter '*Jade-*.jar' -File | Select-Object -First 1).FullName
    if (-not $installedJade) { throw 'Missing Jade API: libs/jade-api.jar' }
    # Windows 下 javac 的原生命令行会损失文件名中的表情符号。
    New-Item -ItemType Directory -Force -Path (Join-Path $ROOT 'build') | Out-Null
    $jadeApi = Join-Path $ROOT 'build\jade-api.jar'
    Copy-Item -LiteralPath $installedJade -Destination $jadeApi -Force
}
$cp = @($MC, $LOADER, $MIXIN, $BRIG, $DFU, $GSON, $SLF4J, $NETTY, $fabricMods, $apiBundle, $jadeApi) -join ';'
$OUT = Join-Path $ROOT 'build\classes'
$LIBDIR = Join-Path $ROOT 'build\libs'
New-Item -ItemType Directory -Force -Path $OUT | Out-Null
if ((Resolve-Path -LiteralPath $OUT).Path -ne (Join-Path $ROOT 'build\classes')) { throw 'Invalid classes path' }
Get-ChildItem -LiteralPath $OUT -Recurse -File | Remove-Item -Force
New-Item -ItemType Directory -Force -Path $LIBDIR | Out-Null

$sources  = Get-ChildItem (Join-Path $ROOT 'src\main\java') -Recurse -Filter *.java | ForEach-Object { $_.FullName }

Write-Host ("compiling {0} files" -f $sources.Count)
& $JAVAC -encoding UTF-8 --release 21 -nowarn -Xlint:-options -proc:none -cp $cp -d $OUT @sources
if ($LASTEXITCODE -ne 0) { throw ("javac failed, exit {0}" -f $LASTEXITCODE) }

Copy-Item (Join-Path $ROOT 'src\main\resources\*') $OUT -Recurse -Force
$version = (Select-String -Path (Join-Path $ROOT 'gradle.properties') -Pattern '^mod_version=(.+)$').Matches[0].Groups[1].Value.Trim()
$fmj = Join-Path $OUT 'fabric.mod.json'
(Get-Content $fmj -Raw -Encoding UTF8).Replace('${version}', $version) | Set-Content $fmj -Encoding UTF8 -NoNewline

$jarName = Join-Path $LIBDIR ("tradepost-{0}.jar" -f $version)
if ($TestPricing) {
    $tests = Join-Path $ROOT 'build\test-classes'
    $case = Join-Path $ROOT 'src\test\java\dev\guoke\tradepost\mc\PricingRegression.java'
    & $JAVAC -encoding UTF-8 --release 21 -proc:none -cp "$OUT;$cp" -d $tests $case
    if ($LASTEXITCODE -ne 0) { throw 'Pricing test compilation failed' }
    & (Join-Path $Jdk 'bin\java.exe') -cp "$tests;$OUT;$cp" dev.guoke.tradepost.mc.PricingRegression
    if ($LASTEXITCODE -ne 0) { throw 'Pricing regression failed' }
}
& $JAR --create --file $jarName -C $OUT .
if ($LASTEXITCODE -ne 0) { throw ("jar failed, exit {0}" -f $LASTEXITCODE) }

Write-Host ("OK: {0} ({1} classes)" -f $jarName, (Get-ChildItem $OUT -Recurse -Filter *.class).Count)
