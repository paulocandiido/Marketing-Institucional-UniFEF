param()
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$runtimePath=Join-Path $projectRoot '.local/instagram-lab/tunnel-runtime.json'
if(-not(Test-Path -LiteralPath $runtimePath)){Write-Output 'Nenhum tunel do laboratorio foi registrado.';return}
$runtime=Get-Content -LiteralPath $runtimePath -Raw|ConvertFrom-Json
if($runtime.target -ne 'http://127.0.0.1:8090'){throw 'Destino inesperado; encerramento recusado.'}
$process=Get-CimInstance Win32_Process -Filter ('ProcessId='+[int]$runtime.processId)
if($null -eq $process){Write-Output 'O tunel ja esta encerrado.';return}
$binary=[IO.Path]::GetFullPath((Join-Path $projectRoot '.local/tools/cloudflared.exe'))
if($process.ExecutablePath -ne $binary -or $process.CommandLine -notmatch '--url\s+http://127\.0\.0\.1:8090(?:\s|$)'){
    throw 'O processo nao corresponde ao tunel autorizado do laboratorio. Encerramento recusado.'
}
Stop-Process -Id ([int]$runtime.processId)
Write-Output 'Tunel HTTPS do laboratorio encerrado; a demonstracao 8088 nao foi alterada.'
