# Synthetic end-to-end test. No real backups, passwords, databases or network calls.
param()
$ErrorActionPreference='Stop'
if($PSVersionTable.PSEdition -eq 'Core') {
    & (Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe') -NoProfile -NonInteractive -File $PSCommandPath
    if($LASTEXITCODE -ne 0){throw 'Ensaio portavel nao concluido.'};return
}
. (Join-Path $PSScriptRoot 'portable-backup-package.ps1')
. (Join-Path $PSScriptRoot 'maintenance-crypto.ps1')
$temporaryRoot=[IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$fixture=New-PortablePrivateDirectory (Join-Path $temporaryRoot ('unifef-package-test-'+[guid]::NewGuid().ToString('N')))
$savedTemp=$env:TEMP;$savedTmp=$env:TMP
$global:PortableFixturePassword=$null;$master=$null;$tests=0
function Assert-Fixture([bool]$Condition,[string]$Message){if(-not $Condition){throw $Message}}
function Read-Host {param([string]$Prompt,[switch]$AsSecureString)
    if(-not $AsSecureString){throw 'O ensaio aceita apenas entrada protegida.'}
    return $global:PortableFixturePassword.Copy()
}
function New-TestZip([string]$Path,$Entries) {
    $zip=[IO.Compression.ZipFile]::Open($Path,[IO.Compression.ZipArchiveMode]::Create)
    try {foreach($item in $Entries){$entry=$zip.CreateEntry($item.name);$stream=$entry.Open();try{$stream.Write($item.bytes,0,$item.bytes.Length)}finally{$stream.Dispose()}}}finally{$zip.Dispose()}
}
function Bytes([string]$Value){return ,([Text.UTF8Encoding]::new($false).GetBytes($Value))}
function Reject-Package([string]$Name,$Entries) {
    $zip=Join-Path $fixture ($Name+'.zip');New-TestZip $zip $Entries
    $output=Join-Path $fixture ('out-'+$Name);$rejected=$false
    try{Expand-PortableBackupPackage $zip $output|Out-Null}catch{$rejected=$true}
    Assert-Fixture ($rejected -and -not(Test-Path -LiteralPath $output)) ('Pacote invalido deixou destino parcial: '+$Name)
    $script:tests++
}
function Reject-Restore([string]$InputFile,[string]$Name) {
    $output=Join-Path $fixture ('restore-'+$Name);$rejected=$false
    try{& (Join-Path $fixture 'scripts/prepare-portable-restore.ps1') -InputPath $InputFile -OutputDirectory $output|Out-Null}catch{$rejected=$true}
    Assert-Fixture ($rejected -and -not(Test-Path -LiteralPath $output)) ('Recuperacao invalida deixou destino: '+$Name)
    Assert-Fixture (@(Get-ChildItem -LiteralPath $fixture -Directory -Filter 'unifef-restore-*').Count -eq 0) 'Temporario em claro nao foi removido.'
    $script:tests++
}
try {
    # A private temp root keeps every artifact synthetic and makes cleanup observable.
    $env:TEMP=$fixture;$env:TMP=$fixture
    $scripts=Join-Path $fixture 'scripts';New-Item -ItemType Directory -Path $scripts|Out-Null
    foreach($name in @('PortableBackup.java','portable-backup-package.ps1','maintenance-crypto.ps1','export-portable-backup.ps1','prepare-portable-restore.ps1')){Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination (Join-Path $scripts $name)}
    $prefix=[guid]::NewGuid().ToString('N')
    $master=ConvertTo-SecureString ($prefix+[char]0x00E9+[char]0x4E2D) -AsPlainText -Force
    $global:PortableFixturePassword=$master
    $backup=Join-Path $fixture '.local/maintenance/demo/backup-synthetic';New-Item -ItemType Directory -Path $backup -Force|Out-Null
    $dump=Join-Path $fixture 'synthetic.dump';$payload=New-Object byte[] 65536
    $random=[Security.Cryptography.RandomNumberGenerator]::Create();try{$random.GetBytes($payload)}finally{$random.Dispose()}
    [IO.File]::WriteAllBytes($dump,$payload)
    Protect-MaintenanceDump $dump (Join-Path $backup 'database.dump.dpapi')
    $keyBytes=New-Object byte[] 32;$random=[Security.Cryptography.RandomNumberGenerator]::Create();try{$random.GetBytes($keyBytes)}finally{$random.Dispose()}
    $key=[Convert]::ToBase64String($keyBytes);[Array]::Clear($keyBytes,0,$keyBytes.Length)
    $secureKey=ConvertTo-SecureString $key -AsPlainText -Force
    $secureKey|Export-Clixml -LiteralPath (Join-Path $backup 'mfa-key.dpapi.xml')
    @{TokenKey=$secureKey;InstagramAppId=(ConvertTo-SecureString 'synthetic-app' -AsPlainText -Force);BootstrapPassword=(ConvertTo-SecureString 'synthetic-must-not-be-exported' -AsPlainText -Force)}|Export-Clixml -LiteralPath (Join-Path $backup 'vault.dpapi.xml')
    @{databaseName='mkoperation_demo';format='CUDBK001-DPAPI';restoreVerified=$true;dumpSha256=(Get-FileHash (Join-Path $backup 'database.dump.dpapi')).Hash;mfaSha256=(Get-FileHash (Join-Path $backup 'mfa-key.dpapi.xml')).Hash;vaultSha256=(Get-FileHash (Join-Path $backup 'vault.dpapi.xml')).Hash}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $backup 'manifest.json') -Encoding UTF8
    $sealed=Join-Path $fixture 'synthetic.ufbackup'
    & (Join-Path $scripts 'export-portable-backup.ps1') -Instance demo -OutputPath $sealed -BackupDirectory $backup|Out-Null
    $output=Join-Path $fixture 'recovered'
    & (Join-Path $scripts 'prepare-portable-restore.ps1') -InputPath $sealed -OutputDirectory $output|Out-Null
    Assert-Fixture ((Get-FileHash $dump).Hash -ceq (Get-FileHash (Join-Path $output 'database.dump')).Hash) 'Dump sintetico divergiu.'
    $restored=Get-Content (Join-Path $output 'restore-secrets.json') -Raw -Encoding UTF8|ConvertFrom-Json
    Assert-Fixture ($restored.MfaEncryptionKey -ceq $key -and $restored.TokenKey -ceq $key -and -not $restored.BootstrapPassword) 'Snapshots ou exclusao da senha inicial divergiram.'
    $acl=Get-Acl $output;$sid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    Assert-Fixture ($acl.AreAccessRulesProtected -and @($acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])|Where-Object{$_.AccessControlType -eq 'Allow' -and $_.IdentityReference.Value -ne $sid}).Count -eq 0) 'Destino nao privado.'
    $tests++
    $before=(Get-FileHash (Join-Path $output 'database.dump')).Hash;$rejected=$false
    try{& (Join-Path $scripts 'prepare-portable-restore.ps1') -InputPath $sealed -OutputDirectory $output|Out-Null}catch{$rejected=$true}
    Assert-Fixture ($rejected -and (Get-FileHash (Join-Path $output 'database.dump')).Hash -ceq $before) 'Destino existente foi alterado.';$tests++
    $other=ConvertTo-SecureString ($prefix+[char]0x00E9+[char]0x6587) -AsPlainText -Force
    $global:PortableFixturePassword=$other;Reject-Restore $sealed 'unicode-password';$global:PortableFixturePassword=$master;$other.Dispose()
    $damaged=Join-Path $fixture 'damaged.ufbackup';$cipher=[IO.File]::ReadAllBytes($sealed);$cipher[$cipher.Length-1]=$cipher[$cipher.Length-1] -bxor 1;[IO.File]::WriteAllBytes($damaged,$cipher)
    Reject-Restore $damaged 'corrupt'
    $manifest=@{format='UNIFEF-PORTABLE-1';databaseName='mkoperation_demo';createdAt=[DateTime]::UtcNow.ToString('o');dumpSha256=(Get-FileHash $dump).Hash}|ConvertTo-Json
    $valid=@(@{name='database.dump';bytes=$payload},@{name='manifest.json';bytes=(Bytes $manifest)},@{name='restore-secrets.json';bytes=(Bytes '{}')})
    Reject-Package 'duplicate' @($valid[0],$valid[1],$valid[1])
    Reject-Package 'traversal' @($valid[0],$valid[1],@{name='../escape.json';bytes=(Bytes '{}')})
    Reject-Package 'wrong-hash' @(@{name='database.dump';bytes=(Bytes 'changed')},$valid[1],$valid[2])
    Reject-Package 'invalid-json' @($valid[0],$valid[1],@{name='restore-secrets.json';bytes=(Bytes '{broken')})
    Reject-Package 'unknown-field' @($valid[0],$valid[1],@{name='restore-secrets.json';bytes=(Bytes '{"Unexpected":"value"}')})
    Reject-Package 'invalid-key' @($valid[0],$valid[1],@{name='restore-secrets.json';bytes=(Bytes '{"MfaEncryptionKey":"bm90LWEta2V5"}')})
    Reject-Package 'metadata-limit' @($valid[0],$valid[1],@{name='restore-secrets.json';bytes=(Bytes (' '*131073))})
    Reject-Package 'invalid-manifest' @($valid[0],@{name='manifest.json';bytes=(Bytes '{}')},$valid[2])
    Reject-Package 'invalid-manifest-type' @($valid[0],@{name='manifest.json';bytes=(Bytes '[]')},$valid[2])
    $notZip=Join-Path $fixture 'invalid.zip';[IO.File]::WriteAllText($notZip,'authenticated but not a zip')
    $invalid=Join-Path $fixture 'invalid-package.ufbackup'
    Invoke-PortableBackupTool -Mode encrypt -InputPath $notZip -OutputPath $invalid -Password $master
    Reject-Restore $invalid 'not-a-zip'
    Assert-Fixture (@(Get-ChildItem -LiteralPath $fixture -Directory -Filter 'unifef-restore-*').Count -eq 0) 'Temporario em claro nao foi removido.'
    Write-Output ($tests.ToString()+' verificacoes portaveis aprovadas. Exportacao DPAPI/UTF-8, recuperacao privada, integridade, recusa de sobrescrita e limpeza de falhas. Somente dados sinteticos; nenhum banco ou servico iniciado.')
} finally {
    $env:TEMP=$savedTemp;$env:TMP=$savedTmp;$global:PortableFixturePassword=$null
    if($master){$master.Dispose()};$key=$null;$restored=$null
    $absolute=[IO.Path]::GetFullPath($fixture)
    if([IO.Path]::GetDirectoryName($absolute) -ine $temporaryRoot -or (Split-Path -Leaf $absolute) -notmatch '^unifef-package-test-[a-f0-9]{32}$'){throw 'Limpeza fora do temporario recusada.'}
    if(@(Get-ChildItem -LiteralPath $absolute -Recurse -Force|Where-Object{$_.Attributes -band [IO.FileAttributes]::ReparsePoint}).Count){throw 'Link no temporario recusado.'}
    Remove-Item -LiteralPath $absolute -Recurse -Force
}
exit 0
