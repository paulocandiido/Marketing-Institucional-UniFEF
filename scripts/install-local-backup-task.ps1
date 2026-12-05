param([ValidateSet('demo','instagram-lab')][string]$Instance='demo',[ValidatePattern('^(?:[01][0-9]|2[0-3]):[0-5][0-9]$')][string]$At='09:00',[switch]$Remove)
$ErrorActionPreference='Stop'
$root=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot));$script=Join-Path $PSScriptRoot 'run-maintenance-backup.ps1'
if(-not(Test-Path -LiteralPath $script) -or -not(Test-Path -LiteralPath (Join-Path $root ('.local/'+$Instance+'/data/PG_VERSION')))){throw 'Ambiente local nao preparado.'}
$name='Central UNIFEF - Backup '+$Instance
$shell=Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
$legacyArguments='-NoProfile -NonInteractive -WindowStyle Hidden -File "'+$script+'" -Instance '+$Instance+' -VerifyRestore'
$launcher=Join-Path $PSScriptRoot 'run-local-background.wsf'
$scriptHost=Join-Path $env:SystemRoot 'System32/wscript.exe'
if(-not(Test-Path -LiteralPath $launcher) -or -not(Test-Path -LiteralPath $scriptHost)){throw 'Inicializador de tarefas em segundo plano nao encontrado.'}
$arguments='//B //Nologo "'+$launcher+'" backup '+$Instance
$existing=Get-ScheduledTask -TaskName $name -ErrorAction SilentlyContinue
if($existing){
    $actions=@($existing.Actions)
    if($actions.Count -ne 1 -or -not(($actions[0].Execute -eq $scriptHost -and $actions[0].Arguments -eq $arguments) -or ($actions[0].Execute -eq $shell -and $actions[0].Arguments -eq $legacyArguments))){throw 'Ja existe uma tarefa diferente com esse nome. Nenhuma tarefa foi alterada.'}
}
if($Remove){if($existing){Unregister-ScheduledTask -TaskName $name -Confirm:$false};Write-Output 'Tarefa deste projeto removida; backups preservados.';return}
$action=New-ScheduledTaskAction -Execute $scriptHost -Argument $arguments -WorkingDirectory $root
$trigger=New-ScheduledTaskTrigger -Daily -At ([DateTime]::ParseExact($At,'HH:mm',[Globalization.CultureInfo]::InvariantCulture))
$sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
$principal=New-ScheduledTaskPrincipal -UserId $sid -LogonType Interactive -RunLevel Limited
$settings=New-ScheduledTaskSettingsSet -StartWhenAvailable -ExecutionTimeLimit (New-TimeSpan -Hours 2) -MultipleInstances IgnoreNew -RestartCount 2 -RestartInterval (New-TimeSpan -Hours 1) -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
Register-ScheduledTask -TaskName $name -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Description 'Backup privado local da Central UNIFEF. Exige Windows ligado e usuario conectado; nao envia dados a terceiros.' -Force|Out-Null
Write-Output ('Backup diario de '+$Instance+' configurado para '+$At+', somente neste usuario Windows e sem senha armazenada.')
