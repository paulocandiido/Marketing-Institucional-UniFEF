param([switch]$Resume)
$ErrorActionPreference='Stop'
function Get-UpdateFileSha256([string]$LiteralPath) {
    $stream = [IO.File]::OpenRead($LiteralPath)
    try {
        $sha = [Security.Cryptography.SHA256]::Create()
        try { return [BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-', '') }
        finally { $sha.Dispose() }
    } finally { $stream.Dispose() }
}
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

$requestPath=Join-Path $access 'application-update-request.json'
$utf8=New-Object Text.UTF8Encoding($false)
if($Resume){$record=Get-Content -LiteralPath $requestPath -Raw|ConvertFrom-Json}
else{
    $package=Get-Content -LiteralPath (Join-Path $access 'application-update-package.json') -Raw|ConvertFrom-Json
    $receipt=Get-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Raw|ConvertFrom-Json
    if($receipt.serverIsolatedRestoreVerified -isnot [bool] -or -not $receipt.serverIsolatedRestoreVerified -or $receipt.encryptedCopyVerified -isnot [bool] -or -not $receipt.encryptedCopyVerified -or (Get-UpdateFileSha256 $receipt.path) -ine $receipt.sha256){throw 'Backup anterior nao conferido no PC.'}
    $record=[pscustomobject]@{requestId=[guid]::NewGuid().ToString('N');packagePath=$package.packagePath;sha256=$package.sha256;previousJarSha256=$package.previousJarSha256;jarSha256=$package.jarSha256;backupId=$receipt.backupId;backupSha256=$receipt.sha256}
}
foreach($name in @('requestId','backupId')){if($record.$name -cnotmatch '^[a-f0-9]{32}$'){throw 'Identificador invalido.'}}
foreach($name in @('sha256','previousJarSha256','jarSha256','backupSha256')){if($record.$name -cnotmatch '^[a-f0-9]{64}$'){throw 'Hash invalido.'}}
$path=[IO.Path]::GetFullPath($record.packagePath)
$allowed=[IO.Path]::GetFullPath((Join-Path $root '.local/linux-updates')).TrimEnd('\')+'\'
if(-not $path.StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase) -or [IO.Path]::GetFileName($path) -cnotmatch '^unifef-update-[0-9]{8}-[0-9]{6}-[a-f0-9]{8}\.tar\.gz$' -or (Get-UpdateFileSha256 $path) -ine $record.sha256){throw 'Pacote alterado ou caminho nao permitido.'}
$id=$record.requestId
[IO.File]::WriteAllText($requestPath,($record|ConvertTo-Json),$utf8)
$dispatcher=Join-Path $access ('unifef-update-'+$id+'.sh')
$text=@'
set -eu
archive=/root/ARCHIVE_TOKEN
folder=/root/unifef-update-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' ARCHIVE_HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' SHA256SUMS manifest.json mkoperation.jar update-application.sh ValidateApplicationUpdate.java | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
bash "$folder/update-application.sh" ID_TOKEN OLD_TOKEN NEW_TOKEN BACKUP_ID_TOKEN BACKUP_HASH_TOKEN
'@
# Replace the more specific tokens first; all values above are bounded hex or filenames.
$text=$text.Replace('ARCHIVE_HASH_TOKEN',$record.sha256).Replace('ARCHIVE_TOKEN',[IO.Path]::GetFileName($path)).Replace('BACKUP_ID_TOKEN',$record.backupId).Replace('BACKUP_HASH_TOKEN',$record.backupSha256).Replace('OLD_TOKEN',$record.previousJarSha256).Replace('NEW_TOKEN',$record.jarSha256).Replace('ID_TOKEN',$id)
[IO.File]::WriteAllText($dispatcher,$text.Replace("`r`n","`n")+"`n",$utf8)
Write-Output '1/2: transferindo a atualizacao verificada. Autentique-se no prompt do SCP.'
& scp @options -- $path $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia nao concluida; atualizacao nao iniciada.'}
Write-Output '2/2: instalando a atualizacao. Autentique-se no prompt SSH.'
& ssh @options -t root@179.188.193.35 ('bash /root/unifef-update-'+$id+'.sh')
if($LASTEXITCODE -ne 0){throw 'Atualizacao nao confirmada. Preserve a mensagem da etapa; nao repita o instalador inicial.'}
[IO.File]::WriteAllText((Join-Path $access 'application-update-success.json'),(@{requestId=$id;jarSha256=$record.jarSha256;completedAtUtc=[DateTime]::UtcNow.ToString('o')}|ConvertTo-Json),$utf8)
Write-Output 'UNIFEF_APPLICATION_UPDATED_OK'
Write-Output 'Recarregue o site com Ctrl+F5.'
