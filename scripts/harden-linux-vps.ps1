param([string]$KeyPath='', [switch]$UpdatePackages)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$hosts=Join-Path $access 'known_hosts'
$hostIdentity=@(& ssh-keygen -lf $hosts -E sha256)
if($LASTEXITCODE -ne 0 -or $hostIdentity.Count -ne 1 -or ($hostIdentity[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH divergente. Nada sera aplicado.'}
. (Join-Path $PSScriptRoot 'vps-ssh-options.ps1')
$options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $access
$homeDirectory=[Environment]::GetFolderPath('UserProfile')
if(-not $KeyPath){$KeyPath=Join-Path $homeDirectory '.ssh/unifef-comunica-admin'}
$KeyPath=[IO.Path]::GetFullPath($KeyPath)
$allowed=[IO.Path]::GetFullPath((Join-Path $homeDirectory '.ssh')).TrimEnd('\')+'\'
if(-not $KeyPath.StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase)){throw 'Escolha uma chave dentro de sua pasta pessoal .ssh, fora do projeto/OneDrive.'}
if(-not(Test-Path -LiteralPath $KeyPath)){
    if(Test-Path -LiteralPath ($KeyPath+'.pub')){throw 'Ja existe uma chave publica com esse nome. Nenhum arquivo sera sobrescrito.'}
    New-Item -ItemType Directory -Path ([IO.Path]::GetDirectoryName($KeyPath)) -Force|Out-Null
    Write-Output 'Crie uma frase de protecao forte para sua chave (16 caracteres ou mais) nos prompts do ssh-keygen. Guarde-a; nao envie na conversa.'
    & ssh-keygen -t ed25519 -a 64 -f $KeyPath -C 'unifef-comunica-admin'
    if($LASTEXITCODE -ne 0){throw 'Criacao da chave nao concluida. A VPS nao foi alterada.'}
    $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    & icacls.exe $KeyPath /inheritance:r /grant:r ('*'+$sid+':(F)')|Out-Null
    if($LASTEXITCODE -ne 0){throw 'Permissoes da chave nao conferidas. A VPS nao foi alterada.'}
}
if(((Get-Item -LiteralPath $KeyPath -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)){throw 'Chave simbolica recusada.'}
$publicPath=$KeyPath+'.pub'
if(-not(Test-Path -LiteralPath $publicPath -PathType Leaf) -or ((Get-Item -LiteralPath $publicPath -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)){throw 'Arquivo publico ausente ou simbolico recusado.'}
$public=[IO.File]::ReadAllText($publicPath).Trim()
if($public.Length -gt 4096 -or $public -cnotmatch '^ssh-ed25519 [A-Za-z0-9+/]+={0,2}( [A-Za-z0-9@._-]+)?$'){throw 'Chave publica ED25519 invalida.'}
Write-Output 'Conferencia LOCAL antes de acessar a VPS: digite novamente a frase escolhida para esta chave. Nenhuma parte privada sera exibida ou enviada.'
$derived=@(& ssh-keygen -y -f $KeyPath)
if($LASTEXITCODE -ne 0){throw 'A frase nao desbloqueou esta chave. Nenhuma conexao SSH foi iniciada por esta etapa.'}
if($derived.Count -ne 1){throw 'Parte publica derivada nao conferida; conexao interrompida.'}
$derivedParts=$derived[0].Trim() -split '\s+'
$publicParts=$public -split '\s+'
if($derivedParts.Count -lt 2 -or $derivedParts[0] -cne $publicParts[0] -or $derivedParts[1] -cne $publicParts[1]){throw 'Arquivo publico nao corresponde a chave desbloqueada. Conexao interrompida.'}
$derived=$null
Write-Output 'UNIFEF_LOCAL_KEY_UNLOCK_OK'
$identity=@(& ssh-keygen -lf $publicPath -E sha256)
if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1){throw 'Chave publica nao conferida.'}
$fingerprint=($identity[0] -split '\s+')[1]
if($fingerprint -cnotmatch '^SHA256:[A-Za-z0-9+/]{43}$'){throw 'Impressao digital da chave invalida.'}
$backup=Get-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Raw|ConvertFrom-Json
if($backup.serverIsolatedRestoreVerified -isnot [bool] -or -not $backup.serverIsolatedRestoreVerified -or $backup.encryptedCopyVerified -isnot [bool] -or -not $backup.encryptedCopyVerified -or (Get-FileHash -LiteralPath $backup.path).Hash -ine $backup.sha256){throw 'Backup protegido nao conferido no PC.'}
$version=Get-Content -LiteralPath (Join-Path $access 'application-update-success.json') -Raw|ConvertFrom-Json
foreach($hash in @($backup.sha256,$version.jarSha256)){if($hash -cnotmatch '^[a-f0-9]{64}$'){throw 'Comprovante de hash invalido.'}}
if($backup.backupId -cnotmatch '^[a-f0-9]{32}$'){throw 'Comprovante de backup invalido.'}
$id=[guid]::NewGuid().ToString('N')
$directory=Join-Path $root '.local/security-packages'
$stage=Join-Path $directory ('unifef-security-'+$id)
New-Item -ItemType Directory -Path $stage -Force|Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
foreach($name in @('harden-vps.sh','Caddyfile.previous')){
    [IO.File]::WriteAllText((Join-Path $stage $name),(Get-Content -LiteralPath (Join-Path $root ('deployment/linux/security/'+$name)) -Raw).Replace("`r`n","`n"),$utf8)
}
[IO.File]::WriteAllText((Join-Path $stage 'Caddyfile'),(Get-Content -LiteralPath (Join-Path $root 'deployment/linux/Caddyfile') -Raw).Replace("`r`n","`n"),$utf8)
[IO.File]::WriteAllText((Join-Path $stage 'admin.pub'),$public+"`n",$utf8)
$files=@('harden-vps.sh','Caddyfile','Caddyfile.previous','admin.pub')
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$archive=$stage+'.tar.gz'
& tar.exe -czf $archive -C $stage -- @files SHA256SUMS
if($LASTEXITCODE -ne 0){throw 'Pacote de seguranca nao criado.'}
$archiveHash=(Get-FileHash -LiteralPath $archive).Hash.ToLowerInvariant()
$dispatcher=Join-Path $directory ('unifef-security-'+$id+'.sh')
$text=@'
set -eu
archive=/root/unifef-security-ID_TOKEN.tar.gz
folder=/root/unifef-security-ID_TOKEN
test ! -L "$archive"
test ! -L "$folder"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
expected=$(printf '%s\n' harden-vps.sh Caddyfile Caddyfile.previous admin.pub SHA256SUMS | LC_ALL=C sort)
test "$(tar -tzf "$archive" | LC_ALL=C sort)" = "$expected"
install -d -m 0700 "$folder"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
cd "$folder"
sha256sum --quiet -c SHA256SUMS
bash "$folder/harden-vps.sh" authorize ID_TOKEN FP_TOKEN
'@
$text=$text.Replace('ID_TOKEN',$id).Replace('HASH_TOKEN',$archiveHash).Replace('FP_TOKEN',$fingerprint)
[IO.File]::WriteAllText($dispatcher,$text.Replace("`r`n","`n")+"`n",$utf8)
$request=@{requestId=$id;publicKeyFingerprint=$fingerprint;keyPath=$KeyPath;packagePath=$archive;sha256=$archiveHash;jarSha256=$version.jarSha256;backupId=$backup.backupId;backupSha256=$backup.sha256;packagesUpdated=[bool]$UpdatePackages}
[IO.File]::WriteAllText((Join-Path $access 'security-request.json'),($request|ConvertTo-Json),$utf8)
Write-Output '1/4: instalando somente a chave publica adicional. Autentique apenas nos prompts SSH.'
& scp @options -- $archive $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia nao concluida.'}
& ssh @options -t root@179.188.193.35 ('bash /root/unifef-security-'+$id+'.sh')
if($LASTEXITCODE -ne 0){throw 'Chave publica nao confirmada. A senha SSH nao foi desabilitada por este roteiro.'}
$keyOptions=@('-o',('UserKnownHostsFile='+$hosts.Replace('\','/')),'-o','GlobalKnownHostsFile=none','-o','StrictHostKeyChecking=yes','-o','HostKeyAlgorithms=ssh-ed25519','-o','KexAlgorithms=curve25519-sha256',
    '-o','ConnectTimeout=10','-o','ServerAliveInterval=15','-o','ServerAliveCountMax=3','-i',$KeyPath,'-o','IdentitiesOnly=yes','-o','PubkeyAuthentication=yes','-o','PasswordAuthentication=no','-o','KbdInteractiveAuthentication=no','-o','PreferredAuthentications=publickey')
Write-Output '2/4: teste NOVO somente por chave. Informe a frase da chave quando solicitada; a senha root nao sera utilizada nesta conexao.'
# No embedded quotes/backslashes: Windows PowerShell 5.1 changes them in native argv.
$proofCommand='id -u'
$proof=@(& ssh @keyOptions root@179.188.193.35 $proofCommand)
$proofExit=$LASTEXITCODE
if($proofExit -ne 0){throw ('Conexao por chave nao concluiu (codigo SSH '+$proofExit+'). A senha SSH nao foi desabilitada por este roteiro.')}
if($proof.Count -ne 1 -or $proof[0].Trim() -cne '0'){throw 'A conexao respondeu, mas a identidade root nao foi confirmada. Configuracao SSH preservada.'}
$sshAuthRecord=@{mode='key';host='179.188.193.35';user='root';keyPath=$KeyPath;publicKeyFingerprint=$fingerprint}
[IO.File]::WriteAllText((Join-Path $access 'ssh-auth.json'),($sshAuthRecord|ConvertTo-Json),$utf8)
Write-Output '3/4: configurando SSH por chave, bloqueio de tentativas e HTTPS. Retorno automatico em cinco minutos se a nova conexao nao for confirmada.'
$packages=if($UpdatePackages){'upgrade'}else{'keep'}
$remote='bash /root/unifef-security-'+$id+'/harden-vps.sh apply '+$id+' '+$fingerprint+' '+$backup.backupId+' '+$backup.sha256+' '+$version.jarSha256+' '+$packages
& ssh @keyOptions -t root@179.188.193.35 $remote
if($LASTEXITCODE -ne 0){throw 'Configuracao nao confirmada. Preserve a etapa; o retorno temporizado protege o acesso apos a alteracao do SSH.'}
Write-Output '4/4: confirmando outra conexao por chave e verificando HTTPS, banco e servicos.'
$result=@(& ssh @keyOptions root@179.188.193.35 ('bash /root/unifef-security-'+$id+'/harden-vps.sh confirm '+$id+' '+$fingerprint))
if($LASTEXITCODE -ne 0 -or $result -cnotcontains 'UNIFEF_VPS_SECURITY_CONFIRMED_OK'){throw 'Nova conexao nao confirmada. Nao cancele o retorno automatico; preserve a mensagem.'}
$receipt=@{requestId=$id;completedAtUtc=[DateTime]::UtcNow.ToString('o');keyOnlySshConfirmed=$true;httpsAndServicesConfirmed=$true;packagesUpdated=[bool]$UpdatePackages;rebootRequired=($result -ccontains 'UNIFEF_REBOOT_REQUIRED')}
[IO.File]::WriteAllText((Join-Path $access 'security-success.json'),($receipt|ConvertTo-Json),$utf8)
Write-Output 'UNIFEF_VPS_SECURITY_CONFIRMED_OK'
if($receipt.rebootRequired){Write-Output 'Ha reinicio do Ubuntu pendente. O site permanece ligado; use o roteiro de reinicio conferido antes de concluir a manutencao.'}
Write-Output 'Futuros roteiros usarao a frase da chave SSH. A senha root continua valida no console da Locaweb. Nenhuma senha do sistema ou opcao de 2FA foi alterada.'
