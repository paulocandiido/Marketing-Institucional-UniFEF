param()
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$toolsRoot=Join-Path $projectRoot '.local/video-tools'
$archive=Join-Path $toolsRoot 'ffmpeg-9.0.2.zip'
$expected='60f467265b1e312373dbcd92200c2618a74850f98d3d078e94296bb3fa2047ba'
New-Item -ItemType Directory -Path $toolsRoot -Force | Out-Null
if(-not(Test-Path -LiteralPath $archive)){
    Invoke-WebRequest -Uri 'https://www.gyan.dev/ffmpeg/builds/packages/ffmpeg-9.0.2-essentials_build.zip' -OutFile $archive -UseBasicParsing
}
if((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected){throw 'SHA-256 do pacote FFmpeg diferente do publicado pelo fornecedor. Nada foi instalado.'}
$extract=Join-Path $toolsRoot 'package'
Expand-Archive -LiteralPath $archive -DestinationPath $extract -Force
$bin=Join-Path $toolsRoot 'bin'
New-Item -ItemType Directory -Path $bin -Force | Out-Null
foreach($name in @('ffmpeg.exe','ffprobe.exe')){
    $source=Get-ChildItem -LiteralPath $extract -Recurse -Filter $name -File
    if(@($source).Count -ne 1){throw 'Pacote FFmpeg inesperado.'}
    Copy-Item -LiteralPath $source.FullName -Destination (Join-Path $bin $name) -Force
}
Write-Output 'Ferramentas de video portateis verificadas e preparadas em .local/video-tools/bin. O PATH do Windows nao foi alterado.'
