param([ValidateSet('demo','instagram-lab')][string]$Instance='demo',[switch]$Remove)
$ErrorActionPreference='Stop'
$name='UniFEF Comunica - Disponibilidade '+$Instance
if($Remove){Unregister-ScheduledTask -TaskName $name -Confirm:$false -ErrorAction SilentlyContinue;return}
$runner=Join-Path $PSScriptRoot 'check-local-availability.ps1'
$powershell=Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe'
$launcher=Join-Path $PSScriptRoot 'run-local-background.wsf'
$scriptHost=Join-Path $env:SystemRoot 'System32/wscript.exe'
if(-not(Test-Path -LiteralPath $launcher) -or -not(Test-Path -LiteralPath $scriptHost)){throw 'Inicializador de tarefas em segundo plano nao encontrado.'}
$arguments='//B //Nologo "'+$launcher+'" monitor '+$Instance
$legacyArguments='-NoProfile -NonInteractive -WindowStyle Hidden -File "'+$runner+'" -Instance '+$Instance
$existing=Get-ScheduledTask -TaskName $name -ErrorAction SilentlyContinue
if($existing){
    $actions=@($existing.Actions)
    if($actions.Count -ne 1 -or -not(($actions[0].Execute -eq $scriptHost -and $actions[0].Arguments -eq $arguments) -or ($actions[0].Execute -eq $powershell -and $actions[0].Arguments -eq $legacyArguments))){throw 'Ja existe uma tarefa diferente com esse nome. Nenhuma tarefa foi alterada.'}
}
$action=New-ScheduledTaskAction -Execute $scriptHost -Argument $arguments -WorkingDirectory (Split-Path -Parent $PSScriptRoot)
$trigger=New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) -RepetitionInterval (New-TimeSpan -Minutes 5) -RepetitionDuration (New-TimeSpan -Days 365)
$principal=New-ScheduledTaskPrincipal -UserId ([Security.Principal.WindowsIdentity]::GetCurrent().Name) -LogonType Interactive -RunLevel Limited
$settings=New-ScheduledTaskSettingsSet -StartWhenAvailable -ExecutionTimeLimit (New-TimeSpan -Minutes 1) -MultipleInstances IgnoreNew -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries
Register-ScheduledTask -TaskName $name -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Description 'Verifica somente a disponibilidade local; nao inicia aplicativo, banco ou chamadas Meta.' -Force|Out-Null
Write-Output 'Monitor local registrado a cada cinco minutos. Exige computador ligado e usuario conectado. Nenhuma mensagem externa sera enviada.'
