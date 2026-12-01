param(
    [Parameter(Mandatory)] [string] $Jdk,
    [Parameter(Mandatory)] [string] $AndroidSdk,
    [Parameter(Mandatory)] [string] $Gradle,
    [Parameter(Mandatory)] [string] $MorpheDesktop,
    [Parameter(Mandatory)] [string] $RxJava,
    [Parameter(Mandatory)] [string] $ReactiveStreams
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$Jdk = (Resolve-Path -LiteralPath $Jdk).Path
$AndroidSdk = (Resolve-Path -LiteralPath $AndroidSdk).Path
$Gradle = (Resolve-Path -LiteralPath $Gradle).Path
$MorpheDesktop = (Resolve-Path -LiteralPath $MorpheDesktop).Path
$RxJava = (Resolve-Path -LiteralPath $RxJava).Path
$ReactiveStreams = (Resolve-Path -LiteralPath $ReactiveStreams).Path
$androidJar = Join-Path $AndroidSdk 'platforms/android-37.0/android.jar'
$d8Jar = Join-Path $AndroidSdk 'build-tools/37.0.0/lib/d8.jar'
foreach ($dependency in @($androidJar, $d8Jar, (Join-Path $Gradle 'lib/kotlin-compiler-embeddable-2.4.0.jar'))) {
    if (!(Test-Path -LiteralPath $dependency)) { throw "Missing dependency: $dependency" }
}
$java = Join-Path $Jdk 'bin/java.exe'
$javac = Join-Path $Jdk 'bin/javac.exe'
$jar = Join-Path $Jdk 'bin/jar.exe'

function Invoke-Checked([string] $Program, [string[]] $CommandArgs) {
    & $Program @CommandArgs
    if ($LASTEXITCODE -ne 0) { throw "$(Split-Path $Program -Leaf) failed with exit code $LASTEXITCODE." }
}

$build = New-Item -ItemType Directory -Path (Join-Path $PSScriptRoot 'build') -Force
$stage = New-Item -ItemType Directory -Path (Join-Path $build.FullName ([guid]::NewGuid().ToString('N')))
$extension = New-Item -ItemType Directory -Path (Join-Path $stage.FullName 'android-classes')
$dex = New-Item -ItemType Directory -Path (Join-Path $stage.FullName 'android-dex')
$bundle = New-Item -ItemType Directory -Path (Join-Path $stage.FullName 'bundle')
$extensions = New-Item -ItemType Directory -Path (Join-Path $bundle.FullName 'extensions')
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'android') -Filter '*.java' | Sort-Object Name)
$classpath = "$androidJar;$MorpheDesktop;$RxJava;$ReactiveStreams"
Invoke-Checked $javac (@('--release', '8', '-encoding', 'UTF-8', '-classpath', $classpath,
    '-d', $extension.FullName) + $sources.FullName)

$extensionJar = Join-Path $stage.FullName 'extension.jar'
Invoke-Checked $jar @('--create', '--file', $extensionJar, '-C', $extension.FullName, '.')
Invoke-Checked $java @('-cp', $d8Jar, 'com.android.tools.r8.D8', '--release', '--min-api', '24',
    '--lib', $androidJar, '--classpath', $RxJava, '--classpath', $ReactiveStreams,
    '--classpath', $MorpheDesktop, '--output', $dex.FullName, $extensionJar)
Copy-Item -LiteralPath (Join-Path $dex.FullName 'classes.dex') -Destination (Join-Path $extensions.FullName 'folder-covers.dex')

$patchSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'patch') -Filter '*.kt' | Sort-Object Name)
Invoke-Checked $java (@('-cp', (Join-Path $Gradle 'lib/*'), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
    '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', $MorpheDesktop, '-d', $bundle.FullName) + $patchSources.FullName)
$artifact = Join-Path $build.FullName 'folder-covers-desktop.mpp'
Invoke-Checked $jar @('--create', '--file', $artifact, '-C', $bundle.FullName, '.')
Write-Output $artifact
