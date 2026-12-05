param([switch]$Resume,[switch]$Retry)
$ErrorActionPreference='Stop'
if($Resume -and $Retry){throw 'Use somente -Resume ou -Retry.'}
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$hosts=Join-Path $access 'known_hosts'
$identity=@(& ssh-keygen -lf $hosts -E sha256)
if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1 -or ($identity[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH divergente.'}
$options=@('-o',('UserKnownHostsFile='+$hosts.Replace('\','/')),'-o','GlobalKnownHostsFile=none','-o','StrictHostKeyChecking=yes',
    '-o','HostKeyAlgorithms=ssh-ed25519','-o','KexAlgorithms=curve25519-sha256','-o','PubkeyAuthentication=no',
    '-o','PreferredAuthentications=password','-o','NumberOfPasswordPrompts=2','-o','ConnectTimeout=10')
$sharedSsh=Join-Path $PSScriptRoot 'vps-ssh-options.ps1'
if(Test-Path -LiteralPath $sharedSsh){. $sharedSsh; $options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $access}
elseif(Test-Path -LiteralPath (Join-Path $access 'ssh-auth.json')){throw 'Componente SSH compartilhado ausente; nenhuma autenticacao alternativa sera usada.'}

$utf8=New-Object Text.UTF8Encoding($false)
$requestFile=Join-Path $access 'presentation-reset-request.json'
if($Resume -or $Retry){
    $record=Get-Content -LiteralPath $requestFile -Raw|ConvertFrom-Json
    if(-not $record.PSObject.Properties['previousRequestId']){$record|Add-Member -NotePropertyName previousRequestId -NotePropertyValue 'none'}
    if($Retry){
        if($record.requestId -cnotmatch '^[a-f0-9]{32}$'){throw 'Solicitacao anterior invalida.'}
        $successFile=Join-Path $access 'presentation-reset-success.json'
        if((Test-Path -LiteralPath $successFile) -and (Get-Content -LiteralPath $successFile -Raw|ConvertFrom-Json).requestId -ceq $record.requestId){throw 'A limpeza anterior ja foi concluida; nao repetir.'}
        $previousRecord=[IO.File]::ReadAllText($requestFile)
        $record.previousRequestId=$record.requestId
        $record.requestId=[guid]::NewGuid().ToString('N')
    }
}
else{
    $front=Get-Content -LiteralPath (Join-Path $access 'presentation-front-check.json') -Raw|ConvertFrom-Json
    $installed=Get-Content -LiteralPath (Join-Path $access 'application-update-success.json') -Raw|ConvertFrom-Json
    if($front.packageVerified -isnot [bool] -or -not $front.packageVerified -or $front.jarSha256 -cnotmatch '^[a-f0-9]{64}$'){throw 'Revisao de interface nao conferida.'}
    if($installed.jarSha256 -cne $front.jarSha256){
        $candidate=Get-Content -LiteralPath (Join-Path $access 'application-update-package.json') -Raw|ConvertFrom-Json
        if($candidate.jarSha256 -cne $front.jarSha256 -or $candidate.previousJarSha256 -cne $installed.jarSha256){throw 'Pacote de interface diferente do conferido.'}
        Write-Output 'Etapa 1: aplicando a interface conferida. Informe a senha root somente nos prompts SSH.'
        & (Join-Path $PSScriptRoot 'update-linux-application.ps1')
        $installed=Get-Content -LiteralPath (Join-Path $access 'application-update-success.json') -Raw|ConvertFrom-Json
        if($installed.jarSha256 -cne $front.jarSha256){throw 'Atualizacao da interface nao confirmada.'}
    }
    Write-Output 'Etapa 2: backup NOVO protegido, teste de restauracao e copia para este PC. Escolha a senha do backup somente no terminal.'
    & (Join-Path $PSScriptRoot 'backup-linux-preview.ps1')
    $backup=Get-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Raw|ConvertFrom-Json
    $id=[guid]::NewGuid().ToString('N')
    $record=[pscustomobject]@{requestId=$id;previousRequestId='none';backupId=$backup.backupId;backupSha256=$backup.sha256;jarSha256=$installed.jarSha256;backupPath=$backup.path;backupCopiedAtUtc=$backup.copiedAtUtc}
    [IO.File]::WriteAllText($requestFile,($record|ConvertTo-Json),$utf8)
}
foreach($name in @('requestId','backupId')){if($record.$name -cnotmatch '^[a-f0-9]{32}$'){throw 'Identificador invalido.'}}
if($record.previousRequestId -cne 'none' -and $record.previousRequestId -cnotmatch '^[a-f0-9]{32}$'){throw 'Identificador de retorno invalido.'}
foreach($name in @('backupSha256','jarSha256')){if($record.$name -cnotmatch '^[a-f0-9]{64}$'){throw 'Hash invalido.'}}
$proof=Get-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Raw|ConvertFrom-Json
$copiedAt=[DateTimeOffset]$record.backupCopiedAtUtc
$age=([DateTimeOffset]::UtcNow-$copiedAt.ToUniversalTime()).TotalSeconds
$allowed=[IO.Path]::GetFullPath((Join-Path $root '.local/portable-exports/vps')).TrimEnd('\')+'\'
$backupPath=[IO.Path]::GetFullPath($record.backupPath)
if(-not $backupPath.StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase) -or $age -lt 0 -or $age -gt 3600 -or
    $proof.backupId -cne $record.backupId -or $proof.sha256 -cne $record.backupSha256 -or $proof.path -cne $record.backupPath -or
    $proof.encryptedCopyVerified -isnot [bool] -or -not $proof.encryptedCopyVerified -or
    $proof.serverIsolatedRestoreVerified -isnot [bool] -or -not $proof.serverIsolatedRestoreVerified -or
    (Get-FileHash -LiteralPath $backupPath).Hash -ine $record.backupSha256){throw 'Backup recente, restaurado e copiado nao confirmado; limpeza nao iniciada. Execute este roteiro sem -Retry/-Resume para criar uma copia nova.'}
$backupReport=Get-Content -LiteralPath ([IO.Path]::ChangeExtension($backupPath,'.json')) -Raw|ConvertFrom-Json
if($backupReport.backupId -cne $record.backupId -or $backupReport.sha256 -cne $record.backupSha256 -or $backupReport.databaseName -cne 'mkoperation_staging' -or
    $backupReport.isolatedRestoreVerified -isnot [bool] -or -not $backupReport.isolatedRestoreVerified -or
    $backupReport.cryptoRoundTripVerified -isnot [bool] -or -not $backupReport.cryptoRoundTripVerified){throw 'Relatorio de origem do backup divergente; limpeza nao iniciada.'}
$createdAt=[DateTimeOffset]$backupReport.createdAt
$createdAge=([DateTimeOffset]::UtcNow-$createdAt.ToUniversalTime()).TotalSeconds
if($createdAge -lt 0 -or $createdAge -gt 3600){throw 'O backup foi criado ha mais de uma hora ou sua data esta no futuro. Execute este roteiro sem -Retry/-Resume para gerar uma copia nova; limpeza nao iniciada.'}
$installed=Get-Content -LiteralPath (Join-Path $access 'application-update-success.json') -Raw|ConvertFrom-Json
if($installed.jarSha256 -cne $record.jarSha256){throw 'A versao instalada mudou; preparar a apresentacao novamente.'}
if($Retry){
    $previousFile=Join-Path $access ('presentation-reset-request-'+$record.previousRequestId+'.json')
    if(Test-Path -LiteralPath $previousFile){throw 'Uma nova tentativa ja foi preparada; use -Resume para conferir essa tentativa.'}
    [IO.File]::WriteAllText($previousFile,$previousRecord,$utf8)
    [IO.File]::WriteAllText($requestFile,($record|ConvertTo-Json),$utf8)
}
$id=$record.requestId
$directory=Join-Path $root ('.local/presentation-reset/'+$id)
New-Item -ItemType Directory -Path $directory -Force|Out-Null
$files=@('reset-presentation-database.sh','verify-presentation-database.sql','swap-presentation-database.sql','database-runtime-privileges.sql')
foreach($file in $files){
    $source=if($file -eq 'database-runtime-privileges.sql'){'deployment/linux/security/'+$file}else{'deployment/linux/'+$file}
    [IO.File]::WriteAllText((Join-Path $directory $file),(Get-Content -LiteralPath (Join-Path $root $source) -Raw -Encoding utf8).Replace("`r`n","`n"),$utf8)
}
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $directory $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $directory 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+='SHA256SUMS'
$kit=Join-Path (Split-Path -Parent $directory) ('unifef-reset-'+$id+'.tar.gz')
& tar.exe -czf $kit -C $directory -- @files
if($LASTEXITCODE -ne 0){throw 'Pacote de limpeza nao criado.'}
$entries=@(& tar.exe -tzf $kit)
if($LASTEXITCODE -ne 0 -or @(Compare-Object $files $entries).Count){throw 'Pacote fora da lista permitida.'}
$hash=(Get-FileHash -LiteralPath $kit).Hash.ToLowerInvariant()
$dispatcher=Join-Path $access ('unifef-reset-'+$id+'.sh')
$text=@'
set -eu
archive=/root/unifef-reset-ID_TOKEN.tar.gz
folder=/root/unifef-reset-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' SHA256SUMS reset-presentation-database.sh verify-presentation-database.sql swap-presentation-database.sql database-runtime-privileges.sql | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
test -z "$(tar -tvzf "$archive" | sed '/^-/d')"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
bash "$folder/reset-presentation-database.sh" ID_TOKEN BACKUP_ID_TOKEN BACKUP_HASH_TOKEN JAR_HASH_TOKEN PREVIOUS_ID_TOKEN
'@
$text=$text.Replace('PREVIOUS_ID_TOKEN',$record.previousRequestId).Replace('BACKUP_ID_TOKEN',$record.backupId).Replace('BACKUP_HASH_TOKEN',$record.backupSha256).Replace('JAR_HASH_TOKEN',$record.jarSha256).Replace('HASH_TOKEN',$hash).Replace('ID_TOKEN',$id)
[IO.File]::WriteAllText($dispatcher,$text.Replace("`r`n","`n")+"`n",$utf8)
Write-Output 'Etapa 3: preparando a limpeza da VPS. Sera preservado somente o acesso paulo.candido; o banco anterior fica isolado para retorno.'
& scp @options -- $kit $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia nao concluiu; limpeza nao iniciada. Use -Resume para repetir somente esta etapa.'}
& ssh @options -t root@179.188.193.35 ('bash /root/unifef-reset-'+$id+'.sh')
if($LASTEXITCODE -ne 0){throw 'Limpeza nao confirmada. Preserve a mensagem da etapa; nao repita o instalador inicial.'}
[IO.File]::WriteAllText((Join-Path $access 'presentation-reset-success.json'),(@{requestId=$id;completedAtUtc=[DateTime]::UtcNow.ToString('o');keptUsername='paulo.candido';jarSha256=$record.jarSha256;backupId=$record.backupId;serverResetConfirmed=$true;personalLoginVerified=$false}|ConvertTo-Json),$utf8)
Write-Output 'UNIFEF_PRESENTATION_RESET_OK'
Write-Output 'Reabra https://vps73354.publiccloud.com.br/ e entre com seu usuario e senha atuais. Nao envie a senha na conversa.'
