# Executes the real PowerShell relay with fake SSH/SCP; never opens a network connection.
param([ValidateSet('diagnostic','security','recovery')][string]$Mode='diagnostic')
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$base=[IO.Path]::GetFullPath((Join-Path $root '.local')).TrimEnd('\')
$fixture=Join-Path $base ('database-relay-test-'+[guid]::NewGuid().ToString('N'))
$access=Join-Path $fixture '.local/vps-access'
$linux=Join-Path $fixture 'deployment/linux/security'
$scripts=Join-Path $fixture 'scripts'
$utf8=New-Object Text.UTF8Encoding($false)
$global:unifefDatabaseMode=$Mode
$global:unifefDatabaseAccess=$access
$entry=if($Mode -eq 'security'){'secure-linux-database.ps1'}elseif($Mode -eq 'recovery'){'recover-linux-database.ps1'}else{'diagnose-linux-database.ps1'}
try{
    New-Item -ItemType Directory -Path $access,$linux,$scripts -Force | Out-Null
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot $entry) -Destination $scripts
    $sourceFiles=@('inspect-database.py','inspect-database.sql')
    if($Mode -eq 'security'){$sourceFiles+=@('harden-database.py','database-runtime-privileges.sql')}
    if($Mode -eq 'recovery'){$sourceFiles=@('harden-database.py','recover-database.py')}
    foreach($name in $sourceFiles){
        Copy-Item -LiteralPath (Join-Path $root ('deployment/linux/security/'+$name)) -Destination $linux
    }
    [IO.File]::WriteAllText((Join-Path $access 'known_hosts'),'synthetic-host',$utf8)
    [IO.File]::WriteAllText((Join-Path $scripts 'vps-ssh-options.ps1'),@'
function Get-UniFefSshOptions {
    param([string]$HostsFile,[string]$AccessDirectory)
    return @('-o','SYNTHETIC_KEY_ONLY_POLICY=yes')
}
'@,$utf8)
    if($Mode -eq 'security'){
        [IO.File]::WriteAllText((Join-Path $access 'application-update-success.json'),(@{jarSha256=('3'*64)}|ConvertTo-Json),$utf8)
        [IO.File]::WriteAllText((Join-Path $scripts 'backup-linux-preview.ps1'),@'
$global:unifefDatabaseBackup++
if($global:unifefDatabaseCase -eq 'backup-failed'){throw 'Synthetic backup failure'}
$copy=Join-Path $global:unifefDatabaseAccess 'synthetic.ufbackup'
[IO.File]::WriteAllText($copy,'SYNTHETIC ENCRYPTED COPY')
$record=@{backupId=('2'*32);sha256=(Get-FileHash -LiteralPath $copy).Hash.ToLowerInvariant();path=$copy;serverIsolatedRestoreVerified=$true;encryptedCopyVerified=$true}
if($global:unifefDatabaseCase -eq 'backup-proof'){$record.serverIsolatedRestoreVerified='true'}
[IO.File]::WriteAllText((Join-Path $global:unifefDatabaseAccess 'last-verified-vps-backup.json'),($record|ConvertTo-Json))
$proof=@{createdAt=[DateTimeOffset]::UtcNow.ToString('o');backupId=$record.backupId;sha256=$record.sha256}
[IO.File]::WriteAllText(([IO.Path]::ChangeExtension($copy,'.json')),($proof|ConvertTo-Json))
'@,$utf8)
    }
    function global:ssh-keygen {
        $global:LASTEXITCODE=0
        if($global:unifefDatabaseCase -eq 'host'){'256 SHA256:wrong synthetic'}
        else{'256 SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4 synthetic'}
    }
    function global:scp.exe {
        $global:unifefDatabaseScp++
        if($args -notcontains 'SYNTHETIC_KEY_ONLY_POLICY=yes' -or $args[-1] -cne 'root@179.188.193.35:/root/'){throw 'SCP policy changed.'}
        $package=$args[-3];$dispatcher=$args[-2]
        $entries=@(& tar.exe -tzf $package)
        $expected=@('SHA256SUMS','inspect-database.py','inspect-database.sql')
        if($global:unifefDatabaseMode -eq 'security'){$expected+=@('harden-database.py','database-runtime-privileges.sql')}
        if($global:unifefDatabaseMode -eq 'recovery'){$expected=@('SHA256SUMS','harden-database.py','recover-database.py')}
        if($LASTEXITCODE -ne 0 -or @(Compare-Object $expected $entries).Count){throw 'Archive not bounded.'}
        $text=Get-Content -LiteralPath $dispatcher -Raw
        if($text -notmatch (Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant() -or $text -notmatch 'sha256sum --quiet -c SHA256SUMS' -or
           $text -notmatch 'test "\$expected" = "\$actual"' -or $text -match 'TOKEN|systemctl|ALTER |GRANT |REVOKE '){throw 'Dispatcher guards changed.'}
        $global:LASTEXITCODE=0
        if($global:unifefDatabaseCase -eq 'transfer'){$global:LASTEXITCODE=1}
    }
    function global:ssh.exe {
        $global:unifefDatabaseSsh++
        if($args -notcontains 'SYNTHETIC_KEY_ONLY_POLICY=yes' -or $args[-2] -cne 'root@179.188.193.35' -or
           $args[-1] -cnotmatch '^bash /root/unifef-database-(read|security|recover)-[a-f0-9]{32}\.sh$' -or $args[-1].Length -gt 100){throw 'SSH command must remain short and unquoted.'}
        $global:LASTEXITCODE=0
        if($global:unifefDatabaseCase -eq 'ssh'){$global:LASTEXITCODE=2;return}
        $report=@{schemaVersion=1;readOnly=$true;database=@{name='mkoperation_staging'}}
        if($global:unifefDatabaseMode -eq 'security'){
            $request=Get-Content -LiteralPath (Join-Path $global:unifefDatabaseAccess 'database-security-request.json') -Raw|ConvertFrom-Json
            $report.maintenanceRequest=$request.requestId;$report.installedJarSha256=$request.jarSha256
            $report.backupId=$request.backupId;$report.backupSha256=$request.backupSha256
            $report.runtimeRole='unifef_runtime';$report.otherDatabaseDenied=$true;$report.postgresqlUpdated=$true
        }
        if($global:unifefDatabaseMode -eq 'recovery'){
            $request=Get-Content -LiteralPath (Join-Path $global:unifefDatabaseAccess 'database-security-request.json') -Raw|ConvertFrom-Json
            $report.maintenanceRequest=$request.requestId;$report.installedJarSha256=$request.jarSha256
            $report.applicationRecovered=$true;$report.previousRuntimeRestored=$true
        }
        switch($global:unifefDatabaseCase){
            'wrong-db'{$report.database.name='postgres'}
            'writable'{$report.readOnly=$false}
            'string-proof'{$report.readOnly='true'}
            'wrong-request'{$report.maintenanceRequest='0'*32}
        }
        if($global:unifefDatabaseMode -eq 'recovery'){
            if($global:unifefDatabaseCase -eq 'writable'){$report.applicationRecovered=$false}
            if($global:unifefDatabaseCase -eq 'string-proof'){$report.applicationRecovered='true'}
        }
        if($global:unifefDatabaseMode -eq 'security'){'UNIFEF_DATABASE_SECURITY_REPORT_BEGIN'}
        if($global:unifefDatabaseCase -eq 'bad-json'){'invalid json'}else{$report|ConvertTo-Json -Depth 3}
        if($global:unifefDatabaseCase -ne 'no-marker'){
            if($global:unifefDatabaseMode -eq 'security'){'UNIFEF_DATABASE_SECURITY_APPLIED_OK'}elseif($global:unifefDatabaseMode -eq 'recovery'){'UNIFEF_DATABASE_SERVICE_RECOVERED_OK'}else{'UNIFEF_DATABASE_READ_DIAGNOSTIC_OK'}
        }
    }
    $checks=0
    $cases=@('valid','host','transfer','ssh','bad-json','no-marker','wrong-db','writable','string-proof')
    if($Mode -eq 'security'){$cases+=@('stale-audit','backup-failed','backup-proof','reuse','reuse-stale','reuse-unconfirmed')}
    if($Mode -eq 'recovery'){$cases=@('valid','host','transfer','ssh','bad-json','no-marker','writable','string-proof','wrong-request')}
    foreach($case in $cases){
        $global:unifefDatabaseCase=$case
        $global:unifefDatabaseScp=0;$global:unifefDatabaseSsh=0;$global:unifefDatabaseBackup=0
        $reportName=if($Mode -eq 'security'){'database-security-success.json'}elseif($Mode -eq 'recovery'){'database-service-recovery.json'}else{'database-read-report.json'}
        if($Mode -eq 'recovery'){
            $request=@{requestId=('1'*32);backupId=('2'*32);jarSha256=('3'*64);backupSha256=('4'*64)}
            [IO.File]::WriteAllText((Join-Path $access 'database-security-request.json'),($request|ConvertTo-Json),$utf8)
        }
        $reportPath=Join-Path $access $reportName
        if($Mode -eq 'security'){
            $checkedAt=if($case -eq 'stale-audit'){[DateTimeOffset]::UtcNow.AddDays(-2)}else{[DateTimeOffset]::UtcNow}
            $audit=@{installedJarSha256=('3'*64);checkedAtUtc=$checkedAt.ToString('o');readOnly=$true;database=@{name='mkoperation_staging'}}
            [IO.File]::WriteAllText((Join-Path $access 'database-read-report.json'),($audit|ConvertTo-Json -Depth 3),$utf8)
            if($case -like 'reuse*'){
                & (Join-Path $scripts 'backup-linux-preview.ps1')
                $global:unifefDatabaseBackup=0
                $saved=Get-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Raw|ConvertFrom-Json
                $prior=@{requestId=('1'*32);backupId=$saved.backupId;backupSha256=$saved.sha256}
                [IO.File]::WriteAllText((Join-Path $access 'database-security-request.json'),($prior|ConvertTo-Json),$utf8)
                $restored=@{maintenanceRequest=$prior.requestId;installedJarSha256=('3'*64);applicationRecovered=$true;previousRuntimeRestored=$true}
                if($case -eq 'reuse-unconfirmed'){$restored.applicationRecovered=$false}
                [IO.File]::WriteAllText((Join-Path $access 'database-service-recovery.json'),($restored|ConvertTo-Json),$utf8)
                if($case -eq 'reuse-stale'){
                    $proof=@{createdAt=[DateTimeOffset]::UtcNow.AddHours(-3).ToString('o');backupId=$saved.backupId;sha256=$saved.sha256}
                    [IO.File]::WriteAllText(([IO.Path]::ChangeExtension($saved.path,'.json')),($proof|ConvertTo-Json),$utf8)
                }
            }
        }
        if(Test-Path -LiteralPath $reportPath){Remove-Item -LiteralPath $reportPath}
        $failed=$false
        try{
            if($case -like 'reuse*'){& (Join-Path $scripts $entry) -UseVerifiedBackup | Out-Null}
            else{& (Join-Path $scripts $entry) | Out-Null}
        }catch{$failed=$true}
        if($case -in @('valid','reuse')){
            if($failed -or -not (Test-Path -LiteralPath $reportPath)){throw 'Valid relay failed.'}
        }elseif(-not $failed -or (Test-Path -LiteralPath $reportPath)){throw ('Invalid relay accepted: '+$case)}
        if($case -eq 'host' -and ($global:unifefDatabaseScp -or $global:unifefDatabaseSsh)){throw 'Wrong host reached transport.'}
        if($case -eq 'transfer' -and $global:unifefDatabaseSsh){throw 'SSH ran after transfer failure.'}
        if($case -in @('stale-audit','backup-failed','backup-proof') -and ($global:unifefDatabaseScp -or $global:unifefDatabaseSsh)){throw 'Transport ran without verified preparation.'}
        if($case -like 'reuse*' -and $global:unifefDatabaseBackup){throw 'Backup was repeated unexpectedly.'}
        if($case -in @('reuse-stale','reuse-unconfirmed') -and ($global:unifefDatabaseScp -or $global:unifefDatabaseSsh)){throw 'Unverified recovery reached transport.'}
        $checks++
    }
    Write-Output ('UNIFEF_DATABASE_'+$Mode.ToUpperInvariant()+'_RELAY_TESTS_OK ('+$checks+' cases)')
}finally{
    foreach($name in @('ssh-keygen','scp.exe','ssh.exe')){Remove-Item -LiteralPath ('Function:\'+$name) -ErrorAction SilentlyContinue}
    if(Test-Path -LiteralPath $fixture){
        $resolved=(Resolve-Path -LiteralPath $fixture).ProviderPath.TrimEnd('\')
        if([IO.Path]::GetDirectoryName($resolved) -ne $base -or [IO.Path]::GetFileName($resolved) -notmatch '^database-relay-test-[a-f0-9]{32}$'){throw 'Unsafe fixture cleanup.'}
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
