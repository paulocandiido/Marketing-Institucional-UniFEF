$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$labRoot=[IO.Path]::GetFullPath((Join-Path $projectRoot '.local/instagram-lab'))
$runtimePath=Join-Path $labRoot 'runtime.json'
if(-not(Test-Path -LiteralPath $runtimePath)){Write-Output 'O laboratorio ainda nao foi iniciado.';exit 0}
$runtime=Get-Content -LiteralPath $runtimePath -Raw|ConvertFrom-Json
if($runtime.instance -ne 'instagram-lab'){throw 'Registro de execucao divergente; encerramento recusado.'}
$applicationId=[int]$runtime.applicationPid
$application=Get-CimInstance Win32_Process -Filter "ProcessId=$applicationId"
if($null -eq $application){Write-Output 'A aplicacao do laboratorio ja esta encerrada.';exit 0}
$jarPath=Join-Path $labRoot 'application.jar'
if($application.CommandLine -notlike ('*'+$jarPath+'*') -or
        $application.CommandLine -notmatch '--spring\.profiles\.active=instagram-lab(?:\s|$)' -or
        $application.CommandLine -notmatch '--mkoperation\.local\.instance=instagram-lab(?:\s|$)'){
    throw 'O processo nao corresponde ao laboratorio isolado; encerramento recusado.'
}
'stop'|Set-Content -LiteralPath (Join-Path $labRoot 'stop.requested')
Stop-Process -Id $applicationId
Write-Output 'Aplicacao do laboratorio encerrada. O inicializador encerrara somente seu cluster PostgreSQL; os dados continuam preservados.'
