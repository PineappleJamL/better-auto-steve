param(
    [string]$PackRoot = $env:GTNH_PACK_ROOT,
    [string]$JdkDirectory = '',
    [switch]$SkipTests,
    [ValidateNotNullOrEmpty()]
    [string[]]$TestName,
    [ValidateNotNullOrEmpty()]
    [string[]]$TestSupportName
)
$ErrorActionPreference = 'Stop'
if ($SkipTests -and $TestName) {
    throw '-SkipTests and -TestName cannot be combined.'
}
if ($TestSupportName -and -not $TestName) {
    throw '-TestSupportName requires -TestName.'
}
$projectDirectory = $PSScriptRoot
if (-not $PackRoot) { throw 'Specify -PackRoot or set GTNH_PACK_ROOT.' }
$packDirectory = (Resolve-Path -LiteralPath $PackRoot).Path
if (-not $JdkDirectory) {
    $JdkDirectory = Split-Path (Split-Path (Get-Command javac -ErrorAction Stop).Source)
}
$compiler = Join-Path $JdkDirectory 'bin\javac.exe'
$javaRunner = Join-Path $JdkDirectory 'bin\java.exe'
$jarTool = Join-Path $JdkDirectory 'bin\jar.exe'
$dependencies = @(
    '.minecraft\libraries\net\minecraftforge\forge\1.7.10-10.13.4.1614-1.7.10\forge-1.7.10-10.13.4.1614-1.7.10-universal.jar',
    '.minecraft\libraries\com\google\code\gson\gson\2.10.1\gson-2.10.1.jar',
    '.minecraft\libraries\com\google\guava\guava\17.0\guava-17.0.jar',
    '.minecraft\libraries\org\apache\logging\log4j\log4j-api\2.0-beta9-fixed\log4j-api-2.0-beta9-fixed.jar'
    '.minecraft\libraries\io\netty\netty-all\4.0.10.Final\netty-all-4.0.10.Final.jar'
) | ForEach-Object { (Resolve-Path -LiteralPath (Join-Path $packDirectory $_)).Path }
$dependencyClasspath = $dependencies -join [IO.Path]::PathSeparator
$neiJar = Join-Path $packDirectory '.minecraft\versions\GT New Horizons 2.9.1\mods\NotEnoughItems-2.8.175-GTNH.jar'
$fastutilJar = Join-Path $packDirectory '.minecraft\versions\GT New Horizons 2.9.1\falsepattern\it.unimi.dsi-fastutil-8.5.18.jar'
$mainSourceDirectory = Join-Path $projectDirectory 'src\main\java'
$testSourceDirectory = Join-Path $projectDirectory 'src\test\java'
$compileOptions = @('--release', '8', '-encoding', 'UTF-8', '-Xlint:all,-options,-path', '-Werror', '-proc:none')
$stageDirectory = Join-Path $projectDirectory ('build\staging\' + [guid]::NewGuid().ToString('N'))
$classesDirectory = Join-Path $stageDirectory 'classes'
$testClassesDirectory = Join-Path $stageDirectory 'test-classes'

if ($TestName) {
    $testEntries = @(Get-ChildItem -LiteralPath $testSourceDirectory -Recurse -Filter '*Test.java' -File)
    $selectedNames = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $selectedTests = @(foreach ($requestedName in $TestName) {
        $simpleName = ($requestedName -split '\.')[-1]
        $candidates = @(foreach ($entry in $testEntries) {
            if ($entry.BaseName -cne $simpleName) { continue }
            $packageName = [regex]::Match((Get-Content -LiteralPath $entry.FullName -Raw), '(?m)^package\s+([\w.]+);').Groups[1].Value
            $qualifiedName = $packageName + '.' + $entry.BaseName
            if ($requestedName -ceq $simpleName -or $requestedName -ceq $qualifiedName) {
                @{ Name = $qualifiedName; Source = $entry.FullName }
            }
        })
        if ($candidates.Count -ne 1) {
            throw "Expected one test for '$requestedName', found $($candidates.Count). Use the exact Java class name."
        }
        if ($selectedNames.Add($candidates[0].Name)) { $candidates[0] }
    })

    $selectedSources = @($selectedTests | ForEach-Object { $_.Source })
    foreach ($supportName in $TestSupportName) {
        if ($supportName -cnotmatch '^(?:[A-Za-z_][A-Za-z0-9_]*\.)+[A-Za-z_][A-Za-z0-9_]*$') {
            throw "Use a fully qualified top-level Java class name for test support: '$supportName'."
        }
        $relativeSource = $supportName.Replace('.', [IO.Path]::DirectorySeparatorChar) + '.java'
        $supportSources = @(foreach ($sourceDirectory in $mainSourceDirectory, $testSourceDirectory) {
            $supportSource = Join-Path $sourceDirectory $relativeSource
            if (Test-Path -LiteralPath $supportSource -PathType Leaf) { $supportSource }
        })
        if ($supportSources.Count -ne 1) {
            throw "Expected one source for test support '$supportName', found $($supportSources.Count)."
        }
        $selectedSources += $supportSources[0]
    }
    $selectedSources = @($selectedSources | Select-Object -Unique)
    $null = New-Item -ItemType Directory -Force -Path $testClassesDirectory
    $sourcePath = $mainSourceDirectory, $testSourceDirectory -join [IO.Path]::PathSeparator
    # 定向测试只编译所选入口和 javac 从当前源码解析到的依赖，产物独立于打包。
    & $compiler @compileOptions -implicit:class -cp $dependencyClasspath -sourcepath $sourcePath -d $testClassesDirectory @selectedSources
    if ($LASTEXITCODE -ne 0) { throw 'Focused test-source compilation failed.' }
    $runClasspath = $testClassesDirectory, $dependencyClasspath -join [IO.Path]::PathSeparator
    foreach ($testEntry in $selectedTests) {
        & $javaRunner -ea "-Dgtnh.neiJar=$neiJar" "-Dgtnhwalking.test.fastutilJar=$fastutilJar" -cp $runClasspath $testEntry.Name
        if ($LASTEXITCODE -ne 0) { throw "Test failed: $($testEntry.Name)" }
    }
    Write-Output "Focused tests passed: $($selectedTests.Count)"
    return
}

$outputDirectory = Join-Path $projectDirectory 'build\libs'
$null = New-Item -ItemType Directory -Force -Path $classesDirectory, $testClassesDirectory, $outputDirectory
function Invoke-SourceCompilation([string[]]$sources, [string]$destination, [string]$classpath, [string]$label) {
    # Windows 完整源文件列表会超过进程命令行长度上限。每次构建独立写入 javac 参数文件。
    if (!$sources.Count) { throw "No $label sources found." }
    $files = @($sources | ForEach-Object { '"' + $_.Replace('\', '/') + '"' })
    $arguments = Join-Path $stageDirectory "$label-sources.txt"
    [IO.File]::WriteAllLines($arguments, [string[]]$files, [Text.UTF8Encoding]::new($false))
    & $compiler '-J-Dfile.encoding=UTF-8' @compileOptions -cp $classpath -d $destination "@$arguments"
    if ($LASTEXITCODE -ne 0) { throw "$label-source compilation failed." }
}
# Forge 发布包 manifest 中的相对 Class-Path 不适用于启动器目录；实际依赖已在上方逐项验证。
$sourceFiles = @(Get-ChildItem -LiteralPath $mainSourceDirectory -Recurse -Filter '*.java' -File | ForEach-Object FullName)
Invoke-SourceCompilation $sourceFiles $classesDirectory $dependencyClasspath 'Main'
$passedTests = [Collections.Generic.List[string]]::new()
if (-not $SkipTests) {
    $testFiles = @(Get-ChildItem -LiteralPath $testSourceDirectory -Recurse -Filter '*.java' -File | ForEach-Object FullName)
    $testClasspath = $classesDirectory + [IO.Path]::PathSeparator + $dependencyClasspath
    Invoke-SourceCompilation $testFiles $testClassesDirectory $testClasspath 'Test'
    $runClasspath = $testClassesDirectory + [IO.Path]::PathSeparator + $testClasspath
    foreach ($testFile in $testFiles) {
        if ($testFile -notlike '*Test.java') { continue }
        $packageName = [regex]::Match((Get-Content -LiteralPath $testFile -Raw), '(?m)^package\s+([\w.]+);').Groups[1].Value
        $testName = $packageName + '.' + [IO.Path]::GetFileNameWithoutExtension($testFile)
        & $javaRunner -ea "-Dgtnh.neiJar=$neiJar" "-Dgtnhwalking.test.fastutilJar=$fastutilJar" -cp $runClasspath $testName
        if ($LASTEXITCODE -ne 0) { throw "Test failed: $testName" }
        $passedTests.Add($testName)
    }
}
$resources = Join-Path $projectDirectory 'src\main\resources'
if (Get-ChildItem -LiteralPath $resources -Filter '*.class' -Recurse -File) {
    throw 'Resources must not provide or overwrite compiled classes.'
}
Copy-Item -Path (Join-Path $resources '*') -Destination $classesDirectory -Recurse -Force
$outputJar = Join-Path $outputDirectory 'better-auto-steve-0.1.3.jar'
$stagedJar = Join-Path $stageDirectory 'package.jar'
& $jarTool --create --file $stagedJar -C $classesDirectory .
if ($LASTEXITCODE -ne 0) { throw 'Jar packaging failed.' }
& (Join-Path $projectDirectory 'verify-jar-classes.ps1') -ClassesDirectory $classesDirectory -Jar $stagedJar
# 通过验证的暂存包属于本轮构建，共享输出路径可能被另一轮构建替换。
$verifiedHash = (Get-FileHash -LiteralPath $stagedJar -Algorithm SHA256).Hash
if ([IO.File]::Exists($outputJar)) {
    [IO.File]::Replace($stagedJar, $outputJar, [Management.Automation.Language.NullString]::Value)
} else {
    [IO.File]::Move($stagedJar, $outputJar)
}
$buildRecord = @{
    classesDirectory = $classesDirectory
    testClassesDirectory = $testClassesDirectory
    dependencyClasspath = $dependencyClasspath
    jar = $outputJar
    outputSha256 = $verifiedHash
    passedTests = $passedTests.ToArray()
    testsSkipped = [bool]$SkipTests
}
$buildRecord | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $projectDirectory 'build\latest-build.json') -Encoding utf8
Write-Output "Built: $outputJar"
Write-Output "SHA256: $($buildRecord.outputSha256)"
