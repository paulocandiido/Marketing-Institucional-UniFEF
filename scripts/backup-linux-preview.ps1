param([switch]$DownloadOnly)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$knownHosts=Join-Path $access 'known_hosts'
$fingerprint=@(& ssh-keygen -lf $knownHosts -E sha256)
if($LASTEXITCODE -ne 0 -or $fingerprint.Count -ne 1 -or ($fingerprint[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH diferente da conferida no console.'}
$options=@('-o',('UserKnownHostsFile='+$knownHosts.Replace('\','/')),'-o','GlobalKnownHostsFile=none',
    '-o','StrictHostKeyChecking=yes','-o','HostKeyAlgorithms=ssh-ed25519','-o','KexAlgorithms=curve25519-sha256',
    '-o','PubkeyAuthentication=no','-o','PreferredAuthentications=password','-o','NumberOfPasswordPrompts=2','-o','ConnectTimeout=10')
$sharedSsh=Join-Path $PSScriptRoot 'vps-ssh-options.ps1'
if(Test-Path -LiteralPath $sharedSsh){. $sharedSsh; $options=Get-UniFefSshOptions -HostsFile $knownHosts -AccessDirectory $access}
elseif(Test-Path -LiteralPath (Join-Path $access 'ssh-auth.json')){throw 'Componente SSH compartilhado ausente; nenhuma autenticacao alternativa sera usada.'}

$utf8=New-Object Text.UTF8Encoding($false)
$requestFile=Join-Path $access 'backup-request.json'
if($DownloadOnly){
    $request=Get-Content -LiteralPath $requestFile -Raw|ConvertFrom-Json
    $id=[string]$request.backupId
}else{
    $id=[guid]::NewGuid().ToString('N')
    $request=[pscustomobject]@{backupId=$id;createdAtUtc=[DateTime]::UtcNow.ToString('o')}
    [IO.File]::WriteAllText($requestFile,($request|ConvertTo-Json),$utf8)
    $kitRoot=Join-Path $root ('.local/vps-backup-kits/'+$id)
    New-Item -ItemType Directory -Path $kitRoot -Force|Out-Null
    foreach($file in @('export-preview-backup.sh','portable-package.py')){
        [IO.File]::WriteAllText((Join-Path $kitRoot $file),(Get-Content -LiteralPath (Join-Path $root ('deployment/linux/'+$file)) -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)
    }
    [IO.File]::WriteAllText((Join-Path $kitRoot 'PortableBackup.java'),(Get-Content -LiteralPath (Join-Path $PSScriptRoot 'PortableBackup.java') -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)
    $files=@('export-preview-backup.sh','portable-package.py','PortableBackup.java')
    $sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $kitRoot $_)).Hash.ToLowerInvariant()+'  '+$_})
    [IO.File]::WriteAllText((Join-Path $kitRoot 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
    $files+=@('SHA256SUMS')
    $kit=Join-Path (Split-Path -Parent $kitRoot) ('unifef-backup-kit-'+$id+'.tar.gz')
    & tar.exe -czf $kit -C $kitRoot -- @files
    if($LASTEXITCODE -ne 0){throw 'Falha ao preparar kit de backup.'}
    $actual=@(& tar.exe -tzf $kit)
    if($LASTEXITCODE -ne 0 -or @(Compare-Object $files $actual).Count){throw 'Kit diverge da lista permitida.'}
    $hash=(Get-FileHash -LiteralPath $kit).Hash.ToLowerInvariant()
    $dispatcherName='unifef-backup-'+$id+'.sh'
    $dispatcher=Join-Path $access $dispatcherName
    $text=@'
set -eu
archive=/root/unifef-backup-kit-ID_TOKEN.tar.gz
folder=/root/unifef-backup-kit-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' PortableBackup.java SHA256SUMS export-preview-backup.sh portable-package.py | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
bash "$folder/export-preview-backup.sh" ID_TOKEN
'@
    [IO.File]::WriteAllText($dispatcher,$text.Replace('ID_TOKEN',$id).Replace('HASH_TOKEN',$hash).Replace("`r`n","`n")+"`n",$utf8)
    Write-Output '1/3: enviando somente as ferramentas de backup. Digite a senha root no prompt SSH.'
    & scp @options -- $kit $dispatcher 'root@179.188.193.35:/root/'
    if($LASTEXITCODE -ne 0){throw 'Ferramentas nao transferidas; backup nao iniciado.'}
    Write-Output '2/3: exportacao e teste de restauracao. Digite a senha root novamente; depois escolha e confirme uma senha exclusiva do backup (minimo 16 caracteres). Guarde-a e nao a envie aqui.'
    & ssh @options -t root@179.188.193.35 ('bash /root/'+$dispatcherName)
    if($LASTEXITCODE -ne 0){throw 'Exportacao/restauracao nao confirmada. Informe somente a etapa do erro, sem senhas.'}
}
if($id -notmatch '^[0-9a-f]{32}$'){throw 'Identificador de backup invalido.'}
$destination=Join-Path $root ('.local/portable-exports/vps/backup-'+$id+'-'+[guid]::NewGuid().ToString('N').Substring(0,8))
New-Item -ItemType Directory -Path $destination -Force|Out-Null
$filename='unifef-preview-'+$id+'.ufbackup'
$reportName='unifef-preview-'+$id+'.json'
Write-Output '3/3: baixando somente a copia cifrada e o comprovante de verificacao. Digite a senha root no prompt SSH.'
& scp @options -- ('root@179.188.193.35:/var/backups/unifef-comunica/'+$filename) ('root@179.188.193.35:/var/backups/unifef-comunica/'+$reportName) $destination
if($LASTEXITCODE -ne 0){throw 'Download incompleto. A copia na VPS foi preservada; use -DownloadOnly para tentar baixar novamente.'}
$report=Get-Content -LiteralPath (Join-Path $destination $reportName) -Raw -Encoding UTF8|ConvertFrom-Json
$copy=Join-Path $destination $filename
if($report.format -cne 'UNIFEF-LINUX-BACKUP-CHECK-1' -or $report.backupId -cne $id -or $report.fileName -cne $filename -or $report.databaseName -cne 'mkoperation_staging' -or $report.sha256 -notmatch '^[a-f0-9]{64}$' -or $report.cryptoRoundTripVerified -isnot [bool] -or -not $report.cryptoRoundTripVerified -or $report.isolatedRestoreVerified -isnot [bool] -or -not $report.isolatedRestoreVerified -or $report.liveDatabaseReplaced -isnot [bool] -or $report.liveDatabaseReplaced){throw 'Comprovante de verificacao invalido.'}
if((Get-FileHash -LiteralPath $copy).Hash -ine $report.sha256 -or (Get-Item -LiteralPath $copy).Length -ne [long]$report.bytes){throw 'Copia baixada diverge da copia conferida na VPS.'}
$stream=[IO.File]::OpenRead($copy)
try{$magic=New-Object byte[] 8; if($stream.Read($magic,0,8) -ne 8 -or [Text.Encoding]::ASCII.GetString($magic) -cne 'UFCBK001'){throw 'Formato cifrado inesperado.'}}finally{$stream.Dispose()}
$receipt=[pscustomobject]@{backupId=$id;copiedAtUtc=[DateTime]::UtcNow.ToString('o');path=$copy;sha256=$report.sha256;bytes=$report.bytes;serverIsolatedRestoreVerified=$true;encryptedCopyVerified=$true}
[IO.File]::WriteAllText((Join-Path $access 'last-verified-vps-backup.json'),($receipt|ConvertTo-Json),$utf8)
Write-Output 'UNIFEF_VPS_BACKUP_COPIED_OK'
Write-Output ('Backup protegido salvo no PC: '+$copy)
Write-Output 'Cifra, restauracao em banco descartavel na VPS e integridade da copia conferidas. O banco online foi preservado. Nenhum arquivo em claro foi baixado.'
