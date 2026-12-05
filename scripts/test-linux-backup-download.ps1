# Read-only transfer protocol tests with synthetic encrypted bytes and SCP mocks.
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $root ('.local/backup-download-test-'+[guid]::NewGuid().ToString('N'))
$access=Join-Path $fixture '.local/vps-access'
New-Item -ItemType Directory -Path $access,(Join-Path $fixture 'scripts') -Force|Out-Null
$scriptPath=Join-Path $fixture 'scripts/backup-linux-preview.ps1'
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'backup-linux-preview.ps1') -Destination $scriptPath
$linux=Join-Path $fixture 'deployment/linux'
New-Item -ItemType Directory -Path $linux -Force|Out-Null
foreach($name in @('portable-package.py','export-preview-backup.sh')){Copy-Item -LiteralPath (Join-Path $root ('deployment/linux/'+$name)) -Destination (Join-Path $linux $name)}
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'PortableBackup.java') -Destination (Join-Path $fixture 'scripts/PortableBackup.java')
'synthetic-host'|Set-Content -LiteralPath (Join-Path $access 'known_hosts') -Encoding ascii
$id='12345678123412341234123456789abc'
$global:unifefBackupCase='valid';$global:unifefBackupScpCalls=0
function global:ssh-keygen {
    if($global:unifefBackupCase -eq 'host'){'256 SHA256:different synthetic (ED25519)'}
    else{'256 SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4 synthetic (ED25519)'}
    $global:LASTEXITCODE=0
}
function global:ssh {
    if($global:unifefBackupCase -ne 'normal' -or $args[-1] -notmatch '^bash /root/unifef-backup-[a-f0-9]{32}\.sh$'){throw 'Unexpected remote command.'}
    $global:LASTEXITCODE=0
}
function global:scp {
    $global:unifefBackupScpCalls++
    if($args[-1] -ceq 'root@179.188.193.35:/root/'){
        $entries=@(& tar.exe -tzf $args[-3])
        if($LASTEXITCODE -ne 0 -or $entries.Count -ne 4 -or $entries -notcontains 'PortableBackup.java' -or $entries -notcontains 'portable-package.py'){throw 'Unexpected backup kit.'}
        $global:LASTEXITCODE=0;return
    }
    if($global:unifefBackupCase -eq 'transfer'){$global:LASTEXITCODE=8;return}
    $destination=$args[-1]
    $first=[string]$args[-3]
    if($first -notmatch '^root@179\.188\.193\.35:/var/backups/unifef-comunica/unifef-preview-([a-f0-9]{32})\.ufbackup$'){throw 'Unexpected download source.'}
    $backupId=$Matches[1]
    $name='unifef-preview-'+$backupId+'.ufbackup'
    $bytes=[Text.Encoding]::ASCII.GetBytes('UFCBK001synthetic-ciphertext-for-protocol-checks')
    if($global:unifefBackupCase -eq 'magic'){$bytes=[Text.Encoding]::ASCII.GetBytes('INVALID!synthetic-ciphertext-for-protocol-checks')}
    $file=Join-Path $destination $name
    [IO.File]::WriteAllBytes($file,$bytes)
    $hash=(Get-FileHash -LiteralPath $file).Hash.ToLowerInvariant()
    if($global:unifefBackupCase -eq 'hash'){$hash='0'*64}
    $size=$bytes.Length;if($global:unifefBackupCase -eq 'size'){$size++}
    $verified=$true;if($global:unifefBackupCase -eq 'false-proof'){$verified='true'}
    @{format='UNIFEF-LINUX-BACKUP-CHECK-1';backupId=$backupId;fileName=$name;databaseName='mkoperation_staging';sha256=$hash;bytes=$size;cryptoRoundTripVerified=$verified;isolatedRestoreVerified=$true;liveDatabaseReplaced=$false}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $destination ('unifef-preview-'+$backupId+'.json')) -Encoding utf8
    $global:LASTEXITCODE=0
}
$cases=0
foreach($case in @('valid','normal','hash','size','magic','false-proof','transfer','host','id')){
    $global:unifefBackupCase=$case;$global:unifefBackupScpCalls=0
    $requestId=$id;if($case -eq 'id'){$requestId='../outside'}
    @{backupId=$requestId}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'backup-request.json') -Encoding utf8
    $receipt=Join-Path $access 'last-verified-vps-backup.json'
    if(Test-Path -LiteralPath $receipt){Remove-Item -LiteralPath $receipt -Force}
    $failed=$false;$message=''
    try{if($case -eq 'normal'){& $scriptPath|Out-Null}else{& $scriptPath -DownloadOnly|Out-Null}}catch{$failed=$true;$message=$_.Exception.Message}
    if($case -in @('valid','normal')){
        $expectedCalls=1;if($case -eq 'normal'){$expectedCalls=2}
        if($failed -or -not(Test-Path -LiteralPath $receipt) -or $global:unifefBackupScpCalls -ne $expectedCalls){throw ('Valid download failed: '+$message)}
    }else{
        if(-not $failed -or (Test-Path -LiteralPath $receipt)){throw ('False successful copy: '+$case)}
        if($case -in @('host','id') -and $global:unifefBackupScpCalls){throw 'Refused request reached transfer mock.'}
    }
    $cases++
}
Write-Output ($cases.ToString()+' verificacoes de download aprovadas com copia sintetica; nenhuma rede ou senha utilizada.')
