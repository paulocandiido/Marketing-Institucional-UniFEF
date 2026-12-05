param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.Net.Http
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$record=Get-Content -LiteralPath (Join-Path $access 'security-success.json') -Raw|ConvertFrom-Json
if($record.keyOnlySshConfirmed -isnot [bool] -or -not $record.keyOnlySshConfirmed -or $record.httpsAndServicesConfirmed -isnot [bool] -or -not $record.httpsAndServicesConfirmed -or $record.requestId -cnotmatch '^[a-f0-9]{32}$'){throw 'Acesso por chave e seguranca ainda nao confirmados.'}
if($record.rebootRequired -ne $true){Write-Output 'UNIFEF_SECURITY_NO_REBOOT_NEEDED';return}
$hosts=Join-Path $access 'known_hosts'
$identity=@(& ssh-keygen -lf $hosts -E sha256)
if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1 -or ($identity[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH divergente.'}
. (Join-Path $PSScriptRoot 'vps-ssh-options.ps1')
$options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $access
$id=$record.requestId
$script=Join-Path $access ('unifef-reboot-'+$id+'.sh')
$utf8=New-Object Text.UTF8Encoding($false)
[IO.File]::WriteAllText($script,(Get-Content -LiteralPath (Join-Path $root 'deployment/linux/security/reboot-vps.sh') -Raw).Replace("`r`n","`n"),$utf8)
$hash=(Get-FileHash -LiteralPath $script).Hash.ToLowerInvariant()
& scp @options -- $script 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Roteiro nao transferido; reinicio nao solicitado.'}
$remote='printf ''%s  %s\n'' '+$hash+' /root/unifef-reboot-'+$id+'.sh | sha256sum --status -c - && bash /root/unifef-reboot-'+$id+'.sh queue '+$id
Write-Output 'O Ubuntu sera reiniciado somente sem envios/agendamentos ativos. Informe a frase da chave no SSH.'
$result=@(& ssh @options root@179.188.193.35 $remote)
if($LASTEXITCODE -ne 0){throw 'Reinicio nao confirmado; preserve a etapa antes de repetir.'}
if($result -ccontains 'UNIFEF_SECURITY_NO_REBOOT_NEEDED'){Write-Output 'UNIFEF_SECURITY_NO_REBOOT_NEEDED';return}
if($result -cnotcontains 'UNIFEF_SECURITY_REBOOT_QUEUED_OK'){throw 'Agendamento do reinicio nao confirmado.'}
Write-Output 'Aguardando o retorno do site; o login e os dados permanecem preservados.'
Start-Sleep -Seconds 15
$client=New-Object Net.Http.HttpClient
$client.Timeout=[TimeSpan]::FromSeconds(5)
$ready=$false
try{
    for($attempt=1;$attempt -le 60;$attempt++){
        try{$response=$client.GetAsync('https://vps73354.publiccloud.com.br/api/runtime').GetAwaiter().GetResult();try{$ready=$response.IsSuccessStatusCode}finally{$response.Dispose()}}catch{$ready=$false}
        if($ready){break}
        if($attempt%5 -eq 0){Write-Output ('Aguardando inicializacao: consulta '+$attempt+' de 60.')}
        Start-Sleep -Seconds 3
    }
}finally{$client.Dispose()}
if(-not $ready){throw 'O site ainda nao respondeu. Consulte o console Locaweb; nao solicite outro reinicio.'}
$verified=@(& ssh @options root@179.188.193.35 ('bash /root/unifef-reboot-'+$id+'.sh check '+$id))
if($LASTEXITCODE -ne 0 -or $verified -cnotcontains 'UNIFEF_SECURITY_REBOOT_CHECKED_OK'){throw 'Retorno completo nao confirmado. Nao repita o reinicio; preserve a mensagem.'}
$record.rebootRequired=$false
$record|Add-Member -NotePropertyName rebootVerifiedAtUtc -NotePropertyValue ([DateTime]::UtcNow.ToString('o')) -Force
[IO.File]::WriteAllText((Join-Path $access 'security-success.json'),($record|ConvertTo-Json),$utf8)
Write-Output 'UNIFEF_SECURITY_REBOOT_CHECKED_OK'
