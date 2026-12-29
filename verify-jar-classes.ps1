param(
    [Parameter(Mandatory)][string]$ClassesDirectory,
    [Parameter(Mandatory)][string]$Jar
)
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$root = (Get-Item -LiteralPath $ClassesDirectory).FullName.TrimEnd([IO.Path]::DirectorySeparatorChar)
$expected = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
foreach ($file in Get-ChildItem -LiteralPath $root -File -Recurse -Filter '*.class') {
    $name = $file.FullName.Substring($root.Length + 1).Replace('\', '/')
    $expected.Add($name, $file.FullName)
}
$count = $expected.Count
if (!$count) { throw "No compiled classes in $root" }

$errors = [Collections.Generic.List[string]]::new()
$archive = [IO.Compression.ZipFile]::OpenRead((Get-Item -LiteralPath $Jar).FullName)
try {
    foreach ($entry in $archive.Entries) {
        $name = $entry.FullName
        if ($name -notlike '*.class') { continue }
        if (!$expected.ContainsKey($name)) {
            $errors.Add("Unexpected or duplicate class: $name")
            continue
        }
        $bytes = [IO.File]::ReadAllBytes($expected[$name])
        $null = $expected.Remove($name)
        if ($bytes.Length -lt 8 -or [BitConverter]::ToString($bytes, 0, 8) -cne 'CA-FE-BA-BE-00-00-00-34') {
            $errors.Add("Expected Java 8 class (major 52): $name")
        }
        $reader = [IO.BinaryReader]::new($entry.Open())
        try {
            if ($entry.Length -ne $bytes.Length -or
                    ![Linq.Enumerable]::SequenceEqual($bytes, $reader.ReadBytes($bytes.Length))) {
                $errors.Add("Class content differs from compilation: $name")
            }
        } finally { $reader.Dispose() }
    }
} finally { $archive.Dispose() }
foreach ($name in $expected.Keys) { $errors.Add("Missing class: $name") }
if ($errors.Count) { throw ($errors -join [Environment]::NewLine) }
Write-Output "Verified $count Java 8 classes against compiled files."
