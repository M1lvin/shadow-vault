#Requires -Version 7.0
[CmdletBinding()]
param(
    [string] $Installer = 'dist/windows-x64/SHADOW VAULT-1.6.0.exe',
    [ValidateSet('personal', 'capstone')]
    [string] $ExpectedEdition,
    [string] $JdkHome = $env:JAVA_HOME
)

$ErrorActionPreference = 'Stop'
if (-not $IsWindows -or -not $JdkHome) { throw 'Use Windows with a JDK for compiling the test fixture.' }
$artifact = (Resolve-Path -LiteralPath $Installer).Path
if (Test-Path -LiteralPath "$artifact.sha256") {
    $digest = ((Get-Content -LiteralPath "$artifact.sha256" -Raw).Trim() -split '\s+')[0]
    if ($digest -ne (Get-FileHash -LiteralPath $artifact -Algorithm SHA256).Hash) {
        throw 'Installer SHA-256 mismatch.'
    }
    Write-Host 'Installer SHA-256 matches the supplied checksum.'
}
$javac = Join-Path (Resolve-Path -LiteralPath $JdkHome).Path 'bin/javac.exe'
$system32 = Join-Path $env:SystemRoot 'System32'
$installRoot = Join-Path $env:LOCALAPPDATA 'SHADOW VAULT'
$launcher = Join-Path $installRoot 'SHADOW VAULT.exe'
$desktopShortcut = Join-Path ([Environment]::GetFolderPath('DesktopDirectory')) 'SHADOW VAULT.lnk'
$menuShortcut = Join-Path ([Environment]::GetFolderPath('Programs')) 'SHADOW VAULT/SHADOW VAULT.lnk'
$work = (New-Item -ItemType Directory -Path (Join-Path ([IO.Path]::GetTempPath()) "shadow-vault-install-$([guid]::NewGuid())")).FullName
$profileDir = (New-Item -ItemType Directory -Path (Join-Path $work 'profile')).FullName
$fixtureDb = Join-Path $profileDir '.shadowvault/vault.db'

function Find-TestProduct {
    $uninstallPaths = @(
        'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*',
        'HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall\*'
    )
    @(Get-ItemProperty -Path $uninstallPaths -ErrorAction SilentlyContinue |
        Where-Object { $_.DisplayName -eq 'SHADOW VAULT' })
}

function Start-TestProcess([string] $Executable, [string[]] $Arguments, [switch] $VaultProcess) {
    $info = [Diagnostics.ProcessStartInfo]::new($Executable)
    $info.UseShellExecute = $false
    $info.WorkingDirectory = $work
    foreach ($argument in $Arguments) { $info.ArgumentList.Add($argument) }
    if ($VaultProcess) {
        foreach ($name in 'JAVA_HOME', 'JDK_HOME', 'JRE_HOME', 'CLASSPATH', '_JAVA_OPTIONS', 'JDK_JAVA_OPTIONS') {
            [void] $info.Environment.Remove($name)
        }
        $info.Environment['PATH'] = "$system32;$env:SystemRoot"
        $info.Environment['JAVA_TOOL_OPTIONS'] = '-Duser.home="' + $profileDir + '"'
    }
    [Diagnostics.Process]::Start($info)
}

function Invoke-TestCommand([string] $Executable, [string[]] $Arguments, [switch] $VaultProcess) {
    $process = Start-TestProcess $Executable $Arguments -VaultProcess:$VaultProcess
    try {
        if (-not $process.WaitForExit(180000)) {
            throw "Timed out waiting for $([IO.Path]::GetFileName($Executable))."
        }
        if ($process.ExitCode -ne 0) {
            throw "$([IO.Path]::GetFileName($Executable)) exited with code $($process.ExitCode). See $work."
        }
    }
    finally { $process.Dispose() }
}

function Install-TestProduct([string] $LogName) {
    Write-Host ("Running {0} /quiet /norestart" -f (Split-Path -Leaf $artifact))
    Invoke-TestCommand $artifact @('/quiet', '/norestart', '/log', (Join-Path $work $LogName))
    $products = @(Find-TestProduct)
    if ($products.Count -ne 1 -or $products[0].Publisher -ne 'SHADOW VAULT' -or
        ([string] $products[0].InstallLocation).TrimEnd([char[]] '\/') -ne $installRoot -or
        $products[0].PSChildName -notmatch '^\{[0-9a-fA-F-]{36}\}$' -or -not (Test-Path -LiteralPath $launcher)) {
        throw "Could not identify the installed test product. See $work."
    }
    $productId = $products[0].PSChildName
    Write-Host "Windows registered SHADOW VAULT $($products[0].DisplayVersion)."
    $productId
}

function Uninstall-TestProduct([string] $Product, [string] $LogName) {
    Write-Host 'Removing the test installation.'
    Invoke-TestCommand (Join-Path $system32 'msiexec.exe') @('/x', $Product, '/quiet', '/norestart', '/log',
        (Join-Path $work $LogName))
    if (@(Find-TestProduct).Count -ne 0 -or (Test-Path -LiteralPath $launcher)) {
        throw 'The test product was not fully removed.'
    }
}

