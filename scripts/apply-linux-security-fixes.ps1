param([switch]$Resume,[string]$KeyPath='')
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$package=Get-Content -LiteralPath (Join-Path $access 'application-update-package.json') -Raw|ConvertFrom-Json
$receipt=Get-Content -LiteralPath (Join-Path $access 'application-update-success.json') -Raw|ConvertFrom-Json
Write-Output 'Entrega de seguranca autorizada: aplicacao, backup protegido novo, SSH/HTTPS e atualizacoes do Ubuntu. Nao publique nem envie arquivos durante a manutencao.'
if($Resume -and $receipt.jarSha256 -cne $package.jarSha256){throw 'Versao instalada divergente; retomada interrompida antes de qualquer conexao.'}
if($receipt.jarSha256 -cne $package.jarSha256){& (Join-Path $PSScriptRoot 'update-linux-application.ps1')}
if($Resume){
    if(Test-Path -LiteralPath (Join-Path $access 'ssh-auth.json')){throw 'O teste por chave ja havia sido confirmado. Confira a etapa posterior antes de retomar.'}
    $request=Get-Content -LiteralPath (Join-Path $access 'security-request.json') -Raw|ConvertFrom-Json
    if($request.requestId -cnotmatch '^[a-f0-9]{32}$' -or $request.jarSha256 -cne $package.jarSha256){throw 'Etapa anterior nao identificada para retomada.'}
    if(Test-Path -LiteralPath (Join-Path $access 'security-success.json')){throw 'Ja existe confirmacao de seguranca; confira o resultado antes de repetir.'}
    $backup=Get-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Raw|ConvertFrom-Json
    if($backup.backupId -cne $request.backupId -or $backup.sha256 -cne $request.backupSha256 -or $backup.encryptedCopyVerified -isnot [bool] -or -not $backup.encryptedCopyVerified -or $backup.serverIsolatedRestoreVerified -isnot [bool] -or -not $backup.serverIsolatedRestoreVerified -or (Get-FileHash -LiteralPath $backup.path).Hash -ine $backup.sha256){throw 'Backup anterior nao conferido para retomada.'}
    $proof=Get-Content -LiteralPath ([IO.Path]::ChangeExtension($backup.path,'.json')) -Raw|ConvertFrom-Json
    $age=([DateTimeOffset]::UtcNow-[DateTimeOffset]::Parse($proof.createdAt)).TotalSeconds
    if($proof.backupId -cne $backup.backupId -or $proof.sha256 -cne $backup.sha256 -or $proof.cryptoRoundTripVerified -isnot [bool] -or -not $proof.cryptoRoundTripVerified -or $proof.isolatedRestoreVerified -isnot [bool] -or -not $proof.isolatedRestoreVerified -or $proof.liveDatabaseReplaced -isnot [bool] -or $proof.liveDatabaseReplaced -or $age -lt 0){throw 'Backup de retomada ausente ou invalido; confira o recibo antes de continuar.'}
    if($age -gt 7200){
        Write-Output 'O backup anterior esta integro, mas sua janela de duas horas venceu. Criando outro backup protegido antes da configuracao.'
        & (Join-Path $PSScriptRoot 'backup-linux-preview.ps1')
    }else{
        Write-Output 'Retomando a seguranca com o backup recente ja conferido. A VPS conferira novamente o hash e a idade antes de aplicar.'
    }
}else{
    Write-Output 'Criando backup novo e conferindo restauracao em banco isolado. Guarde a senha do backup, sem envia-la na conversa.'
    & (Join-Path $PSScriptRoot 'backup-linux-preview.ps1')
}
& (Join-Path $PSScriptRoot 'harden-linux-vps.ps1') -UpdatePackages -KeyPath $KeyPath
& (Join-Path $PSScriptRoot 'reboot-linux-vps.ps1')
Write-Output 'UNIFEF_SECURITY_DELIVERY_CONFIRMED_OK'
