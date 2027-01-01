#Requires -Version 7.2
param(
    [ValidateSet('Prepare','Bind','Install','Start')][string]$Action='Prepare',
    [string]$PackRoot='D:\Minecraft\GT_New_Horizons_2.9.1_Java_17-26',
    [string]$Java='D:\Java\zulu17.60.17-ca-jdk17.0.16-win_x64\bin\java.exe',
    [switch]$CheckOnly
)
$ErrorActionPreference='Stop'
$project=Split-Path -Parent $PSScriptRoot
$root=Join-Path $project 'build\test-instance-r18'
$client=Join-Path $root 'client'
$jarName='better-auto-steve-0.1.1.jar'
$package=Join-Path $root "package\$jarName"
$target=Join-Path $client "mods\$jarName"
$manifest=Join-Path $client 'runtime.json'
$binding=Join-Path $client 'package.sha256'
$launch=Join-Path $client 'client.args'
$distribution='GT_New_Horizons_2.9.1_Java_17-26.zip'
$releaseHash='998875D413ED5D9B16FED9992844B61DCB82E819A15EA56E4EB868F68EA98327'
$legacyHashes=@(
    'CF15AD8FDBDA86CF50DD300C728007EDDD7B3985E6CE1F99DB1122C32EF28D80'
    'D59CDEB8730F8E70F2FD56D78DBA6EC44597E632C31AC0E0D24F90BEE4427401'
    '97EDDBC6F204A10D44160CAB525715AA84A96C0B0642A67679D948DE6ED2091E'
    '94FDC61E7769C451B0E76AD11416FF5442D555CBF7D311EC29A14C5742D2E1AE'
    '1A09C8029B93E51A30D6C200A87BE705B3EF4CFD16E037279191F40CF25CF7AE'
    'D638A0A928214BF79143B2E7BD3FB0507096AC87576B61010F30BF747D9EDEFC'
    '1362D91AC280E8EEC8FF07D9B553E3C5D064035576AFD7D4ECAF2B97B3E6013F'
    '5989146D79FF20725A178E01FE4DAFBD9309AF8A797006F8A18EC7467552F2F9'
    'F8E81FA6B53163BFE886BB2B3C2A7A813AFB7A698E67AD8368F600EBF0283AA4'
    '19874F634019CD95ED97296548D491947BDEBECADB128686320F10614C740E28'
    'AD841314CF58C5D3EC4467E5C7DA1FA0490A82409B34025669F863699A405582'
    '840D02563FDB257EA8FA9DFFBA7CF94695E0B86E91CF656A0E4BB346A90ED369'
    'E271E3AECC29F3A829E446E2F4A57F83CF971D9D1D1B2F6E4800B6DCD8E7E4BD'
    '646213CF607E8E1F8085178E6297E97CA93A63BE2E8DD45D69A5D833FEBC738A'
)
$backupRoot=Join-Path $root 'package-backups'

function Assert-LocalPath([string]$path,[bool]$folder) {
    $item=Get-Item -LiteralPath $path -Force
    if ($item.PSIsContainer -ne $folder -or $item.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "Unexpected file or junction at $path"
    }
}

function Update-LegacyClient([string]$path,[string]$legacyHash) {
    if (!(Test-Path -LiteralPath $backupRoot)) { $null=[IO.Directory]::CreateDirectory($backupRoot) }
    Assert-LocalPath $backupRoot $true
    $backup=Join-Path $backupRoot "client-$jarName.$($legacyHash.Substring(0,12)).$([guid]::NewGuid().ToString('N')).bak"
    # 先核对新副本，再在同一卷上替换已知旧包。备份和暂存均不进入 mods。
    $stage="$backup.tmp"
    [IO.File]::Copy($package,$stage)
    try{
        Assert-LocalPath $path $false
        if((Get-FileHash -LiteralPath $stage).Hash -cne $hash -or (Get-FileHash -LiteralPath $path).Hash -cne $legacyHash){
            throw 'Package changed before replacement. No upgrade performed.'
        }
        [IO.File]::Replace($stage,$path,$backup)
    }finally{
        if(Test-Path -LiteralPath $stage){[IO.File]::Delete($stage)}
    }
}

