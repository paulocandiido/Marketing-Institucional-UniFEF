param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$knownHosts=Join-Path $access 'known_hosts'
$record=Get-Content -LiteralPath (Join-Path $access 'deploy-package.json') -Raw|ConvertFrom-Json
$package=[IO.Path]::GetFullPath($record.packagePath)
$allowed=[IO.Path]::GetFullPath((Join-Path $root '.local/linux-packages')).TrimEnd('\')+'\'
if(-not $package.StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase) -or [IO.Path]::GetFileName($package) -notmatch '^unifef-preview-[0-9]{8}-[0-9]{6}-[0-9a-f]{8}\.tar\.gz$'){throw 'Caminho de pacote inesperado.'}
if($record.sha256 -notmatch '^[0-9a-f]{64}$' -or (Get-FileHash -LiteralPath $package -Algorithm SHA256).Hash -ine $record.sha256){throw 'Pacote alterado. Implantacao recusada.'}
$fingerprint=@(& ssh-keygen -lf $knownHosts -E sha256)
if($LASTEXITCODE -ne 0 -or $fingerprint.Count -ne 1 -or ($fingerprint[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH diferente da conferida no console.'}
$options=@('-o',('UserKnownHostsFile='+$knownHosts.Replace('\','/')),'-o','GlobalKnownHostsFile=none',
    '-o','StrictHostKeyChecking=yes','-o','HostKeyAlgorithms=ssh-ed25519','-o','KexAlgorithms=curve25519-sha256',
    '-o','PubkeyAuthentication=no','-o','PreferredAuthentications=password','-o','NumberOfPasswordPrompts=2','-o','ConnectTimeout=10')
$sharedSsh=Join-Path $PSScriptRoot 'vps-ssh-options.ps1'
if(Test-Path -LiteralPath $sharedSsh){. $sharedSsh; $options=Get-UniFefSshOptions -HostsFile $knownHosts -AccessDirectory $access}
elseif(Test-Path -LiteralPath (Join-Path $access 'ssh-auth.json')){throw 'Componente SSH compartilhado ausente; nenhuma autenticacao alternativa sera usada.'}

$suffix=$record.sha256.Substring(0,16)
$remoteArchive='/root/'+[IO.Path]::GetFileName($package)
$remoteFolder='/root/unifef-preview-'+$suffix
$remote=@'
set -eu
archive=ARCHIVE_TOKEN
folder=FOLDER_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' Caddyfile README.md SHA256SUMS install-preview.sh manifest.json mkoperation.jar unifef-comunica.service validate-public-dns.py | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
chmod 0700 "$folder/install-preview.sh"
bash "$folder/install-preview.sh"
'@
$remote=$remote.Replace('ARCHIVE_TOKEN',$remoteArchive).Replace('FOLDER_TOKEN',$remoteFolder).Replace('HASH_TOKEN',$record.sha256).Replace("`r`n","`n")
# Transfer the dispatcher as a file too. This avoids Windows PowerShell 5's
# legacy native argument quoting of embedded quotes/newlines in shell code.
$dispatcherName='unifef-preview-'+$suffix+'.sh'
$dispatcher=Join-Path $access $dispatcherName
[IO.File]::WriteAllText($dispatcher,$remote+"`n",(New-Object Text.UTF8Encoding($false)))
Write-Output '1/2: transferencia do pacote verificado. Digite a senha root somente no prompt SSH.'
# Native SCP transfers the binary unchanged; never pipe JAR/tar bytes through Windows PowerShell 5.
& scp @options -- $package $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia nao concluida; nenhuma instalacao iniciada.'}
Write-Output '2/2: instalacao. Digite novamente a senha root. Depois escolha seu usuario pessoal e uma senha nova da Direcao (16 caracteres ou mais).'
Write-Output 'Nao envie senhas na conversa. Este terminal nao grava as respostas em relatorio.'
& ssh @options -t root@179.188.193.35 ('bash /root/'+$dispatcherName)
if($LASTEXITCODE -ne 0){throw ('Instalacao nao confirmada. Codigo SSH: '+$LASTEXITCODE+'. Informe somente a etapa/mensagem de erro, sem senhas.')}
Write-Output 'Instalador concluido. O acesso externo, login e backup ainda serao conferidos antes de encerrar a implantacao.'
