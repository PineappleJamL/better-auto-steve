param(
    [string]$PackageDirectory = $PSScriptRoot,
    [string]$LauncherRoot = $env:GTNH_PACK_ROOT,
    [ValidateSet('Prepare','Install','Start')][string]$Action = 'Prepare',
    [switch]$CheckOnly
)

$ErrorActionPreference = 'Stop'
$versionId = 'GT New Horizons 2.9.1'
$jarName = 'better-auto-steve-0.1.3.jar'
$supportedNames = @($jarName, 'better-auto-steve-0.1.2.jar', 'better-auto-steve-0.1.1.jar', 'better-auto-steve-0.1.0.jar', 'gtnh-walking-assistant-0.1.0-probe.jar', 'better-auto-steve-0.1.0-probe.jar')

function Get-RegularItem([string]$path, [bool]$directory = $false) {
    $item = Get-Item -LiteralPath $path -Force
    if ($item.PSIsContainer -ne $directory -or $item.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "无效的文件或目录：$path"
    }
    $item
}

$package = Get-RegularItem $PackageDirectory $true
$sourceJar = (Get-RegularItem (Join-Path $package.FullName $jarName)).FullName
$sourceHash = (Get-FileHash -LiteralPath $sourceJar -Algorithm SHA256).Hash
$manifestPath = Join-Path $package.FullName 'production-entrypoints.json'
if ($Action -ne 'Prepare') {
    $manifest = Get-Content -LiteralPath $manifestPath -Raw -Encoding UTF8 | ConvertFrom-Json
    if ($manifest.sha256 -cne $sourceHash) { throw '安装包的 SHA-256 校验失败。' }
    $LauncherRoot = $manifest.launcherRoot
}

if ([string]::IsNullOrWhiteSpace($LauncherRoot)) {
    throw '请用 -LauncherRoot 或 GTNH_PACK_ROOT 指定 HMCL 整合包目录。'
}
$launcherDirectory = Get-RegularItem $LauncherRoot $true
$minecraft = Get-RegularItem (Join-Path $launcherDirectory.FullName '.minecraft') $true
$versions = Get-RegularItem (Join-Path $minecraft.FullName 'versions') $true
$instance = Get-RegularItem (Join-Path $versions.FullName $versionId) $true
$mods = Get-RegularItem (Join-Path $instance.FullName 'mods') $true
$supportedLaunchers = @('HMCL-3.17.3.exe', 'HMCL-3.16.3.exe')
if ($Action -eq 'Prepare') {
    $launcherName = $supportedLaunchers | Where-Object {
        Test-Path -LiteralPath (Join-Path $launcherDirectory.FullName $_) -PathType Leaf
    } | Select-Object -First 1
} else {
    $launcherName = $manifest.launcherName
}
if ($launcherName -isnot [string] -or $launcherName -cnotin $supportedLaunchers) {
    throw '未找到受支持的 HMCL 启动程序，请核对整合包目录与启动器版本。'
}
$launcher = Get-RegularItem (Join-Path $launcherDirectory.FullName $launcherName)
$targetJar = Join-Path $mods.FullName $jarName

$profile = Get-Content -LiteralPath (Join-Path $instance.FullName 'hmclversion.cfg') -Raw -Encoding UTF8 | ConvertFrom-Json
$version = Get-Content -LiteralPath (Join-Path $instance.FullName "$versionId.json") -Raw -Encoding UTF8 | ConvertFrom-Json
if ($version.id -cne $versionId -or $version.mainClass -cne 'org.jackhuang.hmcl.HMCLMultiMCBootstrap' -or
    $profile.usesGlobal -ne $false -or $profile.gameDirType -ne 1) {
    throw 'HMCL 版本或游戏目录设置与交付目标不符。请选择该 GTNH 2.9.1 版本的独立游戏目录。'
}
if ([string]::IsNullOrWhiteSpace($profile.javaDir)) { throw 'HMCL 版本缺少已配置的 Java 路径。' }
$null = Get-RegularItem $profile.javaDir
$null = Get-RegularItem (Join-Path $instance.FullName "$versionId.jar")
$null = Get-RegularItem (Join-Path $mods.FullName 'NotEnoughItems-2.8.175-GTNH.jar')
foreach ($library in @(
    'org/jackhuang/hmcl/mmc-bootstrap/1.0/mmc-bootstrap-1.0.jar',
    'com/github/GTNewHorizons/lwjgl3ify/3.1.0/lwjgl3ify-3.1.0-forgePatches.jar',
    'net/minecraftforge/forge/1.7.10-10.13.4.1614-1.7.10/forge-1.7.10-10.13.4.1614-1.7.10-universal.jar'
)) {
    $null = Get-RegularItem (Join-Path $minecraft.FullName "libraries/$library")
}

function Get-InstalledJar {
    $candidates = @(Get-ChildItem -LiteralPath $mods.FullName -Force | Where-Object {
        $_.Name -like 'better-auto-steve*.jar' -or $_.Name -like 'gtnh-walking-assistant*.jar'
    })
    if ($candidates.Count -gt 1 -or ($candidates.Count -eq 1 -and $candidates[0].Name -notin $supportedNames)) {
        throw "发现重复或不支持的助手 JAR，请先核对 mods：$($candidates.Name -join ', ')"
    }
    if (!$candidates.Count) { return [pscustomobject]@{ Name = ''; Hash = '' } }
    $target = Get-RegularItem $candidates[0].FullName
    [pscustomobject]@{ Name = $target.Name; Hash = (Get-FileHash -LiteralPath $target.FullName -Algorithm SHA256).Hash }
}

