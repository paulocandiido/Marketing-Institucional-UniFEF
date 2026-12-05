param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$previousRecord=Join-Path $access 'application-update-success.json'
if(Test-Path -LiteralPath $previousRecord){$oldHash=(Get-Content -LiteralPath $previousRecord -Raw|ConvertFrom-Json).jarSha256}
else{
    $initial=Get-Content -LiteralPath (Join-Path $access 'linux-instagram-package.json') -Raw|ConvertFrom-Json
    if((Get-FileHash -LiteralPath $initial.packagePath).Hash -ine $initial.sha256){throw 'Pacote inicial alterado.'}
    $manifest=(& tar.exe -xOf $initial.packagePath manifest.json)|ConvertFrom-Json
    if($LASTEXITCODE -ne 0){throw 'Manifesto inicial nao conferido.'}
    $oldHash=($manifest.files|Where-Object{$_.path -ceq 'mkoperation.jar'}).sha256
}
if($oldHash -notmatch '^[a-f0-9]{64}$'){throw 'Versao anterior nao identificada.'}
& (Join-Path $PSScriptRoot 'build-linux-preview-package.ps1')|Out-Host
$jar=Join-Path $root 'target/mkoperation-0.0.1-SNAPSHOT.jar'
$newHash=(Get-FileHash -LiteralPath $jar).Hash.ToLowerInvariant()
if($newHash -ceq $oldHash){throw 'A versao candidata ja esta instalada.'}
$directory=Join-Path $root '.local/linux-updates'
New-Item -ItemType Directory -Path $directory -Force|Out-Null
$name='unifef-update-'+[DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N').Substring(0,8)
$stage=Join-Path $directory $name
New-Item -ItemType Directory -Path $stage|Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
Copy-Item -LiteralPath $jar -Destination (Join-Path $stage 'mkoperation.jar')
Copy-Item -LiteralPath (Join-Path $root 'deployment/linux/ValidateApplicationUpdate.java') -Destination (Join-Path $stage 'ValidateApplicationUpdate.java')
[IO.File]::WriteAllText((Join-Path $stage 'update-application.sh'),(Get-Content -LiteralPath (Join-Path $root 'deployment/linux/update-application.sh') -Raw -Encoding utf8).Replace("`r`n","`n"),$utf8)
$files=@('mkoperation.jar','update-application.sh','ValidateApplicationUpdate.java')
[IO.File]::WriteAllText((Join-Path $stage 'manifest.json'),(@{previousJarSha256=$oldHash;jarSha256=$newHash;schemaChanged=$false;files=@($files|ForEach-Object{@{path=$_;sha256=(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()}})}|ConvertTo-Json -Depth 4),$utf8)
$files+='manifest.json'
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+='SHA256SUMS'
$package=$stage+'.tar.gz'
& tar.exe -czf $package -C $stage -- @files
if($LASTEXITCODE -ne 0){throw 'Falha ao criar pacote.'}
$entries=@(& tar.exe -tzf $package)
if($LASTEXITCODE -ne 0 -or @(Compare-Object $files $entries).Count){throw 'Pacote fora da lista permitida.'}
$record=@{packagePath=$package;sha256=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant();previousJarSha256=$oldHash;jarSha256=$newHash}
[IO.File]::WriteAllText((Join-Path $access 'application-update-package.json'),($record|ConvertTo-Json),$utf8)
Write-Output ('Atualizacao preparada: '+$package)
