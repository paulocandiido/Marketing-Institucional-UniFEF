param(
    [ValidateSet('demo','instagram-lab')][string]$Instance='demo',
    [ValidateRange(7,3650)][int]$RetentionDays=30,
    [string]$PostgresBin='C:\Program Files\PostgreSQL\17\bin',
    [switch]$VerifyRestore
)
$ErrorActionPreference='Stop'
if($PSVersionTable.PSEdition -eq 'Core'){
    $forward=@('-NoProfile','-File',$PSCommandPath,'-Instance',$Instance,'-RetentionDays',$RetentionDays,'-PostgresBin',$PostgresBin)
    if($VerifyRestore){$forward+='-VerifyRestore'}
    & (Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe') @forward
    if($LASTEXITCODE -ne 0){throw 'Backup automatico nao concluido. Confira o estado da manutencao.'};return
}
$workspace=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot)).TrimEnd('\')
$source=Join-Path $workspace ('.local/'+$Instance)
$data=Join-Path $source 'data'
$base=Join-Path $workspace ('.local/maintenance/'+$Instance)
$sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
$staging=Join-Path ([IO.Path]::GetTempPath()) ('central-unifef-backup-'+[guid]::NewGuid().ToString('N'))
if(Test-Path -LiteralPath $staging){throw 'Diretorio temporario inesperado.'}
. (Join-Path $PSScriptRoot 'maintenance-crypto.ps1')
function Assert-WorkspacePath([string]$Path){
    $absolute=[IO.Path]::GetFullPath($Path)
    if(-not $absolute.StartsWith($workspace+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'Caminho fora do projeto recusado.'}
    $cursor=$absolute
    while($cursor -and $cursor.Length -ge $workspace.Length){
        if(Test-Path -LiteralPath $cursor){if((Get-Item -LiteralPath $cursor -Force).LinkType -or (Get-Item -LiteralPath $cursor -Force).Target){throw 'Links ou juncoes recusados.'}}
        $cursor=Split-Path -Parent $cursor
    }
    return $absolute
}
function Protect-Directory([string]$Path){
    if($Path -ne $staging){[void](Assert-WorkspacePath $Path)}
    New-Item -ItemType Directory -Path $Path -Force|Out-Null
    $acl=Get-Acl -LiteralPath $Path;$acl.SetAccessRuleProtection($true,$false)
    foreach($rule in $acl.GetAccessRules($true,$false,[Security.Principal.SecurityIdentifier])){[void]$acl.RemoveAccessRuleSpecific($rule)}
    foreach($principal in @($sid,'S-1-5-18')){
        $id=[Security.Principal.SecurityIdentifier]::new($principal)
        [void]$acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($id,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
    }
    (Get-Item -LiteralPath $Path).SetAccessControl($acl)
    $observed=Get-Acl -LiteralPath $Path
    if(-not $observed.AreAccessRulesProtected -or @($observed.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])|Where-Object{$_.AccessControlType -eq 'Allow' -and @($sid,'S-1-5-18') -notcontains $_.IdentityReference.Value}).Count){throw 'Pasta de backup nao privada.'}
}
[void](Assert-WorkspacePath $data);Protect-Directory $base
$database=if($Instance -eq 'demo'){'mkoperation_demo'}else{'mkoperation_instagram_lab'}
$username=if($Instance -eq 'demo'){'codex_demo'}else{'codex_lab'}
$statusPath=Join-Path $base 'status.json';$lastSuccess=$null
if(Test-Path -LiteralPath $statusPath){try{$previous=Get-Content -LiteralPath $statusPath -Raw|ConvertFrom-Json;if($previous.databaseName -eq $database){$lastSuccess=$previous.lastSuccess}}catch{}}
$started=$false;$restoreCreated=$false;$restoreName=$null;$backup=$null;$tableDigests=@{};$volatileTables=@()
try{
    $version=& (Join-Path $PostgresBin 'postgres.exe') --version
    if($LASTEXITCODE -ne 0 -or $version -notmatch 'PostgreSQL\) 17\.' -or (Get-Content -LiteralPath (Join-Path $data 'PG_VERSION') -Raw).Trim() -ne '17'){throw 'PostgreSQL 17 exigido.'}
    $pidPath=Join-Path $data 'postmaster.pid'
    if(Test-Path -LiteralPath $pidPath){
        $recorded=Get-Content -LiteralPath $pidPath -First 4
        if($recorded.Count -lt 4 -or $recorded[0] -notmatch '^[0-9]+$' -or [IO.Path]::GetFullPath($recorded[1]) -ne $data){throw 'Arquivo de controle divergente.'}
        $processInfo=Get-CimInstance Win32_Process -Filter ('ProcessId='+[int]$recorded[0])
        if(-not $processInfo -or $processInfo.Name -ne 'postgres.exe'){
            $otherPostmasters=@(Get-CimInstance Win32_Process -Filter "Name='postgres.exe'"|Where-Object{$_.CommandLine -and $_.CommandLine.Replace('/','\').Contains($data)})
            if($otherPostmasters.Count){throw 'Ha processo PostgreSQL para este diretorio.'}
            $client=[Net.Sockets.TcpClient]::new();$refused=$false
            try{$client.Connect('127.0.0.1',[int]$recorded[3])}catch [Net.Sockets.SocketException]{$refused=$_.Exception.SocketErrorCode -eq [Net.Sockets.SocketError]::ConnectionRefused}finally{$client.Dispose()}
            if(-not $refused){throw 'A porta anterior nao esta comprovadamente livre.'}
            [void](Assert-WorkspacePath $pidPath)
            $stale=Join-Path $base ('stale-postmaster-'+[guid]::NewGuid().ToString('N')+'.txt');[void](Assert-WorkspacePath $stale)
            Move-Item -LiteralPath $pidPath -Destination $stale
        }
    }
    if(-not(Test-Path -LiteralPath $pidPath)){
        # An offline source is opened read-only. Never launch Spring or Meta on a backup copy.
        $probe=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0);$probe.Start();$port=$probe.LocalEndpoint.Port;$probe.Stop()
        $process=Start-Process -FilePath (Join-Path $PostgresBin 'pg_ctl.exe') -WindowStyle Hidden -PassThru -ArgumentList @('start','-w','-D',('"'+$data+'"'),'-l',('"'+(Join-Path $base 'postgres-backup.log')+'"'),'-o',('"-h 127.0.0.1 -p '+$port+' -c default_transaction_read_only=on"'))
        $process.WaitForExit();if($process.ExitCode -ne 0){throw 'Banco isolado indisponivel.'};$started=$true
    }
    $lines=Get-Content -LiteralPath $pidPath -First 4;$port=[int]$lines[3]
    if($port -eq 5432 -or $port -lt 1024 -or [IO.Path]::GetFullPath($lines[1]) -ne $data){throw 'Cluster divergente.'}
    $dbArgs=@('--host=127.0.0.1',('--port='+$port),('--username='+$username),'--no-password')
    $actual=& (Join-Path $PostgresBin 'psql.exe') @dbArgs --dbname=$database -X -Atc 'SHOW data_directory'
    if($LASTEXITCODE -ne 0 -or [IO.Path]::GetFullPath($actual) -ne $data){throw 'Fonte divergente.'}
    $backup=Join-Path $base ('backup-'+[DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N'));Protect-Directory $backup
    # Plaintext exists only in a private OS temporary directory, outside OneDrive.
    Protect-Directory $staging
    $dump=Join-Path $staging 'database.dump'
    $dumpOutput=& (Join-Path $PostgresBin 'pg_dump.exe') @dbArgs --dbname=$database -Fc --file=$dump 2>&1
    if($LASTEXITCODE -ne 0 -or (Get-Item -LiteralPath $dump).Length -eq 0){throw 'Falha no dump.'}
    $verified=$false
    if($VerifyRestore){
        $restoreName='mkoperation_maintenance_verify_'+[guid]::NewGuid().ToString('N')
        # Explicitly override read-only only for the fresh disposable restore database.
        $oldOptions=$env:PGOPTIONS;$env:PGOPTIONS='-c default_transaction_read_only=off'
        try{
            $creation=& (Join-Path $PostgresBin 'createdb.exe') @dbArgs $restoreName 2>&1
            if($LASTEXITCODE -ne 0){throw 'Base de verificacao indisponivel.'};$restoreCreated=$true
            $restore=& (Join-Path $PostgresBin 'pg_restore.exe') @dbArgs --dbname=$restoreName --no-owner --no-privileges --exit-on-error $dump 2>&1
            if($LASTEXITCODE -ne 0){throw 'Restauracao nao concluida.'}
            $check=& (Join-Path $PostgresBin 'psql.exe') @dbArgs --dbname=$restoreName -X -Atc "SELECT count(*) FROM information_schema.tables WHERE table_schema='public' AND table_type='BASE TABLE'"
            if($LASTEXITCODE -ne 0 -or [int]$check -lt 1){throw 'Restauracao vazia.'}
            # Compare source and restored rows for durable public application tables.
            # Worker heartbeats change continuously and are restored from pg_dump but
            # deliberately excluded from comparison against a moving live clock.
            # During an active queue pg_dump is consistent, but the live source may change;
            # only compare digests when no scheduled/sending jobs exist.
            $pending=& (Join-Path $PostgresBin 'psql.exe') @dbArgs --dbname=$database -X -Atc "SELECT count(*) FROM publication_destinations WHERE status IN ('SCHEDULED','SENDING')"
            if($LASTEXITCODE -ne 0){throw 'Conferencia da fila indisponivel.'}
            if([int]$pending -eq 0){
                $tables=& (Join-Path $PostgresBin 'psql.exe') @dbArgs --dbname=$database -X -Atc "SELECT tablename FROM pg_tables WHERE schemaname='public' ORDER BY tablename"
                if($LASTEXITCODE -ne 0){throw 'Lista de tabelas indisponivel.'}
                foreach($table in $tables){
                    if($table -notmatch '^[a-z][a-z0-9_]*$'){throw 'Nome de tabela inesperado.'}
                    if($table -eq 'worker_heartbeats'){$volatileTables+=$table;continue}
                    $sql="SELECT count(*),md5(COALESCE(string_agg(md5(row_to_json(t)::text),'' ORDER BY md5(row_to_json(t)::text)),'')) FROM public."+$table+' t'
                    $sourceDigest=& (Join-Path $PostgresBin 'psql.exe') @dbArgs --dbname=$database -X -Atc $sql
                    if($LASTEXITCODE -ne 0){throw 'Conferencia de origem falhou.'}
                    $restoredDigest=& (Join-Path $PostgresBin 'psql.exe') @dbArgs --dbname=$restoreName -X -Atc $sql
                    if($LASTEXITCODE -ne 0 -or $sourceDigest -cne $restoredDigest){throw 'Dados mudaram ou restauracao divergiu. Backup preservado; repetir verificacao sem atividade.'}
                    $tableDigests[$table]=[string]$sourceDigest
                }
                $verified=$true
            }
        }finally{
            try{
                if($restoreCreated -and $restoreName -match '^mkoperation_maintenance_verify_[a-f0-9]{32}$'){
                    $dropped=& (Join-Path $PostgresBin 'dropdb.exe') @dbArgs --if-exists $restoreName 2>&1
                    if($LASTEXITCODE -ne 0){throw 'A copia descartavel precisa de remocao manual.'};$restoreCreated=$false
                }
            }finally{$env:PGOPTIONS=$oldOptions}
        }
    }
    $encrypted=Join-Path $backup 'database.dump.dpapi'
    Protect-MaintenanceDump $dump $encrypted
    if($VerifyRestore){
        $roundTrip=Join-Path $staging 'verified.dump';Unprotect-MaintenanceDump $encrypted $roundTrip
        if((Get-FileHash -LiteralPath $roundTrip -Algorithm SHA256).Hash -cne (Get-FileHash -LiteralPath $dump -Algorithm SHA256).Hash){throw 'Conferencia da criptografia falhou.'}
    }
    $vaultPath=Join-Path $source 'secrets.xml';$vaultHash=$null
    if(Test-Path -LiteralPath $vaultPath){
        [void](Assert-WorkspacePath $vaultPath)
        Copy-Item -LiteralPath $vaultPath -Destination (Join-Path $backup 'vault.dpapi.xml')
        $vaultHash=(Get-FileHash -LiteralPath (Join-Path $backup 'vault.dpapi.xml') -Algorithm SHA256).Hash
    }
    $mfaPath=Join-Path $source 'mfa-key.xml';$mfaHash=$null
    if(Test-Path -LiteralPath $mfaPath){[void](Assert-WorkspacePath $mfaPath);Copy-Item -LiteralPath $mfaPath -Destination (Join-Path $backup 'mfa-key.dpapi.xml');$mfaHash=(Get-FileHash -LiteralPath (Join-Path $backup 'mfa-key.dpapi.xml') -Algorithm SHA256).Hash}
    $now=[DateTime]::UtcNow.ToString('o')
    @{databaseName=$database;createdAt=$now;format='CUDBK001-DPAPI';dumpSha256=(Get-FileHash -LiteralPath $encrypted -Algorithm SHA256).Hash;vaultSha256=$vaultHash;mfaSha256=$mfaHash;restoreVerified=$verified;retentionDays=$RetentionDays;tableDigests=$tableDigests;volatileTables=$volatileTables}|ConvertTo-Json -Depth 4|Set-Content -LiteralPath (Join-Path $backup 'manifest.json') -Encoding UTF8
    # Expire only backups created by this script, keep the two newest, and validate
    # absolute workspace-contained targets before every recursive deletion.
    $existing=@(Get-ChildItem -LiteralPath $base -Directory|Where-Object{$_.Name -match '^backup-[0-9]{8}-[0-9]{6}-[a-f0-9]{32}$'}|Sort-Object Name -Descending)
    foreach($old in @($existing|Select-Object -Skip 2)){
        $target=Assert-WorkspacePath $old.FullName
        if(-not $target.StartsWith($base+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'Limpeza fora do diretorio recusada.'}
        $manifest=Join-Path $target 'manifest.json'
        if(-not(Test-Path -LiteralPath $manifest)){continue}
        $record=Get-Content -LiteralPath $manifest -Raw|ConvertFrom-Json
        if($record.databaseName -ne $database -or $record.format -ne 'CUDBK001-DPAPI' -or [DateTime]::Parse($record.createdAt).ToUniversalTime() -ge [DateTime]::UtcNow.AddDays(-$RetentionDays)){continue}
        if((Get-FileHash -LiteralPath (Join-Path $target 'database.dump.dpapi') -Algorithm SHA256).Hash -cne $record.dumpSha256){continue}
        # No recursive deletion if any nested entry is a link/junction.
        if(@(Get-ChildItem -LiteralPath $target -Force -Recurse|Where-Object{$_.LinkType -or $_.Target}).Count){throw 'Link em backup antigo recusado.'}
        Remove-Item -LiteralPath $target -Recurse -Force
    }
    @{databaseName=$database;state='OK';lastAttempt=$now;lastSuccess=$now;restoreVerified=$verified}|ConvertTo-Json|Set-Content -LiteralPath $statusPath -Encoding UTF8
    Write-Output ('Backup privado de '+$Instance+' concluido; restauracao e tabelas duraveis conferidas='+$verified+'; tabelas volateis fora da comparacao='+$volatileTables.Count+'. Nenhum aplicativo Meta foi iniciado.')
}catch{
    # Local diagnostics contain only script/OS failure information, never SQL rows,
    # dump output, decrypted secrets or connection credentials.
    ('Line '+$_.InvocationInfo.ScriptLineNumber+': '+$_.Exception.Message)|Set-Content -LiteralPath (Join-Path $base 'failure.txt') -Encoding UTF8
    @{databaseName=$database;state='FAILED';lastAttempt=[DateTime]::UtcNow.ToString('o');lastSuccess=$lastSuccess}|ConvertTo-Json|Set-Content -LiteralPath $statusPath -Encoding UTF8
    throw 'Falha na manutencao. Os dados e backups existentes foram preservados; confira ambiente, espaco e disponibilidade do PostgreSQL.'
}finally{
    if($started){$stopped=& (Join-Path $PostgresBin 'pg_ctl.exe') stop -w -D $data -m fast 2>&1;if($LASTEXITCODE -ne 0){Write-Warning 'O cluster isolado aberto para backup precisa ser encerrado.'}}
    foreach($name in @('database.dump','verified.dump')){
        $temporary=Join-Path $staging $name
        if(Test-Path -LiteralPath $temporary){Remove-Item -LiteralPath $temporary -Force}
    }
    if(Test-Path -LiteralPath $staging){Remove-Item -LiteralPath $staging -Force}
}
