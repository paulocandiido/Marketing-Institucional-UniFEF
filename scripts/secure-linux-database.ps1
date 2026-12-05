param([switch]$UseVerifiedBackup)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$hosts=Join-Path $access 'known_hosts'
$identity=@(& ssh-keygen -lf $hosts -E sha256)
if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1 -or ($identity[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH divergente.'}
. (Join-Path $PSScriptRoot 'vps-ssh-options.ps1')
$options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $access
$installed=Get-Content -LiteralPath (Join-Path $access 'application-update-success.json') -Raw|ConvertFrom-Json
$audit=Get-Content -LiteralPath (Join-Path $access 'database-read-report.json') -Raw -Encoding UTF8|ConvertFrom-Json
$age=([DateTimeOffset]::UtcNow-[DateTimeOffset]::Parse($audit.checkedAtUtc)).TotalHours
if($installed.jarSha256 -cnotmatch '^[a-f0-9]{64}$' -or $audit.installedJarSha256 -cne $installed.jarSha256 -or
   $audit.readOnly -isnot [bool] -or -not $audit.readOnly -or $audit.database.name -cne 'mkoperation_staging' -or
   $age -lt 0 -or $age -gt 24){throw 'Execute primeiro o diagnostico de leitura atualizado.'}
Write-Output 'Manutencao do banco: backup novo, PostgreSQL 17 atualizado e acesso restrito ao servico e a administracao da VPS.'
Write-Output 'Nao publique nem envie arquivos durante a manutencao. O site ficara temporariamente indisponivel; mantenha o terminal aberto.'
if(-not $UseVerifiedBackup){& (Join-Path $PSScriptRoot 'backup-linux-preview.ps1')}
$backup=Get-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Raw|ConvertFrom-Json
if($backup.backupId -cnotmatch '^[a-f0-9]{32}$' -or $backup.sha256 -cnotmatch '^[a-f0-9]{64}$' -or
   $backup.serverIsolatedRestoreVerified -isnot [bool] -or -not $backup.serverIsolatedRestoreVerified -or
   $backup.encryptedCopyVerified -isnot [bool] -or -not $backup.encryptedCopyVerified -or
   (Get-FileHash -LiteralPath $backup.path).Hash -ine $backup.sha256){throw 'Backup novo nao conferido.'}
if($UseVerifiedBackup){
    $previous=Get-Content -LiteralPath (Join-Path $access 'database-security-request.json') -Raw|ConvertFrom-Json
    $recovered=Get-Content -LiteralPath (Join-Path $access 'database-service-recovery.json') -Raw|ConvertFrom-Json
    $proof=Get-Content -LiteralPath ([IO.Path]::ChangeExtension($backup.path,'.json')) -Raw -Encoding UTF8|ConvertFrom-Json
    $backupAge=([DateTimeOffset]::UtcNow-[DateTimeOffset]::Parse($proof.createdAt)).TotalSeconds
    if($recovered.applicationRecovered -isnot [bool] -or -not $recovered.applicationRecovered -or
       $recovered.previousRuntimeRestored -isnot [bool] -or -not $recovered.previousRuntimeRestored -or
       $recovered.maintenanceRequest -cne $previous.requestId -or $recovered.installedJarSha256 -cne $installed.jarSha256 -or
       $previous.backupId -cne $backup.backupId -or $previous.backupSha256 -cne $backup.sha256 -or
       $proof.backupId -cne $backup.backupId -or $proof.sha256 -cne $backup.sha256 -or $backupAge -lt 0 -or $backupAge -gt 7200){throw 'Retomada ou backup recente nao conferidos; nada sera aplicado.'}
    Write-Output 'Reaproveitando o backup recente ja restaurado, cifrado e conferido no PC. Nenhuma senha de backup sera solicitada.'
}
$id=[guid]::NewGuid().ToString('N')
$stage=Join-Path $access ('unifef-database-security-'+$id)
New-Item -ItemType Directory -Path $stage | Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
$files=@('harden-database.py','database-runtime-privileges.sql','inspect-database.py','inspect-database.sql')
foreach($name in $files){
    [IO.File]::WriteAllText((Join-Path $stage $name),(Get-Content -LiteralPath (Join-Path $root ('deployment/linux/security/'+$name)) -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)
}
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+='SHA256SUMS'
$package=$stage+'.tar.gz'
& tar.exe -czf $package -C $stage -- @files
if($LASTEXITCODE -ne 0){throw 'Falha ao montar manutencao.'}
$hash=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant()
$dispatcher=Join-Path $access ('unifef-database-security-'+$id+'.sh')
$text=@'
set -eu
umask 077
archive=/root/unifef-database-security-ID_TOKEN.tar.gz
folder=/root/unifef-database-security-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' SHA256SUMS harden-database.py database-runtime-privileges.sql inspect-database.py inspect-database.sql | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
cd -- "$folder"
sha256sum --quiet -c SHA256SUMS
python3 "$folder/harden-database.py" ID_TOKEN BACKUP_TOKEN BACKUP_HASH_TOKEN JAR_TOKEN
'@
$text=$text.Replace('BACKUP_HASH_TOKEN',$backup.sha256).Replace('BACKUP_TOKEN',$backup.backupId).Replace('JAR_TOKEN',$installed.jarSha256).Replace('HASH_TOKEN',$hash).Replace('ID_TOKEN',$id)
[IO.File]::WriteAllText($dispatcher,$text.Replace("`r`n","`n")+"`n",$utf8)
$request=@{requestId=$id;backupId=$backup.backupId;backupSha256=$backup.sha256;jarSha256=$installed.jarSha256;packageSha256=$hash;packagePath=$package;createdAtUtc=[DateTimeOffset]::UtcNow.ToString('o')}
[IO.File]::WriteAllText((Join-Path $access 'database-security-request.json'),($request|ConvertTo-Json),$utf8)
Write-Output 'Informe a frase da chave SSH nos prompts. A manutencao nao solicita senha do site nem chaves da Meta.'
& scp.exe @options -- $package $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia nao concluida. A manutencao nao foi iniciada.'}
$begin='UNIFEF_DATABASE_SECURITY_REPORT_BEGIN'
$end='UNIFEF_DATABASE_SECURITY_APPLIED_OK'
$reportStarted=$false
$lines=@(& ssh.exe @options -T root@179.188.193.35 ('bash /root/unifef-database-security-'+$id+'.sh') | ForEach-Object {
    if($_ -eq $begin){$reportStarted=$true}
    elseif(-not $reportStarted){Write-Host $_}
    $_
})
$exitCode=$LASTEXITCODE
$output=$lines -join "`n"
if($exitCode -ne 0 -or -not $output.EndsWith($end) -or $output.IndexOf($begin) -lt 0){
    $lines|Out-Host
    throw 'Manutencao nao confirmada. Informe somente a etapa; nao repita o instalador inicial.'
}
$json=$output.Substring($output.LastIndexOf($begin)+$begin.Length)
$json=$json.Substring(0,$json.LastIndexOf($end)).Trim()
$report=$json|ConvertFrom-Json
if($report.schemaVersion -ne 1 -or $report.readOnly -isnot [bool] -or -not $report.readOnly -or $report.database.name -cne 'mkoperation_staging' -or
   $report.maintenanceRequest -cne $id -or $report.installedJarSha256 -cne $installed.jarSha256 -or
   $report.backupId -cne $backup.backupId -or $report.backupSha256 -cne $backup.sha256 -or $report.runtimeRole -cne 'unifef_runtime' -or
   $report.otherDatabaseDenied -isnot [bool] -or -not $report.otherDatabaseDenied -or
   $report.postgresqlUpdated -isnot [bool] -or -not $report.postgresqlUpdated){throw 'Comprovante final divergente; preserve a mensagem da etapa.'}
[IO.File]::WriteAllText((Join-Path $access 'database-security-success.json'),$json,$utf8)
Write-Output $end
Write-Output 'Entre novamente com seu usuario e senha atuais. Dados, conexoes, senha minima e 2FA foram preservados.'
