param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root=Split-Path -Parent $PSScriptRoot
$jar=Join-Path $root 'target/mkoperation-0.0.1-SNAPSHOT.jar'
if(-not(Test-Path -LiteralPath $jar)){throw 'Compile e verifique a aplicacao primeiro.'}
$reports=@(Get-ChildItem -LiteralPath (Join-Path $root 'target/surefire-reports') -Filter 'TEST-*.xml' -File)
$tests=0
foreach($report in $reports){
    [xml]$xml=Get-Content -LiteralPath $report.FullName -Raw
    if([int]$xml.testsuite.failures -or [int]$xml.testsuite.errors -or [int]$xml.testsuite.skipped){throw 'Existem testes com falha, erro ou ignorados.'}
    $tests+=[int]$xml.testsuite.tests
}
if($tests -lt 1){throw 'Relatorios de teste ausentes.'}
foreach($required in @('LinuxPreviewConfigurationTest','LinuxCredentialImportTest','WindowsServerConfigurationTest')){
    if(-not @($reports|Where-Object{$_.Name -eq ('TEST-com.mkservice.mkoperation.bootstrap.'+$required+'.xml')}).Count){throw ('Teste obrigatorio ausente: '+$required)}
}
$lastReport=($reports|Sort-Object LastWriteTimeUtc -Descending|Select-Object -First 1).LastWriteTimeUtc
$sourceRoot=[IO.Path]::GetFullPath((Join-Path $root 'src/main/java')).TrimEnd('\')+'\'
$classes=[IO.Path]::GetFullPath((Join-Path $root 'target/classes')).TrimEnd('\')+'\'
foreach($source in @(Get-ChildItem -LiteralPath $sourceRoot -File -Recurse -Filter '*.java')){
    $classPath=Join-Path $classes ([IO.Path]::ChangeExtension($source.FullName.Substring($sourceRoot.Length),'.class'))
    if(-not(Test-Path -LiteralPath $classPath) -or $source.LastWriteTimeUtc -gt (Get-Item -LiteralPath $classPath).LastWriteTimeUtc -or $source.LastWriteTimeUtc -gt $lastReport){throw 'Fontes posteriores a compilacao/testes.'}
}
$archive=[IO.Compression.ZipFile]::OpenRead($jar)
try{
    foreach($compiled in @(Get-ChildItem -LiteralPath $classes -File -Recurse)){
        $entry=$archive.GetEntry('BOOT-INF/classes/'+$compiled.FullName.Substring($classes.Length).Replace('\','/'))
        if(-not $entry){throw 'JAR incompleto.'}
        $stream=$entry.Open();$sha=[Security.Cryptography.SHA256]::Create()
        try{$digest=([BitConverter]::ToString($sha.ComputeHash($stream))).Replace('-','')}finally{$stream.Dispose();$sha.Dispose()}
        if($digest -ine (Get-FileHash -LiteralPath $compiled.FullName -Algorithm SHA256).Hash){throw 'JAR diferente das classes/recursos verificados.'}
    }
    $resources=[IO.Path]::GetFullPath((Join-Path $root 'src/main/resources')).TrimEnd('\')+'\'
    foreach($source in @(Get-ChildItem -LiteralPath $resources -File -Recurse)){
        $compiled=Join-Path $classes $source.FullName.Substring($resources.Length)
        if(-not(Test-Path -LiteralPath $compiled) -or (Get-FileHash -LiteralPath $source.FullName).Hash -ine (Get-FileHash -LiteralPath $compiled).Hash){throw 'Recurso alterado depois da compilacao.'}
    }
}finally{$archive.Dispose()}
$output=Join-Path $root '.local/linux-packages'
New-Item -ItemType Directory -Path $output -Force|Out-Null
$name='unifef-preview-'+[DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N').Substring(0,8)
$stage=Join-Path $output $name
New-Item -ItemType Directory -Path $stage|Out-Null
Copy-Item -LiteralPath $jar -Destination (Join-Path $stage 'mkoperation.jar')
$utf8=New-Object Text.UTF8Encoding($false)
foreach($file in @('install-preview.sh','validate-public-dns.py','unifef-comunica.service','Caddyfile','README.md')){
    $source=Join-Path $root ('deployment/linux/'+$file)
    [IO.File]::WriteAllText((Join-Path $stage $file),(Get-Content -LiteralPath $source -Raw -Encoding UTF8).Replace("`r`n","`n"),$utf8)
}
$files=@('mkoperation.jar','install-preview.sh','validate-public-dns.py','unifef-comunica.service','Caddyfile','README.md')
$manifest=[pscustomobject]@{schemaVersion=1;profile='linux-preview';java=17;postgresql=17;verifiedJavaTests=$tests;realPublishingEnabled=$false;files=@($files|ForEach-Object{[pscustomobject]@{path=$_;sha256=(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()}})}
[IO.File]::WriteAllText((Join-Path $stage 'manifest.json'),($manifest|ConvertTo-Json -Depth 5),$utf8)
$files+=@('manifest.json')
$sums=@($files|ForEach-Object{(Get-FileHash -LiteralPath (Join-Path $stage $_)).Hash.ToLowerInvariant()+'  '+$_})
[IO.File]::WriteAllText((Join-Path $stage 'SHA256SUMS'),($sums -join "`n")+"`n",$utf8)
$files+=@('SHA256SUMS')
$package=$stage+'.tar.gz'
& tar.exe -czf $package -C $stage -- @files
if($LASTEXITCODE -ne 0){throw 'Falha ao criar arquivo de implantacao.'}
$actual=@(& tar.exe -tzf $package)
if($LASTEXITCODE -ne 0 -or @(Compare-Object $files $actual).Count){throw 'Arquivo diverge da lista de arquivos permitidos.'}
$record=[pscustomobject]@{packagePath=$package;sha256=(Get-FileHash -LiteralPath $package -Algorithm SHA256).Hash.ToLowerInvariant();javaTests=$tests}
$access=Join-Path $root '.local/vps-access'
New-Item -ItemType Directory -Path $access -Force|Out-Null
[IO.File]::WriteAllText((Join-Path $access 'deploy-package.json'),($record|ConvertTo-Json),$utf8)
Write-Output ('Pacote Linux preparado: '+$package)
Write-Output ('Testes Java: '+$tests+'. Lista de arquivos e SHA-256 conferidos. Nenhum dado ou segredo local incluido.')
