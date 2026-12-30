param([switch]$BrandedProbe, [switch]$PreviousRelease)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../..')).Path
$fixture = Join-Path $repo ('build/fixture-' + [Guid]::NewGuid().ToString('N').Substring(0,8))
$version = 'GT New Horizons 2.9.1'
$launcherRoot = Join-Path $fixture 'launcher with spaces'
$instance = Join-Path $launcherRoot ".minecraft/versions/$version"
$mods = Join-Path $instance 'mods'
$package = Join-Path $fixture 'package with spaces'
$jarName = 'better-auto-steve-0.1.1.jar'
$legacyName = if ($PreviousRelease) { 'better-auto-steve-0.1.0.jar' } elseif ($BrandedProbe) { 'better-auto-steve-0.1.0-probe.jar' } else { 'gtnh-walking-assistant-0.1.0-probe.jar' }
$legacy = Join-Path $mods $legacyName
$source = Join-Path $package $jarName
$target = Join-Path $mods $jarName
$launcher = Join-Path $launcherRoot 'HMCL-3.16.3.exe'
$java = Join-Path $launcherRoot 'java.exe'
$tool = Join-Path $repo 'prepare-production-entrypoints.ps1'
[IO.Directory]::CreateDirectory($mods) | Out-Null
[IO.Directory]::CreateDirectory($package) | Out-Null
foreach ($path in @($launcher,$java,(Join-Path $instance "$version.jar"),(Join-Path $mods 'NotEnoughItems-2.8.175-GTNH.jar'))) {
    [IO.File]::WriteAllText($path, 'fixture')
}
$libraries = @(
    'org/jackhuang/hmcl/mmc-bootstrap/1.0/mmc-bootstrap-1.0.jar',
    'com/github/GTNewHorizons/lwjgl3ify/3.1.0/lwjgl3ify-3.1.0-forgePatches.jar',
    'net/minecraftforge/forge/1.7.10-10.13.4.1614-1.7.10/forge-1.7.10-10.13.4.1614-1.7.10-universal.jar'
)
foreach ($library in $libraries) {
    $file = Join-Path $launcherRoot ".minecraft/libraries/$library"
    [IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($file)) | Out-Null
    [IO.File]::WriteAllText($file, 'fixture')
}
@{ id = $version; mainClass = 'org.jackhuang.hmcl.HMCLMultiMCBootstrap' } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $instance "$version.json")
@{ usesGlobal = $false; gameDirType = 1; javaDir = $java } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $instance 'hmclversion.cfg')
[IO.File]::WriteAllText($source, 'new version')
[IO.File]::WriteAllText($legacy, 'initial version')

function Assert-Throws([scriptblock]$command, [string]$pattern) {
    try { & $command } catch { if ($_.Exception.Message -match $pattern) { return }; throw }
    throw "Expected error matching $pattern."
}

& $tool -PackageDirectory $package -LauncherRoot $launcherRoot
$install = Join-Path $package 'install-production-package.cmd'
$start = Join-Path $package 'start-production-package.cmd'
foreach ($entrypoint in @($install,$start)) {
    & $entrypoint -CheckOnly
    if ($LASTEXITCODE -ne 0) { throw "$entrypoint -CheckOnly failed." }
}
$bundled = Join-Path $package 'production-package.ps1'
Assert-Throws { & $bundled -Action Start } '安装'
if ((Test-Path -LiteralPath $target) -or [IO.File]::ReadAllText($legacy) -cne 'initial version') {
    throw 'Checking entrypoints must leave the installed legacy JAR untouched.'
}
[IO.File]::WriteAllText($target, 'duplicate')
Assert-Throws { & $bundled -Action Install -CheckOnly } '重复'
Assert-Throws { & $bundled -Action Start -CheckOnly } '重复'
Remove-Item -LiteralPath $target
Move-Item -LiteralPath $legacy -Destination $target
Assert-Throws { & $bundled -Action Install -CheckOnly } '已更换'
Move-Item -LiteralPath $target -Destination $legacy
function Get-CimInstance { [pscustomobject]@{ CommandLine = "java --gameDir `"$instance`""; ProcessId = 123 } }
Assert-Throws { & $bundled -Action Install } '运行'
function Get-CimInstance {}
[IO.Directory]::CreateDirectory($target) | Out-Null
Assert-Throws { & $bundled -Action Install } '重复|无效'
if ([IO.File]::ReadAllText($legacy) -cne 'initial version') { throw 'Blocked migration lost the legacy JAR.' }
[IO.Directory]::Delete($target)
[IO.File]::WriteAllText($legacy, 'another version')
Assert-Throws { & $bundled -Action Install -CheckOnly } '已更换'
[IO.File]::WriteAllText($legacy, 'initial version')
& $bundled -Action Install
& $bundled -Action Install
& $start -CheckOnly
if ($LASTEXITCODE -ne 0) { throw 'Start after install failed.' }
function Start-Process([string]$FilePath, [string]$WorkingDirectory) {
    if ($FilePath -cne $launcher -or $WorkingDirectory -cne $launcherRoot) {
        throw 'The start entry point targeted the wrong HMCL instance.'
    }
    'launch confirmed'
}
if ((& $bundled -Action Start) -notcontains 'launch confirmed') {
    throw 'The start entry point never opened HMCL.'
}
$backup = @(Get-ChildItem -LiteralPath $instance -File -Filter '*.bak')
if ((Test-Path -LiteralPath $legacy) -or $backup[0].Name -notlike "$legacyName.*.bak" -or [IO.File]::ReadAllText($target) -cne 'new version' -or $backup.Count -ne 1 -or
    [IO.File]::ReadAllText($backup[0].FullName) -cne 'initial version') { throw 'Expected one verified backup and new jar.' }
$updated = Join-Path $launcherRoot 'HMCL-3.17.3.exe'
Move-Item -LiteralPath $launcher -Destination $updated
$launcher = $updated
& $tool -PackageDirectory $package -LauncherRoot $launcherRoot
& $start -CheckOnly
if ($LASTEXITCODE -ne 0 -or (& $bundled -Action Start) -notcontains 'launch confirmed') {
    throw 'The package did not select the updated HMCL executable.'
}
[IO.File]::WriteAllText($source, 'next version')
& $tool -PackageDirectory $package -LauncherRoot $launcherRoot
& $bundled -Action Install
$updates = @(Get-ChildItem -LiteralPath $instance -File -Filter "$jarName.*.bak")
if ([IO.File]::ReadAllText($target) -cne 'next version' -or $updates.Count -ne 1 -or
    [IO.File]::ReadAllText($updates[0].FullName) -cne 'new version') { throw 'In-place update failed.' }
Remove-Item -LiteralPath $target
Assert-Throws { & $bundled -Action Install -CheckOnly } '已更换'
& $tool -PackageDirectory $package -LauncherRoot $launcherRoot
& $bundled -Action Install
if ([IO.File]::ReadAllText($target) -cne 'next version' -or
    @(Get-ChildItem -LiteralPath $instance -File -Filter '*.bak').Count -ne 2) {
    throw 'A fresh install must not create a backup.'
}
[IO.File]::WriteAllText($source, 'tampered package')
Assert-Throws { & $bundled -Action Install -CheckOnly } '校验'
Write-Output 'Production entry-point regression passed.'
