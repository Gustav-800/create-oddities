$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$src = Join-Path $root 'src\main\resources\assets\create_oddities'
$dst = 'D:\PCL 正式版 2.10.3\.minecraft\versions\航空学整合\resourcepacks\create_oddities_dev\assets\create_oddities'
if (-not (Test-Path $src)) { throw "Source not found: $src" }
New-Item -ItemType Directory -Force -Path $dst | Out-Null
robocopy $src $dst /MIR /NFL /NDL /NJH /NJS /NP
if ($LASTEXITCODE -ge 8) { throw "robocopy failed: $LASTEXITCODE" }
Write-Host 'Synced. Press F3+T in game to reload assets.'
