#Requires -Version 7.0
[CmdletBinding()]
param(
    [string] $JdkHome = $env:JAVA_HOME,
    [string] $WixHome,
    [ValidatePattern('^\d+\.\d+\.\d+$')]
    [string] $Version = '1.6.0',
    [switch] $Capstone,
    [string] $OutputDirectory = 'dist/windows-x64'
)

$ErrorActionPreference = 'Stop'
if (-not $IsWindows -or [Runtime.InteropServices.RuntimeInformation]::OSArchitecture -ne 'X64') {
    throw 'Run this script on Windows x64.'
}
$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
if (-not $JdkHome) { throw 'Set JAVA_HOME or pass -JdkHome to a redistributable OpenJDK 25 x64 distribution.' }
$jdk = (Resolve-Path -LiteralPath $JdkHome).Path
$jpackage = Join-Path $jdk 'bin/jpackage.exe'
$release = Get-Content -LiteralPath (Join-Path $jdk 'release')
if (-not ($release -match '^JAVA_VERSION="25(?:[.+"-])') -or
    -not ($release -match '^OS_ARCH="(?:amd64|x86_64)"') -or
    -not (Test-Path -LiteralPath $jpackage -PathType Leaf)) {
    throw 'Use a full Windows x64 JDK 25 with jpackage.'
}

$originalPath = $env:Path
$originalJavaHome = $env:JAVA_HOME
Push-Location -LiteralPath $repo
try {
    $env:JAVA_HOME = $jdk
    $env:Path = if ($WixHome) {
        $wix = (Resolve-Path -LiteralPath $WixHome).Path
        "$wix;$jdk/bin;$originalPath"
    } else { "$jdk/bin;$originalPath" }
    if (-not (Get-Command wix.exe -ErrorAction SilentlyContinue) -and
        (-not (Get-Command candle.exe -ErrorAction SilentlyContinue) -or
         -not (Get-Command light.exe -ErrorAction SilentlyContinue))) {
        throw 'Install WiX or pass -WixHome pointing to its executables.'
    }

    $name = 'SHADOW VAULT'
    $output = (New-Item -ItemType Directory -Path $OutputDirectory -Force).FullName
    $installer = Join-Path $output "$name-$Version.exe"
    $checksum = "$installer.sha256"
    if ((Test-Path -LiteralPath $installer) -or (Test-Path -LiteralPath $checksum)) {
        throw 'This output already exists. Choose another output directory or installer version.'
    }

    [xml] $pom = Get-Content -Raw -LiteralPath 'pom.xml'
    $mainJar = "$($pom.project.artifactId)-$($pom.project.version).jar"
    $buildRoot = (New-Item -ItemType Directory -Path "target/windows-package-$([guid]::NewGuid())").FullName
    $inputPath = (New-Item -ItemType Directory -Path (Join-Path $buildRoot 'input')).FullName
    $imageRoot = (New-Item -ItemType Directory -Path (Join-Path $buildRoot 'image')).FullName
    $packageRoot = (New-Item -ItemType Directory -Path (Join-Path $buildRoot 'installer')).FullName

    $mavenArgs = @('-DskipTests', 'package', 'org.apache.maven.plugins:maven-dependency-plugin:3.9.0:copy-dependencies',
        '-DincludeScope=runtime', "-DoutputDirectory=$inputPath")
    if ($Capstone) { $mavenArgs += '-Pcapstone' }
    & .\mvnw.cmd @mavenArgs
    if ($LASTEXITCODE -ne 0) { throw "Maven failed with exit code $LASTEXITCODE." }

    Copy-Item -LiteralPath (Join-Path 'target' $mainJar) -Destination $inputPath
    # Do not ship a stale marker when switching editions in an existing target folder.
    $jar = [IO.Compression.ZipFile]::OpenRead((Join-Path $inputPath $mainJar))
    try {
        $reader = [IO.StreamReader]::new($jar.GetEntry('kg/ecla/shadowvault/service/edition.txt').Open())
        try { $actual = $reader.ReadToEnd().Trim() } finally { $reader.Dispose() }
        $expected = if ($Capstone) { 'capstone' } else { 'personal' }
        if ($actual -cne $expected) { throw 'Wrong build edition. Run clean verify with the intended profile first.' }
    } finally { $jar.Dispose() }
    Copy-Item -LiteralPath 'LICENSE' -Destination (Join-Path $inputPath 'LICENSE.txt')
    foreach ($nativeJar in 'javafx-graphics-*-win.jar', 'javafx-controls-*-win.jar', 'javafx-fxml-*-win.jar', 'sqlite-jdbc-*.jar') {
        if (-not (Get-ChildItem -LiteralPath $inputPath -Filter $nativeJar -File)) {
            throw "Missing runtime dependency $nativeJar."
        }
    }

    $imageArgs = @(
        '--type', 'app-image', '--name', $name, '--app-version', $Version,
        '--vendor', 'SHADOW VAULT', '--description', 'Local password and secure note vault',
        '--dest', $imageRoot, '--input', $inputPath, '--main-jar', $mainJar,
        '--icon', (Join-Path $PSScriptRoot 'shadow-vault.ico'),
        '--main-class', 'kg.ecla.shadowvault.Launcher',
        '--add-modules', 'java.se,jdk.httpserver,jdk.crypto.ec,jdk.unsupported,jdk.zipfs',
        '--jlink-options', '--strip-debug --no-header-files --no-man-pages',
        '--java-options', '--enable-native-access=ALL-UNNAMED'
    )
    & $jpackage @imageArgs
    if ($LASTEXITCODE -ne 0) { throw "jpackage app-image failed with exit code $LASTEXITCODE." }

    $image = Join-Path $imageRoot $name
    $exeArgs = @(
        '--type', 'exe', '--name', $name, '--app-version', $Version,
        '--vendor', 'SHADOW VAULT', '--app-image', $image, '--dest', $packageRoot,
        '--icon', (Join-Path $PSScriptRoot 'shadow-vault.ico'),
        '--win-per-user-install', '--win-menu', '--win-menu-group', $name, '--win-shortcut',
        '--win-upgrade-uuid', '27336b82-860f-42a9-8285-433fbea93e49'
    )
    & $jpackage @exeArgs
    if ($LASTEXITCODE -ne 0) { throw "jpackage exe failed with exit code $LASTEXITCODE." }

    $staged = Join-Path $packageRoot (Split-Path -Leaf $installer)
    [IO.File]::Copy($staged, $installer, $false)
    $hash = (Get-FileHash -LiteralPath $installer -Algorithm SHA256).Hash.ToLowerInvariant()
    "$hash  $(Split-Path -Leaf $installer)" | Set-Content -LiteralPath $checksum -Encoding utf8NoBOM
    Write-Host "Installer: $installer"
    Write-Host "SHA-256:   $hash"
    Write-Host "App image: $image"
}
finally {
    Pop-Location
    $env:JAVA_HOME = $originalJavaHome
    $env:Path = $originalPath
}
