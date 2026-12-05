param(
    [string]$PostgresBin='C:\Program Files\PostgreSQL\17\bin',
    [switch]$VerifyRestore
)
$ErrorActionPreference='Stop'
if([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT){throw 'Este backup usa ACL privada do Windows.'}
# Persist NTFS protection through the Windows PowerShell implementation already
# validated for this workspace; never pass secrets on the child command line.
if($PSVersionTable.PSEdition -eq 'Core'){
    $forward=@('-NoProfile','-File',$PSCommandPath,'-PostgresBin',$PostgresBin)
    if($VerifyRestore){$forward+='-VerifyRestore'}
    & (Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe') @forward
    if($LASTEXITCODE -ne 0){throw 'A verificacao do backup nao foi concluida.'}
    return
}
$labRoot=[IO.Path]::GetFullPath((Join-Path (Split-Path -Parent $PSScriptRoot) '.local/instagram-lab'))
$acl=Get-Acl -LiteralPath (Join-Path $labRoot 'secrets.xml')
$sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
if(-not $acl.AreAccessRulesProtected -or $acl.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $sid){throw 'A configuracao protegida precisa continuar privada.'}
foreach($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])){
    if($rule.AccessControlType -eq 'Allow' -and @($sid,'S-1-5-18') -notcontains $rule.IdentityReference.Value){throw 'Permissao de pasta fora do usuario atual/SYSTEM.'}
}
function Protect-LabBackupPath([string]$Path,[bool]$Directory){
    $entry=Get-Item -LiteralPath $Path -Force
    if($entry.LinkType -or $entry.LinkTarget){throw 'Backup nao pode usar links ou juncoes.'}
    $access=Get-Acl -LiteralPath $Path
    if($access.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $sid){throw 'O backup deve pertencer ao usuario atual.'}
    $access.SetAccessRuleProtection($true,$false)
    foreach($rule in $access.GetAccessRules($true,$false,[Security.Principal.SecurityIdentifier])){[void]$access.RemoveAccessRuleSpecific($rule)}
    foreach($principal in @($sid,'S-1-5-18')){
        $identity=[Security.Principal.SecurityIdentifier]::new($principal)
        if($Directory){$rule=[Security.AccessControl.FileSystemAccessRule]::new($identity,[Security.AccessControl.FileSystemRights]::FullControl,
            ([Security.AccessControl.InheritanceFlags]::ContainerInherit -bor [Security.AccessControl.InheritanceFlags]::ObjectInherit),[Security.AccessControl.PropagationFlags]::None,[Security.AccessControl.AccessControlType]::Allow)}
        else{$rule=[Security.AccessControl.FileSystemAccessRule]::new($identity,[Security.AccessControl.FileSystemRights]::FullControl,[Security.AccessControl.AccessControlType]::Allow)}
        [void]$access.AddAccessRule($rule)
    }
    if($PSVersionTable.PSEdition -eq 'Core'){
        if($Directory){[IO.FileSystemAclExtensions]::SetAccessControl([IO.DirectoryInfo]::new($Path),$access)}
        else{[IO.FileSystemAclExtensions]::SetAccessControl([IO.FileInfo]::new($Path),$access)}
    }else{(Get-Item -LiteralPath $Path).SetAccessControl($access)}
    $observed=Get-Acl -LiteralPath $Path
    if(-not $observed.AreAccessRulesProtected -or @($observed.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])|Where-Object{$_.AccessControlType -eq 'Allow' -and @($sid,'S-1-5-18') -notcontains $_.IdentityReference.Value}).Count){throw 'A ACL privada do backup nao foi aplicada.'}
}
$backupDirectory=Join-Path $labRoot 'backups'
New-Item -ItemType Directory -Path $backupDirectory -Force|Out-Null
Protect-LabBackupPath $backupDirectory $true
# Older copies remain in place; give each known backup its own private ACL.
foreach($old in @(Get-ChildItem -LiteralPath $labRoot -File|Where-Object{$_.Name -match '^(before-|backup-).+\.(dump|xml)$'})){
    Protect-LabBackupPath $old.FullName $false
}
$pidLines=Get-Content -LiteralPath (Join-Path $labRoot 'data/postmaster.pid') -First 4
$databasePort=[int]$pidLines[3]
if($databasePort -eq 5432 -or $databasePort -lt 1024 -or [IO.Path]::GetFullPath($pidLines[1]) -ne (Join-Path $labRoot 'data')){throw 'O cluster precisa ser o laboratorio separado.'}
$databaseName='mkoperation_instagram_lab'
$connectionArgs=@('--host=127.0.0.1',('--port='+$databasePort),'--username=codex_lab','--no-password')
$observed=& (Join-Path $PostgresBin 'psql.exe') @connectionArgs --dbname=$databaseName -X -Atc 'SHOW data_directory'
if($LASTEXITCODE -ne 0 -or [IO.Path]::GetFullPath($observed) -ne (Join-Path $labRoot 'data')){throw 'Banco divergente; backup recusado.'}
$tables=@('app_users','courses','instagram_accounts','instagram_connections','publications','publication_media','publication_destinations','real_publication_attempts','real_carousel_items','real_publication_receipts','audit_logs')
function Read-LabCounts([string]$Database){
    $result=@{}
    foreach($table in $tables){
        $value=& (Join-Path $PostgresBin 'psql.exe') @connectionArgs --dbname=$Database -X -Atc ("SELECT count(*),md5(COALESCE(string_agg(row_to_json(t)::text,CHR(10) ORDER BY row_to_json(t)::text),'')) FROM "+$table+' t')
        if($LASTEXITCODE -ne 0){throw 'Nao foi possivel conferir o backup.'}
        $parts=$value -split '\|'
        if($parts.Count -ne 2 -or $parts[1] -notmatch '^[0-9a-f]{32}$'){throw 'Falha na conferencia de integridade.'}
        $result[$table]=@{count=[long]$parts[0];digest=$parts[1]}
    }
    return $result
}
if($VerifyRestore){
    $pending=& (Join-Path $PostgresBin 'psql.exe') @connectionArgs --dbname=$databaseName -X -Atc "SELECT count(*) FROM publication_destinations WHERE status IN ('SCHEDULED','SENDING')"
    if($LASTEXITCODE -ne 0 -or [long]$pending -ne 0){throw 'Aguarde as filas do laboratorio terminarem antes de comparar a restauracao.'}
}
$counts=Read-LabCounts $databaseName
$backupPath=Join-Path $backupDirectory ('backup-'+[DateTime]::UtcNow.ToString('yyyyMMdd-HHmmss')+'-'+[guid]::NewGuid().ToString('N')+'.dump')
New-Item -ItemType File -Path $backupPath|Out-Null
Protect-LabBackupPath $backupPath $false
$dumpOutput=& (Join-Path $PostgresBin 'pg_dump.exe') @connectionArgs --dbname=$databaseName -Fc --file=$backupPath 2>&1
if($LASTEXITCODE -ne 0 -or (Get-Item -LiteralPath $backupPath).Length -eq 0){throw 'Falha no backup; dados existentes nao foram alterados.'}
Write-Output 'Backup local criado na pasta privada do laboratorio. Nao compartilhe o arquivo nem a chave do cofre.'
if(-not $VerifyRestore){return}
$restoreName='mkoperation_restore_test_'+[guid]::NewGuid().ToString('N')
$created=$false
try{
    $creation=& (Join-Path $PostgresBin 'createdb.exe') @connectionArgs $restoreName 2>&1
    if($LASTEXITCODE -ne 0){throw 'Nao foi possivel criar a base descartavel de restauracao.'}
    $created=$true
    $restoreOutput=& (Join-Path $PostgresBin 'pg_restore.exe') @connectionArgs --dbname=$restoreName --no-owner --no-privileges --exit-on-error $backupPath 2>&1
    if($LASTEXITCODE -ne 0){throw 'A restauracao nao foi validada. O backup original foi preservado; detalhes de dados nao serao exibidos.'}
    $restored=Read-LabCounts $restoreName
    foreach($table in $tables){if($restored[$table].count -ne $counts[$table].count -or $restored[$table].digest -cne $counts[$table].digest){throw 'Os dados restaurados nao coincidem. Nao usar este backup como validado.'}}
    Write-Output ('Restauracao validada em base descartavel: '+$tables.Count+' tabelas conferidas por contagem e digest; comprovantes reais='+$restored.real_publication_receipts.count+'. Nenhuma aplicacao Meta foi iniciada na copia.')
}finally{
    if($created){
        # Only the fresh generated copy is disposable. Never clean or drop the source database.
        if($restoreName -notmatch '^mkoperation_restore_test_[0-9a-f]{32}$' -or $restoreName -eq $databaseName){throw 'Limpeza da copia recusada.'}
        $dropOutput=& (Join-Path $PostgresBin 'dropdb.exe') @connectionArgs $restoreName 2>&1
        if($LASTEXITCODE -ne 0){Write-Output 'A copia descartavel nao foi removida. O banco do laboratorio e o backup permanecem preservados.'}
    }
}