function Assert-TestShortcuts {
    $shell = New-Object -ComObject WScript.Shell
    foreach ($link in $desktopShortcut, $menuShortcut) {
        if (-not (Test-Path -LiteralPath $link) -or $shell.CreateShortcut($link).TargetPath -ne $launcher) {
            throw "Missing or incorrect shortcut $link."
        }
    }
}

function Assert-TestEdition {
    if (-not $ExpectedEdition) { return }
    $jars = @(Get-ChildItem -LiteralPath (Join-Path $installRoot 'app') -Filter 'shadow-vault-*.jar' -File)
    if ($jars.Count -ne 1) { throw 'Could not identify the installed application JAR.' }
    $archive = [IO.Compression.ZipFile]::OpenRead($jars[0].FullName)
    try {
        $reader = [IO.StreamReader]::new($archive.GetEntry('kg/ecla/shadowvault/service/edition.txt').Open())
        try { $edition = $reader.ReadToEnd().Trim() } finally { $reader.Dispose() }
        if ($edition -cne $ExpectedEdition) { throw 'Unexpected installed edition.' }
    } finally { $archive.Dispose() }
    Write-Host "Installed edition verified ($edition). Both shortcuts target the launcher."
}

function Test-InstalledWindow {
    $process = Start-TestProcess $launcher @() -VaultProcess
    $windowProcess = $null
    try {
        $deadline = [DateTime]::UtcNow.AddSeconds(45)
        do {
            Start-Sleep -Milliseconds 250
            $process.Refresh()
            if ($process.HasExited) { throw "Launcher exited with code $($process.ExitCode)." }
            # jpackage may relaunch the executable in a child process to host the JVM.
            $children = Get-CimInstance Win32_Process -Filter "ParentProcessId=$($process.Id)" |
                Where-Object ExecutablePath -eq $launcher |
                ForEach-Object { Get-Process -Id $_.ProcessId -ErrorAction SilentlyContinue }
            $windowProcess = (@($process) + @($children)) |
                Where-Object MainWindowTitle -eq 'SHADOW VAULT' | Select-Object -First 1
        } until (($windowProcess -and (Test-Path -LiteralPath $fixtureDb)) -or [DateTime]::UtcNow -ge $deadline)
        if (-not $windowProcess -or -not (Test-Path -LiteralPath $fixtureDb)) {
            throw 'The installed window and test database did not appear.'
        }
        $jvm = $windowProcess.Modules | Where-Object ModuleName -eq 'jvm.dll'
        $bundledJvm = Join-Path $installRoot 'runtime/bin/server/jvm.dll'
        if ($jvm.FileName -ne $bundledJvm) { throw 'The launcher did not load its bundled JVM.' }
        Write-Host 'Installed window opened with bundled jvm.dll and a system-only PATH.'
    }
    finally {
        if ($windowProcess -and -not $windowProcess.HasExited) {
            [void] $windowProcess.CloseMainWindow()
        }
        if (-not $process.WaitForExit(15000)) { throw "The test launcher did not close. Process ID $($process.Id)." }
        if ($windowProcess -and $windowProcess.Id -ne $process.Id) { $windowProcess.Dispose() }
        $process.Dispose()
    }
}

if (@(Find-TestProduct).Count -ne 0 -or (Test-Path -LiteralPath $installRoot) -or
    (Test-Path -LiteralPath $desktopShortcut) -or (Test-Path -LiteralPath $menuShortcut)) {
    throw 'An installation or shortcut already exists. Run the smoke test in an account without SHADOW VAULT installed.'
}
Write-Host "Test profile and installer logs: $work"

$product = $null
try {
    $product = Install-TestProduct 'install.log'
    Assert-TestShortcuts
    Assert-TestEdition
    Test-InstalledWindow

    $java = Join-Path $installRoot 'runtime/bin/java.exe'
    $jars = Join-Path $installRoot 'app/*'
    Invoke-TestCommand $javac @('-cp', $jars, '-d', $work, (Join-Path $PSScriptRoot 'InstallerFixture.java'))
    $fixtureArgs = @('--enable-native-access=ALL-UNNAMED', '-cp', "$work;$jars", 'InstallerFixture')
    Invoke-TestCommand $java ($fixtureArgs + 'seed') -VaultProcess
    $before = (Get-FileHash -LiteralPath $fixtureDb -Algorithm SHA256).Hash

    Uninstall-TestProduct $product 'uninstall.log'
    $product = $null
    if ((Get-FileHash -LiteralPath $fixtureDb -Algorithm SHA256).Hash -ne $before) {
        throw 'The fixture database changed during uninstall.'
    }

    $product = Install-TestProduct 'reinstall.log'
    Assert-TestShortcuts
    Assert-TestEdition
    Test-InstalledWindow
    if ((Get-FileHash -LiteralPath $fixtureDb -Algorithm SHA256).Hash -ne $before) {
        throw 'The fixture database changed during reinstall.'
    }
    Invoke-TestCommand $java ($fixtureArgs + 'verify') -VaultProcess
    Write-Host 'Install, uninstall, reinstall and database checks passed.'
}
finally {
    if ($product) { Uninstall-TestProduct $product 'cleanup-uninstall.log' }
}
