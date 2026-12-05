param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$hosts=Join-Path $access 'known_hosts'
$identity=@(& ssh-keygen -lf $hosts -E sha256)
if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1 -or ($identity[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH divergente.'}
$receipt=Get-Content -LiteralPath (Join-Path $access 'application-update-success.json') -Raw|ConvertFrom-Json
if($receipt.jarSha256 -cnotmatch '^[a-f0-9]{64}$'){throw 'Versao instalada nao identificada.'}
$id=[guid]::NewGuid().ToString('N')
$stage=Join-Path $access ('instagram-read-'+$id)
New-Item -ItemType Directory -Path $stage|Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
$files=@('InstagramReadDiagnostics.java','diagnose-instagram-read.sh')
foreach($file in $files){[IO.File]::WriteAllText((Join-Path $stage $file),(Get-Content -LiteralPath (Join-Path $root ('deployment/linux/'+$file)) -Raw -Encoding utf8).Replace("`r`n","`n"),$utf8)}
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+='SHA256SUMS';$package=$stage+'.tar.gz'
& tar.exe -czf $package -C $stage -- @files
if($LASTEXITCODE -ne 0){throw 'Falha ao montar diagnostico.'}
$hash=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant()
$dispatcher=Join-Path $access ('instagram-read-'+$id+'.sh')
$text=@'
set -eu
archive=/root/instagram-read-ID_TOKEN.tar.gz
folder=/root/instagram-read-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' InstagramReadDiagnostics.java SHA256SUMS diagnose-instagram-read.sh | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
bash "$folder/diagnose-instagram-read.sh" JAR_TOKEN
'@
$text=$text.Replace('ID_TOKEN',$id).Replace('HASH_TOKEN',$hash).Replace('JAR_TOKEN',$receipt.jarSha256)
[IO.File]::WriteAllText($dispatcher,$text.Replace("`r`n","`n")+"`n",$utf8)
$options=@('-o',('UserKnownHostsFile='+$hosts.Replace('\','/')),'-o','GlobalKnownHostsFile=none','-o','StrictHostKeyChecking=yes','-o','HostKeyAlgorithms=ssh-ed25519','-o','KexAlgorithms=curve25519-sha256','-o','PubkeyAuthentication=no','-o','PreferredAuthentications=password','-o','NumberOfPasswordPrompts=2','-o','ConnectTimeout=10')
$sharedSsh=Join-Path $PSScriptRoot 'vps-ssh-options.ps1'
if(Test-Path -LiteralPath $sharedSsh){. $sharedSsh; $options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $access}
elseif(Test-Path -LiteralPath (Join-Path $access 'ssh-auth.json')){throw 'Componente SSH compartilhado ausente; nenhuma autenticacao alternativa sera usada.'}

Write-Output 'Diagnostico de leitura: digite a senha root somente nos prompts SSH/SCP. Nenhuma publicacao sera criada.'
& scp @options -- $package $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia interrompida.'}
$report=Join-Path $access 'instagram-read-report.txt'
& ssh @options -T root@179.188.193.35 ('bash /root/instagram-read-'+$id+'.sh') | Tee-Object -FilePath $report | Out-Host
if($LASTEXITCODE -ne 0){throw 'Diagnostico nao confirmado. Informe somente a etapa do erro.'}
Write-Output ('Relatorio sanitizado salvo: '+$report)
