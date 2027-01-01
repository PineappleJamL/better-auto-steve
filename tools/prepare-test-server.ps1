#Requires -Version 7.2
param(
    [ValidateSet('Prepare','Dual','Legacy')][string]$Action='Prepare',
    [string]$Java='D:\Java\zulu17.60.17-ca-jdk17.0.16-win_x64\bin\java.exe',
    [switch]$CheckOnly
)
$ErrorActionPreference='Stop'
$build=Join-Path (Split-Path -Parent $PSScriptRoot) 'build'
$root=Join-Path $build 'test-instance-r18'
$server=Join-Path $root 'server'
$source=Join-Path $server 'source'
$jarName='better-auto-steve-0.1.1.jar'
$release='GT_New_Horizons_2.9.1_Server_Java_17-26.zip'
$archive=Join-Path $source $release
$sha256='DF20C7BB5423F1B5170047498D4278AD8342AEF7632B0BACF7352E100296CAE0'
$manifest=Join-Path $server 'runtime.json'
$mods=Join-Path $server 'mods'
$properties=Join-Path $server 'server.properties'
$eula=Join-Path $server 'eula.txt'
$account='BASReview'
$uuid='2159d7fd-7902-3673-985e-d19435fc1200'
$settings=[ordered]@{
    'server-ip'='127.0.0.1'; 'server-port'='25585'; 'online-mode'='false'; 'white-list'='true'
    'enable-query'='false'; 'enable-rcon'='false'; 'enable-command-block'='false'
    'level-name'='bas-review'; 'difficulty'='0'; 'gamemode'='1'; 'max-players'='1'
    'spawn-protection'='0'; 'snooper-enabled'='false'; 'motd'='GTNH 2.9.1 BAS local test'
}

function Assert-ServerPath([string]$path,[bool]$folder) {
    $item=Get-Item -LiteralPath $path -Force
    if($item.PSIsContainer -ne $folder -or $item.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)){
        throw "Unexpected file or junction at $path"
    }
}

function Update-LegacyServer([string]$path,[string]$legacyHash) {
    if (!(Test-Path -LiteralPath $backupRoot)) { $null=[IO.Directory]::CreateDirectory($backupRoot) }
    Assert-ServerPath $backupRoot $true
    $backup=Join-Path $backupRoot "server-$jarName.$($legacyHash.Substring(0,12)).$([guid]::NewGuid().ToString('N')).bak"
    # 先核对新副本，再在同一卷上替换已知旧包。备份和暂存均不进入 mods。
    $stage="$backup.tmp"
    [IO.File]::Copy($package,$stage)
    try{
        Assert-ServerPath $path $false
        if((Get-FileHash -LiteralPath $stage).Hash -cne $hash -or (Get-FileHash -LiteralPath $path).Hash -cne $legacyHash){
            throw 'Package changed before replacement. No upgrade performed.'
        }
        [IO.File]::Replace($stage,$path,$backup)
    }finally{
        if(Test-Path -LiteralPath $stage){[IO.File]::Delete($stage)}
    }
}

