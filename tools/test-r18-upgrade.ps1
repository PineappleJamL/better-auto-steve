#Requires -Version 7.2
# 在独立临时目录运行两个脚本的副本。依赖、旧包、新包和 Java 入口均为夹具。
$ErrorActionPreference='Stop'
$id=[guid]::NewGuid().ToString('N')
$base=Join-Path ([IO.Path]::GetTempPath()) "bas-r18-$id"
$root=Join-Path $base 'build\test-instance-r18'
$tools=Join-Path $base 'tools'
$client=Join-Path $root 'client'
$server=Join-Path $root 'server'
$name='better-auto-steve-0.1.1.jar'
$target=Join-Path $client "mods\$name"
$active=Join-Path $server "mods\$name"
$parked=Join-Path $server "source\$name.disabled"
$package=Join-Path $root "package\$name"
$runner=Join-Path $base 'runner.ps1'
$marker=Join-Path $base 'launched'
function Assert-Case([bool]$ok,[string]$case){if(!$ok){throw "Failed: $case"}}
function Test-Action([string]$mode,[string]$expect,[bool]$check=$false,[bool]$fail=$false){
    $role=if($mode -in 'Install','Start','Bind'){'client'}else{'server'}
    $opts=@('-NoProfile','-File',(Join-Path $tools "prepare-test-$role.ps1"),'-Action',$mode)
    if($check){$opts+='-CheckOnly'}
    $out=(& (Join-Path $PSHOME 'pwsh.exe') @opts 2>&1 | Out-String)
    Assert-Case (($LASTEXITCODE -ne 0) -eq $fail -and $out -match $expect) "$mode $out"
}
try{
    foreach($dir in $tools,"$client\mods","$server\mods","$server\source","$root\package"){
        $null=[IO.Directory]::CreateDirectory($dir)
    }
    [IO.File]::WriteAllText($runner,'[IO.File]::WriteAllText((Join-Path $PSScriptRoot "launched"),"fake");exit 0')
    [IO.File]::WriteAllText($target,'previous')
    [IO.File]::WriteAllText($package,'current')
    $old=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'reach-fix')
    $reach=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'mui-fix')
    $mui=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v3')
    $v3=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v4')
    $v4=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v5')
    $v5=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v6')
    $v6=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'shortage')
    $shortage=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v7')
    $v7=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v8')
    $v8=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v9')
    $v9=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v10')
    $v10=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v11')
    $v11=(Get-FileHash $target).Hash
    [IO.File]::WriteAllText($target,'v12')
    $v12=(Get-FileHash $target).Hash
    $versions=[ordered]@{v4=$v4;v5=$v5;v6=$v6;shortage=$shortage;v7=$v7;v8=$v8;v9=$v9;v10=$v10;v11=$v11;v12=$v12}
    [IO.File]::WriteAllText($target,'mui-fix')
    $new=(Get-FileHash $package).Hash
    [IO.File]::WriteAllText("$client\package.sha256",$new)
    foreach($role in 'client','server'){
        $file="prepare-test-$role.ps1"
        $script=[IO.File]::ReadAllText((Join-Path $PSScriptRoot $file))
        $script=$script.Replace('CF15AD8FDBDA86CF50DD300C728007EDDD7B3985E6CE1F99DB1122C32EF28D80',$old)
        $script=$script.Replace('D59CDEB8730F8E70F2FD56D78DBA6EC44597E632C31AC0E0D24F90BEE4427401',$reach)
        $script=$script.Replace('97EDDBC6F204A10D44160CAB525715AA84A96C0B0642A67679D948DE6ED2091E',$mui)
        $script=$script.Replace('94FDC61E7769C451B0E76AD11416FF5442D555CBF7D311EC29A14C5742D2E1AE',$v3)
        $script=$script.Replace('1A09C8029B93E51A30D6C200A87BE705B3EF4CFD16E037279191F40CF25CF7AE',$v4)
        $script=$script.Replace('D638A0A928214BF79143B2E7BD3FB0507096AC87576B61010F30BF747D9EDEFC',$v5)
        $script=$script.Replace('1362D91AC280E8EEC8FF07D9B553E3C5D064035576AFD7D4ECAF2B97B3E6013F',$v6)
        $script=$script.Replace('5989146D79FF20725A178E01FE4DAFBD9309AF8A797006F8A18EC7467552F2F9',$shortage)
        $script=$script.Replace('F8E81FA6B53163BFE886BB2B3C2A7A813AFB7A698E67AD8368F600EBF0283AA4',$v7)
        $script=$script.Replace('19874F634019CD95ED97296548D491947BDEBECADB128686320F10614C740E28',$v8)
        $script=$script.Replace('AD841314CF58C5D3EC4467E5C7DA1FA0490A82409B34025669F863699A405582',$v9)
        Assert-Case ($script.Contains($v9)) "$role missing r18 v9 upgrade hash"
        $script=$script.Replace('840D02563FDB257EA8FA9DFFBA7CF94695E0B86E91CF656A0E4BB346A90ED369',$v10)
        Assert-Case ($script.Contains($v10)) "$role missing r18 v10 upgrade hash"
        $script=$script.Replace('E271E3AECC29F3A829E446E2F4A57F83CF971D9D1D1B2F6E4800B6DCD8E7E4BD',$v11)
        Assert-Case ($script.Contains($v11)) "$role missing r18 v11 upgrade hash"
        $script=$script.Replace('646213CF607E8E1F8085178E6297E97CA93A63BE2E8DD45D69A5D833FEBC738A',$v12)
        Assert-Case ($script.Contains($v12)) "$role missing r18 v12 upgrade hash"
        $script=$script.Replace('ReviewClient-r18',"ReviewClient-$id").Replace('ReviewServer-r18',"ReviewServer-$id")
        $script=$script.Replace('-contains 25585','-contains -1').Replace('Count -ne 1008','Count -ne 1').Replace('Count -ne 246','Count -ne 1')
        [IO.File]::WriteAllText((Join-Path $tools $file),$script)
    }
    foreach($item in 'mods\NotEnoughItems-2.8.175-GTNH.jar','mods\gregtech-5.09.54.275.jar','falsepattern\it.unimi.dsi-fastutil-8.5.18.jar','runtime\classpath\lwjgl3ify-3.1.0-forgePatches.jar'){
        $path=Join-Path $client $item
        $null=[IO.Directory]::CreateDirectory((Split-Path $path -Parent))
        [IO.File]::WriteAllText($path,'dependency')
    }
    [IO.File]::WriteAllText("$client\client.args",$client.Replace('\','/'))
    @{instance=$client;java=$runner;classpath=@(1..66);files=@{'client.args'=(Get-FileHash "$client\client.args").Hash}} |
        ConvertTo-Json -Depth 4 | Set-Content "$client\runtime.json"
    $lines=[regex]::Matches($script,"'([\w-]+)'='([^']+)'") | ForEach-Object { $_.Groups[1].Value+'='+$_.Groups[2].Value }
    [IO.File]::WriteAllLines("$server\server.properties",[string[]]$lines)
    [IO.File]::WriteAllText("$server\whitelist.json",'[{"name":"BASReview","uuid":"2159d7fd-7902-3673-985e-d19435fc1200"}]')
    [IO.File]::WriteAllText("$server\eula.txt",'eula=true')
    @{instance=$server;java=$runner;releaseHash='DF20C7BB5423F1B5170047498D4278AD8342AEF7632B0BACF7352E100296CAE0'
        files=@{'server.properties'=(Get-FileHash "$server\server.properties").Hash}}|ConvertTo-Json -Depth 4|Set-Content "$server\runtime.json"
    $record=Join-Path $base 'build\latest-build.json'
    $binding=Join-Path $client 'package.sha256'
    [IO.File]::WriteAllText($binding,$v6)
    Test-Action Bind 'latest-build' $false $true
    $tests=@('org.betterautosteve.client.TaskRuntimeHostRemoteLifecycleTest',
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
        'org.betterautosteve.inventory.ServerItemTransferTest')
    foreach($bad in @('skipped','hash')+$tests){
        $passed=@($tests -cne $bad)
        @{outputSha256=if($bad -eq 'hash'){$old}else{$new};testsSkipped=($bad -eq 'skipped');passedTests=$passed} |
            ConvertTo-Json | Set-Content $record
        Test-Action Bind 'regression' $false $true
        Assert-Case ([IO.File]::ReadAllText($binding) -ceq $v6) 'invalid regression evidence preserves binding'
    }
    @{outputSha256=$new;testsSkipped=$false;passedTests=$tests} | ConvertTo-Json | Set-Content $record
    Test-Action Bind 'Client package SHA256' $true
    Assert-Case ([IO.File]::ReadAllText($binding) -ceq $v6) 'binding precheck'
    Test-Action Bind 'Client package SHA256'
    Assert-Case ([IO.File]::ReadAllText($binding) -ceq $new -and !(Test-Path $marker)) 'tested package bound'
    [IO.File]::Delete($record)
    Test-Action Install 'upgradeRequired=True' $true
    Assert-Case (!(Test-Path "$root\package-backups") -and (Get-FileHash $target).Hash -eq $mui) 'MUI client precheck'
    [IO.File]::WriteAllText($target,'reach-fix')
    Test-Action Install 'upgradeRequired=True' $true
    Assert-Case (!(Test-Path "$root\package-backups") -and (Get-FileHash $target).Hash -eq $reach) 'reach client precheck'
    [IO.File]::WriteAllText($target,'previous')
    Test-Action Install 'upgradeRequired=True' $true
    Test-Action Start 'upgradeRequired=True' $true
    Test-Action Start 'Install-Client' $false $true
    Assert-Case (!(Test-Path "$root\package-backups")) 'no backups during client precheck'
    Assert-Case (!(Test-Path $marker) -and (Get-FileHash $target).Hash -eq $old) 'client precheck'
    Test-Action Install 'Installed in r18 client'
    Test-Action Install 'Installed in r18 client'
    Assert-Case ((Get-FileHash $target).Hash -eq $new) 'client upgrade'
    Test-Action Start 'Client verified'
    Assert-Case (Test-Path $marker) 'upgraded client starts'
    [IO.File]::Delete($marker)
    [IO.File]::WriteAllText($target,'reach-fix')
    Test-Action Install 'Installed in r18 client'
    Assert-Case ((Get-FileHash $target).Hash -eq $new) 'reach client upgrade'
    [IO.File]::WriteAllText($target,'mui-fix')
    Test-Action Install 'Start-Dual\.cmd.*Start-Client\.cmd'
    Assert-Case ((Get-FileHash $target).Hash -eq $new) 'MUI client upgrade'
    [IO.File]::WriteAllText($target,'v3')
    Test-Action Install 'upgradeRequired=True' $true
    Test-Action Install 'Installed in r18 client'
    Assert-Case ((Get-FileHash $target).Hash -eq $new) 'v3 client upgrade'
    foreach($version in $versions.Keys){
        $digest=$versions[$version]
        [IO.File]::WriteAllText($target,$version)
        Test-Action Install 'upgradeRequired=True' $true
        Assert-Case ((Get-FileHash $target).Hash -eq $digest -and !(Test-Path $marker)) "$version client precheck"
        Test-Action Install 'Installed in r18 client'
        Assert-Case ((Get-FileHash $target).Hash -eq $new) "$version client upgrade"
    }
    [IO.File]::WriteAllText($target,'unknown')
    Test-Action Install 'Existing mod' $false $true
    Assert-Case ([IO.File]::ReadAllText($target) -eq 'unknown') 'client bad hash preserved'
    [IO.File]::WriteAllText($parked,'previous')
    [IO.File]::WriteAllText("$server\eula.txt",'eula=false')
    Test-Action Dual 'MinecraftEULA' $false $true
    Assert-Case ((Get-FileHash $parked).Hash -eq $old -and !(Test-Path $marker)) 'no upgrade before agreement'
    [IO.File]::Delete($parked)
    [IO.File]::WriteAllText("$server\eula.txt",'eula=true')
    foreach($mode in 'Dual','Legacy'){
        foreach($location in $active,$parked){
            [IO.File]::WriteAllText($location,'previous')
            Test-Action $mode 'upgradeRequired=True' $true
            Assert-Case ((Get-FileHash $location).Hash -eq $old -and !(Test-Path $marker)) 'server precheck'
            $message=if($mode -eq 'Legacy'){'negative test'}else{'Starting Dual'}
            Test-Action $mode $message
            $expected=if($mode -eq 'Dual'){$active}else{$parked}
            Assert-Case ((Get-FileHash $expected).Hash -eq $new -and (Test-Path $marker)) "$mode upgrade"
            Assert-Case ((Test-Path $active) -ne (Test-Path $parked)) 'single server copy'
            [IO.File]::Delete($expected)
            [IO.File]::Delete($marker)
        }
    }
    [IO.File]::WriteAllText($active,'reach-fix')
    Test-Action Dual 'upgradeRequired=True' $true
    Assert-Case ((Get-FileHash $active).Hash -eq $reach -and !(Test-Path $marker)) 'reach server precheck'
    Test-Action Dual 'Starting'
    Assert-Case ((Get-FileHash $active).Hash -eq $new -and (Test-Path $marker)) 'reach server upgrade'
    [IO.File]::Delete($active)
    [IO.File]::Delete($marker)
    foreach($location in $parked,$active){
        [IO.File]::WriteAllText($location,'mui-fix')
        Test-Action Dual 'upgradeRequired=True' $true
        Assert-Case ((Get-FileHash $location).Hash -eq $mui -and !(Test-Path $marker)) 'MUI server precheck'
        Test-Action Dual 'Starting Dual'
        Assert-Case ((Get-FileHash $active).Hash -eq $new -and !(Test-Path $parked) -and (Test-Path $marker)) 'MUI dual upgrade'
        [IO.File]::Delete($active)
        [IO.File]::Delete($marker)
    }
    [IO.File]::WriteAllText($active,'v3')
    Test-Action Dual 'upgradeRequired=True' $true
    Test-Action Dual 'Starting Dual'
    Assert-Case ((Get-FileHash $active).Hash -eq $new -and (Test-Path $marker)) 'v3 server upgrade'
    [IO.File]::Delete($active)
    [IO.File]::Delete($marker)
    Assert-Case (@(Get-ChildItem "$root\package-backups" -File | Where-Object {(Get-FileHash $_.FullName).Hash -eq $v3}).Count -eq 2) 'v3 backups'
    foreach($version in $versions.Keys){
        $digest=$versions[$version]
        [IO.File]::WriteAllText($active,$version)
        Test-Action Dual 'upgradeRequired=True' $true
        Assert-Case ((Get-FileHash $active).Hash -eq $digest -and !(Test-Path $marker)) "$version server precheck"
        Test-Action Dual 'Starting Dual'
        Assert-Case ((Get-FileHash $active).Hash -eq $new -and (Test-Path $marker)) "$version server upgrade"
        [IO.File]::Delete($active)
        [IO.File]::Delete($marker)
        Assert-Case (@(Get-ChildItem "$root\package-backups" -File | Where-Object {(Get-FileHash $_.FullName).Hash -eq $digest}).Count -eq 2) "$version backups"
    }
    [IO.File]::WriteAllText($parked,'unknown')
    Test-Action Dual 'Unrecognized server copy' $false $true
    Assert-Case ([IO.File]::ReadAllText($parked) -eq 'unknown') 'unknown server copy preserved'
    $backups=@(Get-ChildItem $root -File -Recurse -Filter '*.bak' | Where-Object {(Get-FileHash $_.FullName).Hash -eq $old})
    Assert-Case ($backups.Count -eq 5 -and !($backups | Where-Object FullName -match '\\mods\\')) 'all previous versions backed up outside mods'
    $copies=@(Get-ChildItem "$root\package-backups" -File -Filter "*.$($reach.Substring(0,12)).*.bak")
    Assert-Case ($copies.Count -eq 2 -and !($copies | Where-Object {(Get-FileHash $_.FullName).Hash -ne $reach})) 'reach backups match original hash and name'
    $copies=@(Get-ChildItem "$root\package-backups" -File -Filter "*.$($mui.Substring(0,12)).*.bak")
    Assert-Case ($copies.Count -eq 3 -and !($copies | Where-Object {(Get-FileHash $_.FullName).Hash -ne $mui})) 'MUI backups match original hash and name'
    Write-Output 'r18 fixture passed'
}finally{
    if((Test-Path -LiteralPath $base) -and (Resolve-Path -LiteralPath $base).Path -ceq (Join-Path ([IO.Path]::GetTempPath()) "bas-r18-$id") -and
       !(Get-Item -LiteralPath $base).Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)){
        Remove-Item -LiteralPath $base -Recurse -Force
    }
}