$installed = Get-InstalledJar
if ($Action -eq 'Prepare') {
    if (!$CheckOnly) {
        $utf8 = [Text.UTF8Encoding]::new($true)
        $manifest = [ordered]@{
            launcherRoot = $launcherDirectory.FullName
            launcherName = $launcherName
            instance = $instance.FullName
            sha256 = $sourceHash
            previousName = $installed.Name
            previousSha256 = $installed.Hash
        }
        [IO.File]::WriteAllText($manifestPath, ($manifest | ConvertTo-Json), $utf8)
        # Windows PowerShell 5.1 用 BOM 识别脚本中的中文。
        [IO.File]::WriteAllText((Join-Path $package.FullName 'production-package.ps1'),
            [IO.File]::ReadAllText($PSCommandPath), $utf8)
        $actions = @{ 'install-production-package.cmd' = 'Install'; 'start-production-package.cmd' = 'Start' }
        foreach ($entry in $actions.GetEnumerator()) {
            $command = '"%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass -File "%~dp0production-package.ps1" -Action ' + $entry.Value + ' %*'
            $lines = @('@echo off', 'setlocal', 'set "PSModulePath=%SystemRoot%\System32\WindowsPowerShell\v1.0\Modules"',
                $command, 'set "packageExit=%errorlevel%"',
                'if /i not "%~1"=="-CheckOnly" pause', 'exit /b %packageExit%')
            [IO.File]::WriteAllLines((Join-Path $package.FullName $entry.Key), $lines, [Text.Encoding]::ASCII)
        }
    }
    Write-Output "正式实例与启动依赖已核验。$($instance.FullName)"
    return
}

if ($instance.FullName -cne $manifest.instance) { throw '实际游戏目录与安装目标不符。' }
function Test-PackageInstalled($current) {
    $current.Name -eq $jarName -and $current.Hash -ceq $sourceHash
}
function Assert-InstallVersion($current) {
    if (!(Test-PackageInstalled $current) -and
        ($current.Name -ne $manifest.previousName -or $current.Hash -cne $manifest.previousSha256)) {
        throw '已安装的助手 JAR 已更换。请核对当前版本并使用对应安装包。'
    }
}

if ($CheckOnly) {
    if ($Action -eq 'Install') { Assert-InstallVersion $installed }
    Write-Output "$Action 入口通过核验。包已安装：$(Test-PackageInstalled $installed)。目标：$($instance.FullName)"
    return
}

# 兼容旧版入口的互斥锁，禁止两个安装器同时改写 mods。
$mutex = [Threading.Mutex]::new($false, 'Local\GTNHWalkingAssistantProduction')
$locked = $false
try {
    try { $locked = $mutex.WaitOne(0) } catch [Threading.AbandonedMutexException] { $locked = $true }
    if (!$locked) { throw '已有安装或启动入口正在处理。' }
    $installed = Get-InstalledJar
    if ($Action -eq 'Start') {
        if (!(Test-PackageInstalled $installed)) { throw '请先双击 install-production-package.cmd 安装本包。' }
        Start-Process -FilePath $launcher.FullName -WorkingDirectory $launcherDirectory.FullName
        Write-Output "HMCL 已打开。选择「$versionId」并按原方式启动游戏。"
        return
    }

    Assert-InstallVersion $installed
    if (Test-PackageInstalled $installed) { Write-Output '这个包已经安装。'; return }

    $gamePath = [regex]::Escape($instance.FullName)
    $running = Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" |
        Where-Object {
            if (!$_.CommandLine) { return $false }
            $line = $_.CommandLine.Replace('/', '\')
            $line -match ('(?i)(?:^|\s)"?--gameDir"?(?:\s+|=)"?' + $gamePath + '\\?(?="|\s|$)') -or
                ($line -match 'HMCLMultiMCBootstrap' -and $line -match $gamePath)
        } | Select-Object -First 1
    if ($running) { throw '正式实例正在运行。请正常退出游戏后重试。' }

    $staged = Join-Path $mods.FullName ('.better-auto-steve-' + [guid]::NewGuid().ToString('N') + '.tmp')
    try {
        [IO.File]::Copy($sourceJar, $staged)
        if ((Get-FileHash -LiteralPath $staged -Algorithm SHA256).Hash -cne $sourceHash) { throw '复制后的 SHA-256 校验失败。' }
        $before = Get-InstalledJar
        if ($installed.Hash -cne $before.Hash -or $installed.Name -ne $before.Name) {
            throw '安装期间原 JAR 已更换。请重新核对。'
        }
        if ($installed.Name) {
            # 原文件名保留在备份中，便于手动还原。任何时候都不能同时启用新旧两个模组。
            $backupName = $installed.Name + '.' + [DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss-fff') + '.bak'
            $backup = Join-Path $instance.FullName $backupName
            if ($installed.Name -ne $jarName) {
                $legacy = Join-Path $mods.FullName $installed.Name
                [IO.File]::Move($legacy, $backup)
                try {
                    [IO.File]::Move($staged, $targetJar)
                } catch {
                    if (!(Test-Path -LiteralPath $targetJar)) { [IO.File]::Move($backup, $legacy) }
                    throw
                }
            } else {
                [IO.File]::Replace($staged, $targetJar, $backup)
            }
            Write-Output "原 JAR 已备份到 $backup"
        } else {
            [IO.File]::Move($staged, $targetJar)
        }
        if (!(Test-PackageInstalled (Get-InstalledJar))) { throw '正式实例 JAR 的 SHA-256 校验失败。' }
    } finally {
        if ([IO.File]::Exists($staged)) { [IO.File]::Delete($staged) }
    }
    Write-Output '安装完成。双击 start-production-package.cmd 打开 HMCL。'
} finally {
    if ($locked) { $mutex.ReleaseMutex() }
    $mutex.Dispose()
}
