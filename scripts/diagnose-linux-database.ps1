param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$hosts=Join-Path $access 'known_hosts'
$identity=@(& ssh-keygen -lf $hosts -E sha256)
if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1 -or ($identity[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH divergente.'}
. (Join-Path $PSScriptRoot 'vps-ssh-options.ps1')
$options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $access
$id=[guid]::NewGuid().ToString('N')
$stage=Join-Path $access ('unifef-database-read-'+$id)
New-Item -ItemType Directory -Path $stage | Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
$files=@('inspect-database.py','inspect-database.sql')
foreach($name in $files){
    $source=Join-Path $root ('deployment/linux/security/'+$name)
    [IO.File]::WriteAllText((Join-Path $stage $name),(Get-Content -LiteralPath $source -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)
}
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+='SHA256SUMS'
$package=$stage+'.tar.gz'
& tar.exe -czf $package -C $stage -- @files
if($LASTEXITCODE -ne 0){throw 'Falha ao montar o diagnostico.'}
$hash=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant()
$dispatcher=Join-Path $access ('unifef-database-read-'+$id+'.sh')
$script=@'
set -eu
umask 077
archive=/root/unifef-database-read-ID_TOKEN.tar.gz
folder=/root/unifef-database-read-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -L "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' SHA256SUMS inspect-database.py inspect-database.sql | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
cd -- "$folder"
sha256sum --quiet -c SHA256SUMS
python3 "$folder/inspect-database.py"
'@
$script=$script.Replace('ID_TOKEN',$id).Replace('HASH_TOKEN',$hash)
[IO.File]::WriteAllText($dispatcher,$script.Replace("`r`n","`n")+"`n",$utf8)
Write-Output 'Diagnostico de leitura. Informe a frase da chave SSH somente nos prompts de transferencia e consulta.'
& scp.exe @options -- $package $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia do diagnostico nao concluida.'}
$lines=@(& ssh.exe @options -T root@179.188.193.35 ('bash /root/unifef-database-read-'+$id+'.sh'))
$exitCode=$LASTEXITCODE
$text=$lines -join "`n"
$marker='UNIFEF_DATABASE_READ_DIAGNOSTIC_OK'
if($exitCode -ne 0 -or -not $text.EndsWith($marker)){throw ('Diagnostico nao confirmado. Codigo SSH: '+$exitCode)}
$json=$text.Substring(0,$text.Length-$marker.Length).Trim()
$report=$json|ConvertFrom-Json
if($report.schemaVersion -ne 1 -or $report.readOnly -isnot [bool] -or -not $report.readOnly -or $report.database.name -cne 'mkoperation_staging'){throw 'Relatorio inesperado.'}
[IO.File]::WriteAllText((Join-Path $access 'database-read-report.json'),$json,$utf8)
Write-Output $marker
Write-Output 'Relatorio local salvo para conferencia. Nao houve alteracao do banco, reinicio ou publicacao.'