function Get-ClientLibraries($profile,[string]$minecraft) {
    # HMCL 的后定义覆盖旧库，例如 Guava 17 必须覆盖 15。入口直接使用 RFB。
    $selected=[ordered]@{}
    foreach($library in $profile.libraries){
        $parts=$library.name.Split(':')
        if($parts[0] -eq 'org.jackhuang.hmcl' -or $parts[1] -match '-natives-windows-(arm64|x86)$'){continue}
        $key=$parts[0]+':'+$parts[1]
        if($parts.Count -gt 3){$key+=':'+$parts[3]}
        $selected[$key]=$library
    }
    foreach($lib in $selected.Values){
        $allowed=-not [bool]$lib.rules
        foreach($rule in $lib.rules){
            if((!$rule.os.name -or $rule.os.name -eq 'windows') -and (!$rule.os.arch -or 'amd64' -match $rule.os.arch)){
                $allowed=$rule.action -eq 'allow'
            }
        }
        if(!$allowed -or ($lib.downloads.classifiers -and !$lib.downloads.artifact)){continue}
        $relative=$lib.downloads.artifact.path
        if(!$relative){
            $parts=$lib.name.Split(':')
            $name=$parts[1]+'-'+$parts[2]
            if($parts.Count -gt 3){$name+='-'+$parts[3]}
            $relative=$parts[0].Replace('.','/')+'/'+$parts[1]+'/'+$parts[2]+'/'+$name+'.jar'
        }
        $source=Join-Path $minecraft "libraries\$relative"
        Assert-LocalPath $source $false
        if($lib.downloads.artifact.sha1 -and (Get-FileHash -LiteralPath $source -Algorithm SHA1).Hash -ne $lib.downloads.artifact.sha1){
            throw "Library checksum differs from launcher metadata: $relative"
        }
        $source
    }
}

