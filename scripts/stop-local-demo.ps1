param([ValidatePattern('^(demo|qa-[a-z0-9]+)$')][string]$Instance='demo')
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$runtimePath=Join-Path $projectRoot ('.local/'+$Instance+'/runtime.json')
if(-not(Test-Path -LiteralPath $runtimePath)){Write-Output 'Esta instancia local nao foi iniciada.';exit 0}
$runtime=Get-Content -LiteralPath $runtimePath -Raw|ConvertFrom-Json
$applicationId=[int]$runtime.applicationPid
$application=Get-CimInstance Win32_Process -Filter "ProcessId=$applicationId"
if($null -eq $application){Write-Output 'A aplicacao ja esta encerrada.';exit 0}
$jarPath=Join-Path $projectRoot ('.local/'+$Instance+'/application.jar')
$legacyJarPath=Join-Path $projectRoot 'target/mkoperation-0.0.1-SNAPSHOT.jar'
if(($application.CommandLine -notlike ('*'+$jarPath+'*') -and $application.CommandLine -notlike ('*'+$legacyJarPath+'*')) -or
    $application.CommandLine -notmatch '--spring\.profiles\.active=local-demo(?:\s|$)' -or
    $application.CommandLine -notmatch ('--mkoperation\.local\.instance='+[regex]::Escape($Instance)+'(?:\s|$)')){
    throw 'Encerramento recusado: o processo nao corresponde a esta demonstracao.'
}
'stop'|Set-Content -LiteralPath (Join-Path (Split-Path -Parent $runtimePath) 'stop.requested')
Stop-Process -Id $applicationId
Write-Output 'A aplicacao local foi encerrada. O inicializador encerrara seu cluster PostgreSQL.'
