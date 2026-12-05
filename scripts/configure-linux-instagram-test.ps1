param([switch]$ResumeActivation)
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
$requestFile=Join-Path $access 'instagram-test-request.json'
if($ResumeActivation){
    $request=Get-Content -LiteralPath $requestFile -Raw|ConvertFrom-Json
    $id=[string]$request.requestId
    if($id -notmatch '^[0-9a-f]{32}$'){throw 'Identificador de preparacao invalido.'}
}else{
    $package=Get-Content -LiteralPath (Join-Path $access 'linux-instagram-package.json') -Raw|ConvertFrom-Json
    $path=[IO.Path]::GetFullPath($package.packagePath)
    $allowed=[IO.Path]::GetFullPath((Join-Path $root '.local/linux-instagram-packages')).TrimEnd('\')+'\'
    if(-not $path.StartsWith($allowed,[StringComparison]::OrdinalIgnoreCase) -or [IO.Path]::GetFileName($path) -notmatch '^unifef-instagram-test-[0-9]{8}-[0-9]{6}-[0-9a-f]{8}\.tar\.gz$' -or $package.sha256 -notmatch '^[0-9a-f]{64}$' -or (Get-FileHash -LiteralPath $path).Hash -ine $package.sha256){throw 'Kit alterado ou caminho inesperado.'}
    $id=[guid]::NewGuid().ToString('N')
    $request=[pscustomobject]@{requestId=$id;packageSha256=$package.sha256;createdAtUtc=[DateTime]::UtcNow.ToString('o')}
    [IO.File]::WriteAllText($requestFile,($request|ConvertTo-Json),$utf8)
    $dispatcher=Join-Path $access ('unifef-instagram-test-'+$id+'.sh')
    $remote=@'
set -eu
phase=${1:-}
test "$phase" = prepare -o "$phase" = activate
archive=/root/ARCHIVE_TOKEN
folder=/root/unifef-instagram-test-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' PortableBackup.java SHA256SUMS configure-instagram-test.sh export-preview-backup.sh manifest.json mkoperation.jar portable-package.py | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
if test "$phase" = prepare; then bash "$folder/configure-instagram-test.sh" prepare ID_TOKEN
else bash "$folder/configure-instagram-test.sh" activate ID_TOKEN "${2:-}"; fi
'@
    [IO.File]::WriteAllText($dispatcher,$remote.Replace('ARCHIVE_TOKEN',[IO.Path]::GetFileName($path)).Replace('ID_TOKEN',$id).Replace('HASH_TOKEN',$package.sha256).Replace("`r`n","`n")+"`n",$utf8)
    Write-Output 'Preparacao: digite a senha root nas conexoes. Depois informe ID/chave secreta do APP DO INSTAGRAM e versao Graph somente no terminal oculto. Nao envie esses dados aqui.'
    & scp @options -- $path $dispatcher 'root@179.188.193.35:/root/'
    if($LASTEXITCODE -ne 0){throw 'Transferencia nao concluida; nenhuma ativacao iniciada.'}
    & ssh @options -t root@179.188.193.35 ('bash /root/unifef-instagram-test-'+$id+'.sh prepare')
    if($LASTEXITCODE -ne 0){throw 'Preparacao nao confirmada. O site continua no modo anterior; informe apenas a etapa do erro.'}
}
# Also resumes a verified preparation whose download was interrupted.
$receiptPath=Join-Path $access 'last-verified-vps-backup.json'
$receipt=$null
if(Test-Path -LiteralPath $receiptPath){$receipt=Get-Content -LiteralPath $receiptPath -Raw|ConvertFrom-Json}
if(-not $receipt -or $receipt.backupId -cne $id){
    [IO.File]::WriteAllText((Join-Path $access 'backup-request.json'),(@{backupId=$id}|ConvertTo-Json),$utf8)
    & (Join-Path $PSScriptRoot 'backup-linux-preview.ps1') -DownloadOnly
}
$receipt=Get-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Raw|ConvertFrom-Json
if($receipt.backupId -cne $id -or $receipt.sha256 -notmatch '^[0-9a-f]{64}$' -or $receipt.serverIsolatedRestoreVerified -isnot [bool] -or -not $receipt.serverIsolatedRestoreVerified -or $receipt.encryptedCopyVerified -isnot [bool] -or -not $receipt.encryptedCopyVerified -or (Get-FileHash -LiteralPath $receipt.path).Hash -ine $receipt.sha256){throw 'Ativacao recusada: a copia protegida desta preparacao nao foi conferida no PC.'}
Write-Output 'Ativacao: digite a senha root. A aplicacao sera reiniciada; os dados e usuarios serao preservados. Nenhuma postagem sera disparada por este roteiro.'
& ssh @options -t root@179.188.193.35 ('bash /root/unifef-instagram-test-'+$id+'.sh activate '+$receipt.sha256)
if($LASTEXITCODE -ne 0){throw 'Ativacao nao confirmada. Preserve a mensagem da etapa; nao redefina senhas nem repita o instalador inicial.'}
[IO.File]::WriteAllText((Join-Path $access 'linux-instagram-activation.json'),(@{requestId=$id;backupId=$id;activatedAtUtc=[DateTime]::UtcNow.ToString('o');profile='linux-instagram-test';allowedUsernames=@('curso.sistemas','instituicaofef')}|ConvertTo-Json -Depth 4),$utf8)
Write-Output 'UNIFEF_LINUX_INSTAGRAM_TEST_READY'
Write-Output 'Reentre na Direcao e conecte os dois perfis via OAuth. Publicacao final exige Marketing habilitado e confirmacao da versao.'
