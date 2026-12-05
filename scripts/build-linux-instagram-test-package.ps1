param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
# Reuse the existing byte-level JAR/resources and successful test-report checks.
& (Join-Path $PSScriptRoot 'build-linux-preview-package.ps1')|Out-Host
foreach($name in @('LinuxInstagramTestConfigurationTest','LinuxInstagramCredentialImportTest')){
    $path=Join-Path $root ('target/surefire-reports/TEST-com.mkservice.mkoperation.bootstrap.'+$name+'.xml')
    [xml]$report=Get-Content -LiteralPath $path -Raw
    if([int]$report.testsuite.tests -lt 1 -or [int]$report.testsuite.errors -or [int]$report.testsuite.failures -or [int]$report.testsuite.skipped){throw 'Testes da integracao Linux nao aprovados.'}
}
$base=Join-Path $root '.local/linux-instagram-packages'
New-Item -ItemType Directory -Path $base -Force|Out-Null
$name='unifef-instagram-test-'+[DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N').Substring(0,8)
$stage=Join-Path $base $name
New-Item -ItemType Directory -Path $stage|Out-Null
Copy-Item -LiteralPath (Join-Path $root 'target/mkoperation-0.0.1-SNAPSHOT.jar') -Destination (Join-Path $stage 'mkoperation.jar')
$utf8=New-Object Text.UTF8Encoding($false)
foreach($file in @('configure-instagram-test.sh','export-preview-backup.sh','portable-package.py')){
    [IO.File]::WriteAllText((Join-Path $stage $file),(Get-Content -LiteralPath (Join-Path $root ('deployment/linux/'+$file)) -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)
}
[IO.File]::WriteAllText((Join-Path $stage 'PortableBackup.java'),(Get-Content -LiteralPath (Join-Path $PSScriptRoot 'PortableBackup.java') -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)
$files=@('mkoperation.jar','configure-instagram-test.sh','export-preview-backup.sh','portable-package.py','PortableBackup.java')
$manifest=[pscustomobject]@{profile='linux-instagram-test';allowedUsernames=@('curso.sistemas','instituicaofef');java=17;postgresql=17;createdAtUtc=[DateTime]::UtcNow.ToString('o');files=@($files|ForEach-Object{[pscustomobject]@{path=$_;sha256=(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()}})}
[IO.File]::WriteAllText((Join-Path $stage 'manifest.json'),($manifest|ConvertTo-Json -Depth 5),$utf8)
$files+='manifest.json'
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+='SHA256SUMS'
$package=$stage+'.tar.gz'
& tar.exe -czf $package -C $stage -- @files
if($LASTEXITCODE -ne 0){throw 'Kit de integracao nao criado.'}
$entries=@(& tar.exe -tzf $package)
if($LASTEXITCODE -ne 0 -or @(Compare-Object $files $entries).Count){throw 'Kit fora da lista permitida.'}
$record=[pscustomobject]@{packagePath=$package;sha256=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant();createdAtUtc=[DateTime]::UtcNow.ToString('o')}
[IO.File]::WriteAllText((Join-Path $root '.local/vps-access/linux-instagram-package.json'),($record|ConvertTo-Json),$utf8)
Write-Output ('Kit de integracao preparado: '+$package)
Write-Output 'Nenhuma credencial ou banco incluido. Nenhum envio ou alteracao na VPS executado.'
