param()
$ErrorActionPreference='Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$root=Split-Path -Parent $PSScriptRoot
$jar=Join-Path $root 'target/mkoperation-0.0.1-SNAPSHOT.jar'
if(-not(Test-Path -LiteralPath $jar)){throw 'Execute primeiro a compilacao e os testes.'}
$reports=@(Get-ChildItem -LiteralPath (Join-Path $root 'target/surefire-reports') -Filter 'TEST-*.xml' -File)
if(-not $reports.Count){throw 'Relatorios de teste ausentes.'}
$tests=0
foreach($report in $reports){[xml]$xml=Get-Content -LiteralPath $report.FullName -Raw;if([int]$xml.testsuite.failures -or [int]$xml.testsuite.errors -or [int]$xml.testsuite.skipped){throw 'O pacote exige testes sem falhas, erros ou casos ignorados.'};$tests+=[int]$xml.testsuite.tests}
if($tests -lt 1){throw 'Nenhum teste foi confirmado.'}
# Reproducible Maven archives may deliberately have a 1980 timestamp. Verify the
# actual contents, compiled classes and reports rather than the archive file date.
$lastReport=($reports|Sort-Object LastWriteTimeUtc -Descending|Select-Object -First 1).LastWriteTimeUtc
$sourceRoot=[IO.Path]::GetFullPath((Join-Path $root 'src/main/java')).TrimEnd('\')+'\'
$classes=[IO.Path]::GetFullPath((Join-Path $root 'target/classes')).TrimEnd('\')+'\'
foreach($source in @(Get-ChildItem -LiteralPath $sourceRoot -File -Recurse -Filter '*.java')){
    $relative=$source.FullName.Substring($sourceRoot.Length)
    $classPath=Join-Path $classes ([IO.Path]::ChangeExtension($relative,'.class'))
    if(-not(Test-Path -LiteralPath $classPath) -or $source.LastWriteTimeUtc -gt (Get-Item -LiteralPath $classPath).LastWriteTimeUtc -or $source.LastWriteTimeUtc -gt $lastReport){throw 'Fontes mais recentes que a compilacao/testes. Execute a verificacao novamente.'}
}
$jarArchive=[IO.Compression.ZipFile]::OpenRead($jar)
try{
    foreach($compiled in @(Get-ChildItem -LiteralPath $classes -File -Recurse)){
        $relative=$compiled.FullName.Substring($classes.Length).Replace('\','/')
        $entry=$jarArchive.GetEntry('BOOT-INF/classes/'+$relative)
        if($null -eq $entry){throw 'O JAR nao contem todos os arquivos verificados.'}
        $stream=$entry.Open();$sha=[Security.Cryptography.SHA256]::Create()
        try{$digest=([BitConverter]::ToString($sha.ComputeHash($stream))).Replace('-','')}finally{$stream.Dispose();$sha.Dispose()}
        if($digest -ine (Get-FileHash -LiteralPath $compiled.FullName -Algorithm SHA256).Hash){throw 'O JAR diverge das classes/recursos compilados.'}
    }
    $resources=[IO.Path]::GetFullPath((Join-Path $root 'src/main/resources')).TrimEnd('\')+'\'
    foreach($source in @(Get-ChildItem -LiteralPath $resources -File -Recurse)){
        $compiled=Join-Path $classes $source.FullName.Substring($resources.Length)
        if(-not(Test-Path -LiteralPath $compiled) -or (Get-FileHash -LiteralPath $source.FullName -Algorithm SHA256).Hash -ine (Get-FileHash -LiteralPath $compiled -Algorithm SHA256).Hash){throw 'Recursos alterados apos a compilacao.'}
    }
}finally{$jarArchive.Dispose()}
$example=Get-Content -LiteralPath (Join-Path $root 'deployment/windows/.env.example')
foreach($name in @('MKOP_PUBLIC_ORIGIN','MKOP_DB_URL','MKOP_DB_USERNAME','MKOP_DB_PASSWORD','MKOP_MFA_ENCRYPTION_KEY')){
    if(@($example|Where-Object{$_ -match ('^'+$name+'=\s*$')}).Count -ne 1){throw 'O exemplo do pacote deve manter dominio e credenciais vazios.'}
}
$output=Join-Path $root '.local/windows-packages'
New-Item -ItemType Directory -Path $output -Force|Out-Null
$name='mkoperation-windows-'+[DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N').Substring(0,8)
$stage=Join-Path $output $name
New-Item -ItemType Directory -Path $stage|Out-Null
$mapping=@(
    @{Source='target/mkoperation-0.0.1-SNAPSHOT.jar';Target='mkoperation.jar'},
    @{Source='deployment/windows/.env.example';Target='.env.example'},
    @{Source='deployment/windows/README.md';Target='README.md'},
    @{Source='scripts/test-windows-server-environment.ps1';Target='scripts/test-windows-server-environment.ps1'},
    @{Source='scripts/prepare-portable-restore.ps1';Target='scripts/prepare-portable-restore.ps1'},
    @{Source='scripts/portable-backup-package.ps1';Target='scripts/portable-backup-package.ps1'},
    @{Source='scripts/PortableBackup.java';Target='scripts/PortableBackup.java'}
)
# Public documentation only, explicitly enumerated; never include actual rosters or backups.
foreach($path in @('docs/windows-self-hosting.md','docs/release-readiness.md','docs/delivery-status.md',
    'docs/security-and-mfa.md','docs/disaster-recovery.md','docs/monitoring.md','docs/privacy-and-retention.md',
    'docs/product-improvements.md','docs/acceptance-and-accessibility.md','docs/user-onboarding.md',
    'docs/password-recovery.md','docs/account-and-operations.md','docs/audit-activity.md',
    'docs/instagram-live-test.md','docs/instagram-connection.md','docs/video-reels.md',
    'docs/instagram-account-registry.md','docs/access-foundation.md','docs/local-completion.md',
    'docs/local-workspace.md','docs/visual-identity.md','docs/templates/README.md',
    'docs/templates/courses-and-profiles.csv','docs/templates/institutional-access.csv','docs/templates/validation-results.csv')){
    $mapping+=@{Source=$path;Target=$path}
}
foreach($file in $mapping){
    $destination=Join-Path $stage $file.Target
    New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force|Out-Null
    Copy-Item -LiteralPath (Join-Path $root $file.Source) -Destination $destination
}
# Explicit allowlist only: never package .local, database data, DPAPI or real .env files.
$manifest=[pscustomobject]@{schemaVersion=1;createdAtUtc=[DateTime]::UtcNow.ToString('o');java=17;postgresql=17;verifiedJavaTests=$tests;profile='windows-server';preparationOnly=$true;realPublishingEnabled=$false;files=@($mapping|ForEach-Object{[pscustomobject]@{path=$_.Target;sha256=(Get-FileHash -LiteralPath (Join-Path $stage $_.Target) -Algorithm SHA256).Hash.ToLowerInvariant()}})}
$manifest|ConvertTo-Json -Depth 5|Set-Content -LiteralPath (Join-Path $stage 'manifest.json') -Encoding utf8
$zip=$stage+'.zip'
[IO.Compression.ZipFile]::CreateFromDirectory($stage,$zip)
$archive=[IO.Compression.ZipFile]::OpenRead($zip)
try{
    $expected=@($mapping|ForEach-Object{$_.Target})+@('manifest.json')
    $actual=@($archive.Entries|ForEach-Object{$_.FullName.Replace('\','/')}|Where-Object{-not $_.EndsWith('/')})
    if(@(Compare-Object $expected $actual).Count){throw 'O conteudo do ZIP diverge da lista permitida.'}
    $records=@($manifest.files)+@([pscustomobject]@{path='manifest.json';sha256=(Get-FileHash -LiteralPath (Join-Path $stage 'manifest.json') -Algorithm SHA256).Hash})
    foreach($record in $records){
        $entry=$archive.GetEntry($record.path);if(-not $entry){throw 'Arquivo ausente no ZIP.'}
        $stream=$entry.Open();$sha=[Security.Cryptography.SHA256]::Create()
        try{$digest=([BitConverter]::ToString($sha.ComputeHash($stream))).Replace('-','')}finally{$stream.Dispose();$sha.Dispose()}
        if($digest -ine $record.sha256){throw 'Arquivo do ZIP diverge do manifesto.'}
    }
}finally{$archive.Dispose()}
$zipHash=(Get-FileHash -LiteralPath $zip -Algorithm SHA256).Hash.ToLowerInvariant()
($zipHash+'  '+[IO.Path]::GetFileName($zip))|Set-Content -LiteralPath ($zip+'.sha256') -Encoding ascii
Write-Output ('Pacote Windows preparado: '+$zip)
Write-Output ('SHA-256: '+$zipHash)
Write-Output ('Testes Java no manifesto: '+$tests+'. Nenhum segredo, banco, servico ou efeito externo foi incluido ou ativado.')
