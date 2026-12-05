param([switch]$PrepareOnly)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$hosts=Join-Path $access 'known_hosts'
$identity=@(& ssh-keygen -lf $hosts -E sha256)
if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1 -or ($identity[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'){throw 'Identidade SSH divergente.'}
$installed=Get-Content -LiteralPath (Join-Path $access 'application-update-success.json') -Raw|ConvertFrom-Json
if($installed.jarSha256 -cnotmatch '^[a-f0-9]{64}$'){throw 'Versao instalada nao identificada.'}
$id=[guid]::NewGuid().ToString('N')
$stage=Join-Path $access ('unifef-courses-'+$id)
New-Item -ItemType Directory -Path $stage|Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
$files=@('register-unifef-courses.sh','register-unifef-courses.sql')
foreach($file in $files){
  $source=Join-Path $root ('deployment/linux/'+$file)
  [IO.File]::WriteAllText((Join-Path $stage $file),(Get-Content -LiteralPath $source -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)
}
$sqlHash=(Get-FileHash -LiteralPath (Join-Path $stage 'register-unifef-courses.sql')).Hash.ToLowerInvariant()
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+='SHA256SUMS'
$package=$stage+'.tar.gz'
& tar.exe -czf $package -C $stage -- @files
if($LASTEXITCODE -ne 0){throw 'Falha ao montar o cadastro dos cursos.'}
$hash=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant()
$dispatcher=Join-Path $access ('unifef-courses-'+$id+'.sh')
$text=@'
set -eu
umask 077
archive=/root/unifef-courses-ID_TOKEN.tar.gz
folder=/root/unifef-courses-ID_TOKEN
test ! -L "$archive"
printf '%s  %s\n' HASH_TOKEN "$archive" | sha256sum --status -c -
test ! -e "$folder"
install -d -m 0700 "$folder"
expected=$(printf '%s\n' SHA256SUMS register-unifef-courses.sh register-unifef-courses.sql | LC_ALL=C sort)
actual=$(tar -tzf "$archive" | LC_ALL=C sort)
test "$expected" = "$actual"
tar --extract --gzip --no-same-owner --no-same-permissions --file "$archive" --directory "$folder"
bash "$folder/register-unifef-courses.sh" ID_TOKEN JAR_TOKEN
'@
$text=$text.Replace('ID_TOKEN',$id).Replace('HASH_TOKEN',$hash).Replace('JAR_TOKEN',$installed.jarSha256)
[IO.File]::WriteAllText($dispatcher,$text.Replace("`r`n","`n")+"`n",$utf8)
$request=@{requestId=$id;packagePath=$package;sha256=$hash;catalogSha256=$sqlHash;jarSha256=$installed.jarSha256;courseCount=32}
[IO.File]::WriteAllText((Join-Path $access 'course-catalog-request.json'),($request|ConvertTo-Json),$utf8)
if($PrepareOnly){Write-Output 'UNIFEF_COURSE_CATALOG_PREPARED_OK';return}
. (Join-Path $PSScriptRoot 'vps-ssh-options.ps1')
$options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $access
Write-Output '1/2: enviando o cadastro dos 32 cursos. Informe a frase da chave somente no prompt SSH.'
& scp @options -- $package $dispatcher 'root@179.188.193.35:/root/'
if($LASTEXITCODE -ne 0){throw 'Transferencia nao concluida; cadastro nao iniciado.'}
Write-Output '2/2: incluindo somente cursos ausentes, sem reiniciar o site. Informe a frase da chave no prompt SSH.'
$output=@(& ssh @options -T root@179.188.193.35 ('bash /root/unifef-courses-'+$id+'.sh'))
if($LASTEXITCODE -ne 0){throw 'Cadastro nao confirmado. Preserve a mensagem; nao execute reset ou instalacao inicial.'}
try{
  $receipt=($output -join "`n")|ConvertFrom-Json
  if($receipt.format -cne 'UNIFEF-COURSE-CATALOG-1' -or $receipt.requestId -cne $id -or
      $receipt.catalogSha256 -cne $sqlHash -or $receipt.databaseName -cne 'mkoperation_staging' -or
      $receipt.applicationUnchanged -isnot [bool] -or -not $receipt.applicationUnchanged){throw 'Comprovante divergente.'}
  foreach($key in @('requested','created','existing','inactiveExisting')){
    $value=$receipt.$key
    if(($value -isnot [int] -and $value -isnot [long]) -or $value -lt 0 -or $value -gt 32){throw 'Contagem invalida.'}
  }
  if($receipt.requested -ne 32 -or $receipt.created+$receipt.existing -ne 32 -or $receipt.inactiveExisting -gt $receipt.existing){throw 'Contagem divergente.'}
  $completed=[DateTimeOffset]::Parse($receipt.completedAtUtc)
  $age=([DateTimeOffset]::UtcNow-$completed).TotalMinutes
  if($age -lt -1 -or $age -gt 10){throw 'Data do comprovante divergente.'}
}catch{throw 'Cadastro sem comprovante valido. Confira a etapa antes de continuar; repetir este cadastro nao duplica cursos.'}
[IO.File]::WriteAllText((Join-Path $access 'course-catalog-success.json'),($receipt|ConvertTo-Json),$utf8)
Write-Output 'UNIFEF_COURSE_CATALOG_REGISTERED_OK'
Write-Output ('Cursos incluidos: '+$receipt.created+'. Ja existentes: '+$receipt.existing+'. Total da lista: 32.')
if($receipt.inactiveExisting -gt 0){Write-Output ('Cursos existentes inativos preservados: '+$receipt.inactiveExisting+'.')}
Write-Output 'Recarregue Cursos no site. Em Perfis Instagram, cadastre cada @ verdadeiro e vincule ao curso correspondente.'