function New-ClientFiles([string]$stage){
    $minecraft=Join-Path $PackRoot '.minecraft'
    $version=Join-Path $minecraft 'versions\GT New Horizons 2.9.1'
    $profile=Get-Content -Raw -LiteralPath (Join-Path $version 'GT New Horizons 2.9.1.json') | ConvertFrom-Json
    $archive=Join-Path $PackRoot $distribution
    if((Get-FileHash -LiteralPath $archive).Hash -cne $releaseHash){throw 'Expected the clean GTNH 2.9.1 MultiMC distribution archive.'}
    $vanilla=Join-Path $version 'GT New Horizons 2.9.1.jar'
    if((Get-FileHash -LiteralPath $vanilla -Algorithm SHA1).Hash -ne $profile.downloads.client.sha1){throw 'Minecraft client SHA1 mismatch.'}
    $libs=@(Get-ClientLibraries $profile $minecraft)+@($vanilla)
    $natives='natives-windows-x86_64'
    $assets='runtime\assets'
    $classpath=[Collections.Generic.List[string]]::new()
    $null=[IO.Directory]::CreateDirectory((Join-Path $stage 'runtime\classpath'))
    foreach($lib in $libs){
        $relative='runtime\classpath\'+[IO.Path]::GetFileName($lib)
        [IO.File]::Copy($lib,(Join-Path $stage $relative))
        $classpath.Add((Join-Path $client $relative))
    }
    foreach($folder in @($natives,'falsepattern')){
        $null=[IO.Directory]::CreateDirectory((Join-Path $stage $folder))
        $filter=if($folder -eq $natives){'*.dll'}else{'*.jar'}
        foreach($file in Get-ChildItem -LiteralPath (Join-Path $version $folder) -File -Filter $filter){
            Assert-LocalPath $file.FullName $false
            [IO.File]::Copy($file.FullName,(Join-Path $stage "$folder\$($file.Name)"))
        }
    }
    # 仅携带此版资产索引列出的资源。无启动器账号、皮肤缓存或历史游戏目录。
    $index='indexes\1.7.10.json'
    $sourceIndex=Join-Path $minecraft "assets\$index"
    if((Get-FileHash -LiteralPath $sourceIndex -Algorithm SHA1).Hash -ne $profile.assetIndex.sha1){throw 'Asset index SHA1 mismatch.'}
    $null=[IO.Directory]::CreateDirectory((Join-Path $stage "$assets\indexes"))
    [IO.File]::Copy($sourceIndex,(Join-Path $stage "$assets\$index"))
    $entries=(Get-Content -LiteralPath $sourceIndex -Raw|ConvertFrom-Json -AsHashtable).objects
    foreach($hash in ($entries.Values.hash | Sort-Object -Unique)){
        $relative='objects\'+$hash.Substring(0,2)+'\'+$hash
        $dest=Join-Path $stage "$assets\$relative"
        $null=[IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($dest))
        [IO.File]::Copy((Join-Path $minecraft "assets\$relative"),$dest)
        if((Get-FileHash -LiteralPath $dest -Algorithm SHA1).Hash -ne $hash){throw "Asset checksum mismatch $hash"}
    }
    # 只从发行包解压配置和模组。拒绝文件越界及重复目标。
    $zip=[IO.Compression.ZipFile]::OpenRead($archive)
    try{
        $prefix='GT New Horizons 2.9.1/.minecraft/'
        foreach($entry in $zip.Entries){
            if(!$entry.Name -or !$entry.FullName.StartsWith($prefix,[StringComparison]::Ordinal)){continue}
            $relative=$entry.FullName.Substring($prefix.Length)
            # 发行包两份俄语文件内容相同，Windows 文件名不区分大小写，保留标准 ru_RU。
            if($relative -ceq 'config/txloader/load/extrautils/lang/ru_Ru.lang'){continue}
            if($relative -notmatch '^(config/|mods/|scripts/|journeymap/|resourcepacks/|serverutilities/|GregTech_[a-zA-Z_]+\.lang$)'){continue}
            $dest=[IO.Path]::GetFullPath((Join-Path $stage $relative))
            if(!$dest.StartsWith($stage+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'Archive path escaped the isolated client.'}
            $null=[IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($dest))
            [IO.Compression.ZipFileExtensions]::ExtractToFile($entry,$dest,$false)
        }
    }finally{$zip.Dispose()}
    $opts=[Collections.Generic.List[string]]::new()
    $opts.Add('-Xms1G')
    $opts.Add('-Xmx8G')
    foreach($arg in $profile.arguments.jvm){
        if($arg -isnot [string] -or $arg -in @('-cp','${classpath}') -or $arg.StartsWith('-Dhmcl.mmc.bootstrap=')){continue}
        $opts.Add($arg.Replace('${natives_directory}',(Join-Path $client $natives)).Replace('${launcher_name}','BASReview').Replace('${launcher_version}','r18'))
    }
    # UUID 采用 Java OfflinePlayer:BASReview 的名字映射；不读取真实账号。
    $opts.AddRange([string[]]@('-cp',($classpath -join ';'),'com.gtnewhorizons.retrofuturabootstrap.MainStartOnFirstThread',
        '--username','BASReview','--version','GTNH-2.9.1-BAS-Review','--gameDir',$client,
        '--assetsDir',(Join-Path $client $assets),'--assetIndex','1.7.10','--uuid','2159d7fd79023673985ed19435fc1200',
        '--accessToken','0','--userProperties','{}','--userType','legacy','--tweakClass','cpw.mods.fml.common.launcher.FMLTweaker',
        '--width','1280','--height','720'))
    $lines=@($opts|ForEach-Object{'"'+$_.Replace('\','/').Replace('"','\"')+'"'})
    [IO.File]::WriteAllLines((Join-Path $stage 'client.args'),[string[]]$lines)
    [IO.File]::WriteAllLines((Join-Path $stage 'options.txt'),[string[]]@('lang:zh_CN','difficulty:0','pauseOnLostFocus:false'))
    $files=[ordered]@{}
    foreach($dir in @('runtime','falsepattern',$natives,'mods')){
        foreach($file in Get-ChildItem -LiteralPath (Join-Path $stage $dir) -File -Recurse){
            $files[[IO.Path]::GetRelativePath($stage,$file.FullName)]=(Get-FileHash -LiteralPath $file.FullName).Hash
        }
    }
    $files['client.args']=(Get-FileHash -LiteralPath (Join-Path $stage 'client.args')).Hash
    [ordered]@{instance=$client;java=$Java;classpath=$classpath;files=$files} | ConvertTo-Json -Depth 5 |
        Set-Content -LiteralPath (Join-Path $stage 'runtime.json') -Encoding utf8NoBOM
}

function New-ClientEntrypoints {
    foreach($op in @('Install','Start')){
        $command='"%pwsh%" -NoProfile -ExecutionPolicy Bypass -File "%~dp0..\..\tools\prepare-test-client.ps1" -Action '+$op+' %*'
        $lines=@('@echo off','setlocal','set "pwsh=pwsh.exe"','where.exe pwsh.exe >nul 2>&1',
            'if errorlevel 1 set "pwsh=%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\native\powershell\pwsh.exe"',
            $command,'set "result=%errorlevel%"','if not "%~1"=="-CheckOnly" pause','exit /b %result%')
        [IO.File]::WriteAllLines((Join-Path $root "$op-Client.cmd"),[string[]]$lines,[Text.Encoding]::ASCII)
    }
}

if($Action -eq 'Prepare' -and !$CheckOnly){
    Assert-LocalPath $Java $false
    $buildDir=Join-Path $project 'build'
    $null=[IO.Directory]::CreateDirectory($buildDir)
    Assert-LocalPath $buildDir $true
    $null=[IO.Directory]::CreateDirectory($root)
    Assert-LocalPath $root $true
    if(Test-Path -LiteralPath $client){throw 'Existing isolated client preserved. Use Bind to select a package.'}
    $stage=Join-Path $root ('client-prepare-'+[guid]::NewGuid().ToString('N'))
    $null=[IO.Directory]::CreateDirectory($stage)
    try{
        New-ClientFiles $stage
        [IO.Directory]::Move($stage,$client)
    }finally{
        if((Test-Path -LiteralPath $stage) -and (Resolve-Path -LiteralPath $stage).Path -ceq $stage -and
           (Split-Path -Parent $stage) -ceq $root -and (Split-Path -Leaf $stage) -cmatch '^client-prepare-[a-f0-9]{32}$'){
            Assert-LocalPath $stage $true
            Remove-Item -LiteralPath $stage -Recurse -Force
        }
    }
    New-ClientEntrypoints
}
foreach($dir in @((Join-Path $project 'build'),$root,$client,(Join-Path $client 'mods'))){Assert-LocalPath $dir $true}
Assert-LocalPath $manifest $false
$runtime=Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json -AsHashtable
if($runtime.instance -cne $client -or $runtime.classpath.Count -ne 66 -or $runtime.files.Count -ne 1008){
    throw 'Wrong client instance or incomplete GTNH 2.9.1 runtime manifest.'
}
Assert-LocalPath $runtime.java $false
foreach($entry in $runtime.files.GetEnumerator()){
    $path=Join-Path $client $entry.Key
    if((Get-FileHash -LiteralPath $path).Hash -cne $entry.Value){throw "Client file changed: $path"}
}
$raw=[IO.File]::ReadAllText($launch)
if($raw.Contains('-Dgtnhwalking.devBridge') -or $raw.Contains('${') -or !$raw.Contains($client.Replace('\','/'))){throw 'Invalid isolated launch parameters.'}
foreach($dependency in @('mods\NotEnoughItems-2.8.175-GTNH.jar','mods\gregtech-5.09.54.275.jar','falsepattern\it.unimi.dsi-fastutil-8.5.18.jar','runtime\classpath\lwjgl3ify-3.1.0-forgePatches.jar')){
    Assert-LocalPath (Join-Path $client $dependency) $false
}
Write-Output "Client verified: $client | $($runtime.classpath.Count) classpath entries | $($runtime.files.Count) files | $($runtime.java)"
if($Action -eq 'Prepare'){return}
Assert-LocalPath (Join-Path $root 'package') $true
Assert-LocalPath $package $false
$hash=(Get-FileHash -LiteralPath $package).Hash
if($Action -eq 'Bind'){
    # 只在开发者绑定交付包时核验构建。玩家安装和启动继续使用已绑定的哈希。
    $record=Join-Path $project 'build\latest-build.json'
    Assert-LocalPath $record $false
    $build=Get-Content -LiteralPath $record -Raw | ConvertFrom-Json -AsHashtable
    if($build.testsSkipped -isnot [bool] -or $build.testsSkipped -or $build.outputSha256 -isnot [string] -or
       $build.outputSha256 -cne $hash -or $build.passedTests -isnot [array]){
        throw 'Missing regression results for this package SHA256.'
    }
    foreach($required in @(
        'org.betterautosteve.client.TaskRuntimeHostRemoteLifecycleTest',
        'org.betterautosteve.client.RemoteSupplyParityTest',
        'org.betterautosteve.client.RemoteChainTest',
        'org.betterautosteve.client.RemoteScheduleTest',
        'org.betterautosteve.client.RemoteBatchParityTest',
        'org.betterautosteve.client.RemoteActionsTest',
        'org.betterautosteve.client.ConfiguredOutputStockTest',
        'org.betterautosteve.network.RemoteProtocolTest',
        'org.betterautosteve.client.ChainPreflightTest',
        'org.betterautosteve.client.ChainReportDialogTest',
        'org.betterautosteve.client.RemoteShortageUiTest',
        'org.betterautosteve.client.RemoteBackpackTest',
        'org.betterautosteve.client.FluidCarrierPlanTest',
        'org.betterautosteve.client.SerialFluidCombinationTest',
        'org.betterautosteve.client.RemoteMachineTest',
        'org.betterautosteve.client.RemoteMoldSwapTest',
        'org.betterautosteve.client.RemoteDisplacedInputTest',
        'org.betterautosteve.client.RemoteBatchPickupTest',
        'org.betterautosteve.client.RemoteOutputParityTest',
        'org.betterautosteve.client.RemoteSpaceYieldTest',
        'org.betterautosteve.inventory.OutputTankReadTest',
        'org.betterautosteve.client.RemoteBenchParityTest',
        'org.betterautosteve.client.RemoteOpeningTest',
        'org.betterautosteve.client.RemoteBindingTest',
        'org.betterautosteve.network.RemoteStockAccessTest',
        'org.betterautosteve.network.ServerCraftTest',
        'org.betterautosteve.client.RemoteReceiptTest',
        'org.betterautosteve.client.RemoteFluidReadTest',
        'org.betterautosteve.client.RemoteConfigProbeTest',
        'org.betterautosteve.client.RemoteLayoutReadTest',
        'org.betterautosteve.client.RemoteCapabilityReadTest',
        'org.betterautosteve.client.NativeFluidSlotTest',
        'org.betterautosteve.client.SerialFreshStartHostTest',
        'org.betterautosteve.client.LegacyElevatorInputTest',
        'org.betterautosteve.client.RemoteWalkingTest',
        'org.betterautosteve.inventory.InteractionReachTest',
        'org.betterautosteve.client.BoundedWalkingNavigatorTest',
        'org.betterautosteve.client.TaskRuntimeHostTest',
        'org.betterautosteve.client.SerialRouteWorldPortTest',
        'org.betterautosteve.client.SegmentedWalkingTest',
        'org.betterautosteve.client.NativeConfigurationWindowTest',
        'org.betterautosteve.client.RemoteChestWindowTest',
        'org.betterautosteve.client.RemoteWindowTest',
        'org.betterautosteve.inventory.ServerFluidTransferTest',
        'org.betterautosteve.inventory.ServerItemTransferTest')){
        if($build.passedTests -cnotcontains $required){throw "Missing regression test: $required"}
    }
    if(Test-Path -LiteralPath $binding){Assert-LocalPath $binding $false}
    if(!$CheckOnly){[IO.File]::WriteAllText($binding,$hash)}
    Write-Output "Client package SHA256 $hash"
    return
}
Assert-LocalPath $binding $false
if([IO.File]::ReadAllText($binding) -cne $hash){throw 'Package SHA256 differs from this client release.'}
$mutex=[Threading.Mutex]::new($false,'Local\BASReviewClient-r18')
$owns=$false
try{
    try{$owns=$mutex.WaitOne(0)}catch [Threading.AbandonedMutexException]{$owns=$true}
    if(!$owns){throw 'The r18 client is already running.'}
    $installed=Test-Path -LiteralPath $target
    $upgrade=$false
    if($installed){
        Assert-LocalPath $target $false
        $installedHash=(Get-FileHash -LiteralPath $target).Hash
        if($installedHash -cne $hash -and $installedHash -cin $legacyHashes){$upgrade=$true}
        elseif($installedHash -cne $hash){throw 'Existing mod differs from this package and is not a known legacy r18 release. No changes made.'}
    }
    if($CheckOnly){Write-Output "$Action verified | installed=$installed | upgradeRequired=$upgrade | SHA256=$hash | no launch";return}
    if($Action -eq 'Install'){
        if($upgrade){Update-LegacyClient $target $installedHash}
        if(!$installed){
            [IO.File]::Copy($package,$target)
            if((Get-FileHash -LiteralPath $target).Hash -cne $hash){throw 'Client installation checksum mismatch.'}
        }
        Write-Output 'Installed in r18 client. Multiplayer: run Start-Dual.cmd, wait for Done, then run Start-Client.cmd. Single player: run Start-Client.cmd.'
        return
    }
    if(!$installed -or $upgrade){throw 'Run Install-Client.cmd first.'}
    Set-Location -LiteralPath $client
    & $runtime.java ('@'+$launch)
    exit $LASTEXITCODE
}finally{
    if($owns){$mutex.ReleaseMutex()}
    $mutex.Dispose()
}
