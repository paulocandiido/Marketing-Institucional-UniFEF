param(
    [ValidateSet('demo','instagram-lab')][string]$Instance='demo',
    [Parameter(Mandatory=$true)][string]$OutputPath,
    [string]$BackupDirectory
)
$ErrorActionPreference='Stop'
if($PSVersionTable.PSEdition -eq 'Core'){
    $forward=@('-NoProfile','-File',$PSCommandPath,'-Instance',$Instance,'-OutputPath',$OutputPath)
    if($BackupDirectory){$forward+=@('-BackupDirectory',$BackupDirectory)}
    & (Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe') @forward
    if($LASTEXITCODE -ne 0){throw 'Exportacao nao concluida.'};return
}
. (Join-Path $PSScriptRoot 'portable-backup-package.ps1')
$workspace=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$base=Join-Path $workspace ('.local/maintenance/'+$Instance)
if(-not $BackupDirectory){$BackupDirectory=Get-ChildItem -LiteralPath $base -Directory -Filter 'backup-*'|Sort-Object Name -Descending|Select-Object -First 1 -ExpandProperty FullName}
if(-not $BackupDirectory){throw 'Execute primeiro run-maintenance-backup.ps1 -VerifyRestore.'}
$BackupDirectory=[IO.Path]::GetFullPath($BackupDirectory)
if(-not $BackupDirectory.StartsWith($base+'\',[StringComparison]::OrdinalIgnoreCase)){throw 'Backup fora da instancia recusado.'}
if(@(Get-Item -LiteralPath $BackupDirectory -Force|Where-Object {$_.LinkType -or $_.Target}).Count){throw 'Link recusado.'}
$manifest=Get-Content -LiteralPath (Join-Path $BackupDirectory 'manifest.json') -Raw|ConvertFrom-Json
if(-not $manifest.restoreVerified){throw 'Use um backup com restauracao conferida.'}
$source=Join-Path $BackupDirectory 'database.dump.dpapi'
if((Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash -cne $manifest.dumpSha256){throw 'Integridade do backup divergente.'}
$target=[IO.Path]::GetFullPath($OutputPath)
if(Test-Path -LiteralPath $target){throw 'O destino ja existe; escolha outro nome.'}
$staging=Join-Path ([IO.Path]::GetTempPath()) ('unifef-export-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $staging|Out-Null
$acl=Get-Acl -LiteralPath $staging;$acl.SetAccessRuleProtection($true,$false)
foreach($rule in $acl.GetAccessRules($true,$false,[Security.Principal.SecurityIdentifier])){[void]$acl.RemoveAccessRuleSpecific($rule)}
$sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
$acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($sid,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
(Get-Item -LiteralPath $staging).SetAccessControl($acl)
function Plain([Security.SecureString]$Secret){$pointer=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secret);try{[Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)}finally{[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)}}
try{
    . (Join-Path $PSScriptRoot 'maintenance-crypto.ps1')
    $bundle=Join-Path $staging 'bundle';New-Item -ItemType Directory -Path $bundle|Out-Null
    Unprotect-MaintenanceDump $source (Join-Path $bundle 'database.dump')
    $secrets=@{}
    $configuration=Join-Path $BackupDirectory 'vault.dpapi.xml'
    if(Test-Path -LiteralPath $configuration){if((Get-FileHash -LiteralPath $configuration -Algorithm SHA256).Hash -cne $manifest.vaultSha256){throw 'Integridade da configuracao divergente.'};$config=Import-Clixml -LiteralPath $configuration;foreach($name in @('TokenKey','InstagramAppId','InstagramAppSecret','GraphVersion','AllowedUsernames')){if($config.$name -is [Security.SecureString]){$secrets[$name]=Plain $config.$name}}}
    $mfa=Join-Path $BackupDirectory 'mfa-key.dpapi.xml'
    if(Test-Path -LiteralPath $mfa){if((Get-FileHash -LiteralPath $mfa -Algorithm SHA256).Hash -cne $manifest.mfaSha256){throw 'Integridade da chave MFA divergente.'};$secrets.MfaEncryptionKey=Plain (Import-Clixml -LiteralPath $mfa)}
    $secrets|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $bundle 'restore-secrets.json') -Encoding UTF8
    @{format='UNIFEF-PORTABLE-1';databaseName=$manifest.databaseName;createdAt=[DateTime]::UtcNow.ToString('o');dumpSha256=(Get-FileHash (Join-Path $bundle 'database.dump') -Algorithm SHA256).Hash}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $bundle 'manifest.json') -Encoding UTF8
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip=Join-Path $staging 'bundle.zip';[IO.Compression.ZipFile]::CreateFromDirectory($bundle,$zip)
    $password=Read-Host 'Senha NOVA da exportacao (minimo 16 caracteres; guarde fora do backup)' -AsSecureString
    $confirmation=Read-Host 'Confirme a senha da exportacao' -AsSecureString
    $plain=Plain $password;$confirmed=Plain $confirmation
    if($plain.Length -lt 16 -or $plain -cne $confirmed){throw 'Senha insuficiente ou confirmacao divergente.'}
    $plain=$null;$confirmed=$null
    Invoke-PortableBackupTool -Mode encrypt -InputPath $zip -OutputPath $target -Password $password
    Write-Output 'Arquivo portavel cifrado criado. Ainda e necessario copia-lo para um destino externo e testar a recuperacao em outra maquina.'
}finally{
    $plain=$null;$confirmed=$null;$secrets=$null
    if($password){$password.Dispose()};if($confirmation){$confirmation.Dispose()}
    # Delete only explicitly known files in this newly-created private temporary directory.
    foreach($name in @('bundle/database.dump','bundle/restore-secrets.json','bundle/manifest.json','bundle.zip')){$file=Join-Path $staging $name;if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file -Force}}
    $folder=Join-Path $staging 'bundle';if(Test-Path -LiteralPath $folder){Remove-Item -LiteralPath $folder}
    Remove-Item -LiteralPath $staging
}
