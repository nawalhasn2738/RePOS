param([switch]$Legacy, [string]$ProvisionStaff, [string]$ImportDirectory)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
if (([int]$Legacy.IsPresent + [int][bool]$ProvisionStaff + [int][bool]$ImportDirectory) -gt 1) { throw 'Choose only one operation: -Legacy, -ProvisionStaff or -ImportDirectory' }
$build = Join-Path ([IO.Path]::GetTempPath()) ('RePOS-run-' + [guid]::NewGuid().ToString('N'))
[IO.Directory]::CreateDirectory($build) | Out-Null
try {
    $sources = Get-ChildItem (Join-Path $projectRoot 'src/main/java') -Recurse -Filter '*.java' -File
    $argumentsFile = Join-Path $build 'sources.txt'
    [IO.File]::WriteAllLines($argumentsFile, [string[]]@($sources | ForEach-Object {
        '"' + $_.FullName.Replace('\', '/') + '"'
    }), (New-Object Text.UTF8Encoding($false)))
    $libraries = Join-Path $projectRoot 'lib/*'
    & javac --release 8 -encoding UTF-8 -cp $libraries -d $build "@$argumentsFile"
    if ($LASTEXITCODE -ne 0) { throw 'Compilation failed' }
    if ($ImportDirectory) {
        & java -cp "$build;$libraries" sg.edu.nus.iss.se24_2ft.unit1.ca.bootstrap.ImportLegacy $ImportDirectory
    } elseif ($ProvisionStaff) {
        if ($Legacy) { throw '-ProvisionStaff requires database mode' }
        & java -cp "$build;$libraries" sg.edu.nus.iss.se24_2ft.unit1.ca.bootstrap.ProvisionStaff $ProvisionStaff
    } elseif ($Legacy) {
        & java -cp "$build;$libraries" sg.edu.nus.iss.se24_2ft.unit1.ca.StoreApplication --legacy
    } else {
        & java -cp "$build;$libraries" sg.edu.nus.iss.se24_2ft.unit1.ca.StoreApplication
    }
    if ($LASTEXITCODE -ne 0) { throw "RePOS exited with code $LASTEXITCODE" }
} finally {
    $tempRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
    $resolved = [IO.Path]::GetFullPath($build)
    if ($resolved.StartsWith($tempRoot, [StringComparison]::OrdinalIgnoreCase) -and
        (Split-Path -Leaf $resolved).StartsWith('RePOS-run-')) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    } else { throw 'Refusing unsafe build cleanup' }
}