function New-ServerFiles {
    if(Get-ChildItem -LiteralPath $server -Force | Where-Object Name -ne 'source'){
        throw 'Existing server files preserved. Use a new, empty test directory.'
    }
    Assert-ServerPath $Java $false
    if(!(Test-Path -LiteralPath $archive)){
        $part=Join-Path $source ([guid]::NewGuid().ToString('N')+'.part')
        & curl.exe -fLsS --max-time 1200 --retry 2 -o $part "https://downloads.gtnewhorizons.com/ServerPacks/$release"
        if($LASTEXITCODE -ne 0 -or (Get-FileHash -LiteralPath $part).Hash -cne $sha256){
            throw 'GTNH server pack download or SHA256 verification failed.'
        }
        [IO.File]::Move($part,$archive)
    }
    Assert-ServerPath $archive $false
    if((Get-FileHash -LiteralPath $archive).Hash -cne $sha256){throw 'Unexpected GTNH server archive.'}
    # 固定发行包。只向空目录展开，不覆盖以前的世界、EULA 或白名单。
    [IO.Compression.ZipFile]::ExtractToDirectory($archive,$server)
    $lines=[IO.File]::ReadAllLines($properties)
    $configured=foreach($line in $lines){
        $key=$line.Split('=')[0]
        if($settings.Contains($key)){"$key=$($settings[$key])"}else{$line}
    }
    [IO.File]::WriteAllLines($properties,[string[]]$configured,[Text.Encoding]::ASCII)
    # 白名单采用与隔离客户端相同的 OfflinePlayer:BASReview UUID，不授予 OP。
    $white=ConvertTo-Json -InputObject @(@{name=$account;uuid=$uuid})
    [IO.File]::WriteAllText((Join-Path $server 'whitelist.json'),$white)
    $files=[ordered]@{}
    foreach($file in Get-ChildItem -LiteralPath $server -Recurse -File -Include '*.jar','java9args.txt'){
        $files[[IO.Path]::GetRelativePath($server,$file.FullName)]=(Get-FileHash -LiteralPath $file.FullName).Hash
    }
    if($files.Count -ne 246){throw "Expected 245 JARs plus java9args.txt, found $($files.Count) files."}
    @{instance=$server;java=$Java;releaseHash=$sha256;files=$files} | ConvertTo-Json -Depth 4 |
        Set-Content -LiteralPath $manifest -Encoding utf8
}

function New-ServerEntrypoints {
    foreach($mode in @('Dual','Legacy')){
        $command='"%pwsh%" -NoProfile -ExecutionPolicy Bypass -File "%~dp0..\..\tools\prepare-test-server.ps1" -Action '+$mode+' %*'
        $lines=@('@echo off','setlocal','set "pwsh=pwsh.exe"','where.exe pwsh.exe >nul 2>&1',
            'if errorlevel 1 set "pwsh=%USERPROFILE%\.cache\codex-runtimes\codex-primary-runtime\dependencies\native\powershell\pwsh.exe"',
            $command,'set "result=%errorlevel%"','if not "%~1"=="-CheckOnly" pause','exit /b %result%')
        [IO.File]::WriteAllLines((Join-Path $root "Start-$mode.cmd"),[string[]]$lines,[Text.Encoding]::ASCII)
    }
}

