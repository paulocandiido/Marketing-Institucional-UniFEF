param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$hosts=Join-Path $access 'known_hosts'
$identity=@(& ssh-keygen -lf $hosts -E sha256)
if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1 -or ($identity[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH divergente.'}
. (Join-Path $PSScriptRoot 'vps-ssh-options.ps1')
$options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $access
$request=Get-Content -LiteralPath (Join-Path $access 'database-security-request.json') -Raw|ConvertFrom-Json
foreach($name in @('requestId','backupId')){if($request.$name -cnotmatch '^[a-f0-9]{32}$'){throw 'Identificador inesperado.'}}
foreach($name in @('backupSha256','jarSha256')){if($request.$name -cnotmatch '^[a-f0-9]{64}$'){throw 'Comprovante inesperado.'}}
$id=[guid]::NewGuid().ToString('N')
$stage=Join-Path $access ('unifef-database-recover-'+$id)
New-Item -ItemType Directory -Path $stage|Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
$files=@('recover-database.py','harden-database.py')
foreach($name in $files){[IO.File]::WriteAllText((Join-Path $stage $name),(Get-Content -LiteralPath (Join-Path $root ('deployment/linux/security/'+$name)) -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)}
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+='SHA256SUMS'
$package=$stage+'.tar.gz'
& tar.exe -czf $package -C $stage -- @files
if($LASTEXITCODE -ne 0){throw 'Pacote de retomada nao criado.'}
$hash=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant()
$dispatcher=Join-Path $access ('unifef-database-recover-'+$id+'.sh')
$text=@'
set -eu
umask 077
archive=/root/unifef-database-recover-ID_TOKEN.tar.gz
folder=/root/unifef-database-recover-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' SHA256SUMS recover-database.py harden-database.py | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
cd -- "$folder"
sha256sum --quiet -c SHA256SUMS
python3 "$folder/recover-database.py" REQUEST_TOKEN BACKUP_TOKEN BACKUP_HASH_TOKEN JAR_TOKEN
'@
$text=$text.Replace('BACKUP_HASH_TOKEN',$request.backupSha256).Replace('BACKUP_TOKEN',$request.backupId).Replace('JAR_TOKEN',$request.jarSha256).Replace('REQUEST_TOKEN',$request.requestId).Replace('HASH_TOKEN',$hash).Replace('ID_TOKEN',$id)
[IO.File]::WriteAllText($dispatcher,$text.Replace("`r`n","`n")+"`n",$utf8)
Write-Output 'Retomada do servico com configuracao anterior. Nao apaga nem restaura registros do banco. Informe a frase da chave SSH nos prompts.'
& scp.exe @options -- $package $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia nao concluida.'}
$lines=@(& ssh.exe @options -T root@179.188.193.35 ('bash /root/unifef-database-recover-'+$id+'.sh'))
$exitCode=$LASTEXITCODE
$output=$lines -join "`n"
$marker='UNIFEF_DATABASE_SERVICE_RECOVERED_OK'
if($exitCode -ne 0 -or -not $output.EndsWith($marker)){$lines|Out-Host;throw 'Retomada ainda nao confirmada; preserve a mensagem da etapa.'}
$json=$output.Substring(0,$output.Length-$marker.Length).Trim()
$report=$json|ConvertFrom-Json
if($report.maintenanceRequest -cne $request.requestId -or $report.installedJarSha256 -cne $request.jarSha256 -or
   $report.applicationRecovered -isnot [bool] -or -not $report.applicationRecovered -or $report.previousRuntimeRestored -isnot [bool] -or -not $report.previousRuntimeRestored){throw 'Comprovante de retomada divergente.'}
[IO.File]::WriteAllText((Join-Path $access 'database-service-recovery.json'),$json,$utf8)
Write-Output $marker
Write-Output 'Site retomado com os dados preservados. A conclusao da separacao de permissoes ainda sera conferida.'
