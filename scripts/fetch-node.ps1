$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$version = '24.22.3'
$archivePath = Join-Path $projectRoot "vendor/nodejs-mobile-android-$version-dshan.zip"
if (-not (Test-Path -LiteralPath $archivePath)) {
    throw "缺少 $archivePath，请先在 Linux 或 WSL 中运行 scripts/build-node-android.sh。"
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
$archive = [IO.Compression.ZipFile]::OpenRead($archivePath)
try {
    $library = $archive.GetEntry('bin/arm64-v8a/libnode.so')
    $header = $archive.GetEntry('include/node/node_version.h')
    if ($null -eq $library -or $library.Length -eq 0 -or $null -eq $header) {
        throw 'Node 移动运行时归档缺少 arm64 动态库或版本头文件。'
    }
    $reader = [IO.StreamReader]::new($header.Open())
    try { $headerText = $reader.ReadToEnd() } finally { $reader.Dispose() }
    $parts = foreach ($part in @('MAJOR', 'MINOR', 'PATCH')) {
        [regex]::Match($headerText, "(?m)^#define NODE_${part}_VERSION\s+(\d+)").Groups[1].Value
    }
    if (($parts -join '.') -ne $version) { throw "Node 移动运行时版本校验失败，预期 $version。" }

    foreach ($entry in $archive.Entries) {
        if ($entry.FullName -eq 'bin/arm64-v8a/libnode.so') {
            $target = Join-Path $projectRoot 'app/src/main/jniLibs/arm64-v8a/libnode.so'
        } elseif ($entry.FullName.StartsWith('include/node/') -and -not $entry.FullName.EndsWith('/')) {
            $target = Join-Path $projectRoot ('app/libnode/' + $entry.FullName)
        } else { continue }
        New-Item -ItemType Directory -Force (Split-Path $target) | Out-Null
        [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $target, $true)
    }
} finally { $archive.Dispose() }
Write-Output "Node $version Android arm64 运行时已准备好。"