function Assert-LocalServer {
    foreach($file in @($manifest,$properties,$eula,(Join-Path $server 'whitelist.json'))){Assert-ServerPath $file $false}
    $values=@{}
    foreach($line in [IO.File]::ReadAllLines($properties)){
        if(!$line.Trim() -or $line -match '^\s*[#!]'){continue}
        if($line -cnotmatch '^([A-Za-z0-9_.-]+)=(.*)$' -or $line.EndsWith('\') -or $values.ContainsKey($Matches[1])){
            throw "Ambiguous server.properties. Restore the isolated settings."
        }
        $parts=$line.Split('=',2)
        $values[$parts[0]]=$parts[1]
    }
    foreach($key in $settings.Keys){
        if($values[$key] -cne $settings[$key]){throw "Expected isolated setting $key=$($settings[$key])"}
    }
    $white=Get-Content -LiteralPath (Join-Path $server 'whitelist.json') -Raw | ConvertFrom-Json -NoEnumerate
    if($white -isnot [array] -or $white.Count -ne 1 -or $white[0].name -cne $account -or $white[0].uuid -cne $uuid){
        throw 'Expected only the BASReview offline test profile in whitelist.json.'
    }
    $world=Join-Path $server $settings['level-name']
    if(Test-Path -LiteralPath $world){Assert-ServerPath $world $true}
    $runtime=Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json -AsHashtable
    if($runtime.instance -cne $server -or $runtime.releaseHash -cne $sha256 -or $runtime.files.Count -ne 246){
        throw 'Expected the isolated GTNH 2.9.1 server.'
    }
    Assert-ServerPath $runtime.java $false
    foreach($entry in $runtime.files.GetEnumerator()){
        $path=Join-Path $server $entry.Key
        Assert-ServerPath $path $false
        if((Get-FileHash -LiteralPath $path).Hash -cne $entry.Value){throw "Server launch dependency changed: $path"}
    }
    $runtime.java
}

foreach($dir in @($build,$root,$server,$source)){
    if($Action -eq 'Prepare' -and !$CheckOnly){$null=[IO.Directory]::CreateDirectory($dir)}
    Assert-ServerPath $dir $true
}
if($Action -eq 'Prepare' -and !$CheckOnly){
    if(!(Test-Path -LiteralPath $manifest)){New-ServerFiles}
    New-ServerEntrypoints
}
Assert-ServerPath $mods $true
$runner=Assert-LocalServer
$accepted=[bool]([IO.File]::ReadAllLines($eula) -cmatch '^eula=true$')
Write-Output "GTNH 2.9.1 | $server | $runner | 127.0.0.1:25585 | $account | EULA=$accepted"
if($Action -eq 'Prepare'){return}

$package=Join-Path $root "package\$jarName"
$binding=Join-Path $root 'client\package.sha256'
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
$active=Join-Path $mods $jarName
$inactive=Join-Path $source "$jarName.disabled"
foreach($folder in @('package','client')){Assert-ServerPath (Join-Path $root $folder) $true}
foreach($file in @($package,$binding)){Assert-ServerPath $file $false}
$hash=(Get-FileHash -LiteralPath $package).Hash
if([IO.File]::ReadAllText($binding) -cne $hash){throw 'The test client and server package hashes differ.'}
$mutex=[Threading.Mutex]::new($false,'Local\BASReviewServer-r18')
$owns=$false
try{
    try{$owns=$mutex.WaitOne(0)}catch [Threading.AbandonedMutexException]{$owns=$true}
    if(!$owns){throw 'The test server is already running. Type stop in its console before switching modes.'}
    if([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port -contains 25585){
        throw 'TCP port 25585 is in use. No changes made.'
    }
    foreach($candidate in Get-ChildItem -LiteralPath $mods -Recurse -File -Filter '*.jar'){
        if($candidate.Name -match 'better[-_]?auto[-_]?steve|gtnh[-_]?walking' -and $candidate.FullName -cne $active){
            throw "Unexpected second assistant JAR: $($candidate.FullName)"
        }
    }
    $installed=Test-Path -LiteralPath $active
    $parked=Test-Path -LiteralPath $inactive
    if($installed -and $parked){throw 'Two copies of the test mod found. No files changed.'}
    $upgradeRequired=$false
    if($installed -or $parked){
        $existing=if($installed){$active}else{$inactive}
        Assert-ServerPath $existing $false
        $fileHash=(Get-FileHash -LiteralPath $existing).Hash
        if($fileHash -cne $hash -and $fileHash -cnotin $legacyHashes){throw "Unrecognized server copy: $existing"}
        $upgradeRequired=$fileHash -cne $hash
    }
    if($CheckOnly){Write-Output "$Action verified | installed=$installed | parked=$parked | upgradeRequired=$upgradeRequired | SHA256=$hash | no launch";return}
    if(!$accepted){
        throw "Read https://aka.ms/MinecraftEULA and edit $eula yourself if you agree. Then retry."
    }
    # Legacy 仅用于检查未安装服务端模组时的禁用提示。
    if($Action -eq 'Legacy'){
        Write-Output 'Legacy negative test only. Automatic tasks are disabled. Use Start-Dual.cmd for multiplayer tasks.'
    }
    if($upgradeRequired){Update-LegacyServer $existing $fileHash}
    if($Action -eq 'Dual' -and !$installed){
        if($parked){[IO.File]::Move($inactive,$active)}else{[IO.File]::Copy($package,$active)}
    }elseif($Action -eq 'Legacy' -and $installed){
        [IO.File]::Move($active,$inactive)
    }
    if((Test-Path -LiteralPath $active) -ne ($Action -eq 'Dual') -or
        ($Action -eq 'Dual' -and (Get-FileHash -LiteralPath $active).Hash -cne $hash)){
        throw 'Test server mode verification failed.'
    }
    Write-Output "Starting $Action | local test only | type stop to save and quit"
    Set-Location -LiteralPath $server
    & $runner '-Xms6G' '-Xmx6G' '-Dfml.readTimeout=180' '-Duser.language=en' '@java9args.txt' -jar 'lwjgl3ify-forgePatches.jar' nogui
    exit $LASTEXITCODE
}finally{
    if($owns){$mutex.ReleaseMutex()}
    $mutex.Dispose()
}
