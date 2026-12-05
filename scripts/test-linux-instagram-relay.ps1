# Protocol tests only: SSH, SCP and encrypted-copy creation are synthetic.
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $root ('.local/instagram-relay-test-'+[guid]::NewGuid().ToString('N'))
$access=Join-Path $fixture '.local/vps-access'
$packages=Join-Path $fixture '.local/linux-instagram-packages'
New-Item -ItemType Directory -Path $access,$packages,(Join-Path $fixture 'scripts') -Force|Out-Null
$scriptPath=Join-Path $fixture 'scripts/configure-linux-instagram-test.ps1'
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'configure-linux-instagram-test.ps1') -Destination $scriptPath
'synthetic-host'|Set-Content -LiteralPath (Join-Path $access 'known_hosts') -Encoding ascii
$package=Join-Path $packages 'unifef-instagram-test-20261107-120000-aabbccdd.tar.gz'
[IO.File]::WriteAllBytes($package,[byte[]](0,255,1,7,8))
$validHash=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant()
$id='12345678123412341234123456789abc'
$stub=@'
param([switch]$DownloadOnly)
if(-not $DownloadOnly){throw 'Only download may be invoked.'}
$global:instagramEvents.Add('copy')
if($global:instagramScenario -eq 'backup'){throw 'Synthetic backup failure.'}
$root=Split-Path -Parent $PSScriptRoot
$access=Join-Path $root '.local/vps-access'
$id=(Get-Content -LiteralPath (Join-Path $access 'backup-request.json') -Raw|ConvertFrom-Json).backupId
$path=Join-Path $access 'synthetic.ufbackup'
[IO.File]::WriteAllBytes($path,[Text.Encoding]::ASCII.GetBytes('UFCBK001synthetic-encrypted-copy'))
$hash=(Get-FileHash -LiteralPath $path).Hash.ToLowerInvariant()
$verified=$true
if($global:instagramScenario -eq 'proof'){$verified='true'}
if($global:instagramScenario -eq 'copyhash'){$hash='0'*64}
@{backupId=$id;path=$path;sha256=$hash;serverIsolatedRestoreVerified=$verified;encryptedCopyVerified=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Encoding utf8
'@
[IO.File]::WriteAllText((Join-Path $fixture 'scripts/backup-linux-preview.ps1'),$stub,(New-Object Text.UTF8Encoding($false)))
function global:ssh-keygen {
    if($global:instagramScenario -eq 'host'){'256 SHA256:wrong synthetic (ED25519)'}
    else{'256 SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4 synthetic (ED25519)'}
    $global:LASTEXITCODE=0
}
function global:scp {
    $global:instagramEvents.Add('transfer')
    if($args[-1] -cne 'root@179.188.193.35:/root/'){throw 'Unexpected transfer.'}
    $bytes=[IO.File]::ReadAllBytes($args[-2])
    $dispatcher=[Text.Encoding]::UTF8.GetString($bytes)
    if($bytes -contains 13 -or $bytes[0] -eq 239 -or -not $dispatcher.Contains('sha256sum --status -c -') -or -not $dispatcher.Contains('test "$expected" = "$actual"')){throw 'Dispatcher lost integrity or LF encoding checks.'}
    if($global:instagramScenario -eq 'transfer'){$global:LASTEXITCODE=7}else{$global:LASTEXITCODE=0}
}
function global:ssh {
    if($args[-1] -match '^bash /root/unifef-instagram-test-[0-9a-f]{32}\.sh prepare$'){$step='prepare'}
    elseif($args[-1] -match '^bash /root/unifef-instagram-test-[0-9a-f]{32}\.sh activate [0-9a-f]{64}$'){$step='activate'}
    else{throw 'Only fixed validated remote command paths are allowed.'}
    $global:instagramEvents.Add($step)
    if($step -eq $global:instagramScenario){$global:LASTEXITCODE=8}else{$global:LASTEXITCODE=0}
}
$cases=0
foreach($case in @('valid','resume','resume-download','hash','host','path','transfer','prepare','backup','proof','copyhash','activate','id')){
    $global:instagramScenario=$case
    $global:instagramEvents=New-Object 'System.Collections.Generic.List[string]'
    foreach($file in @('last-verified-vps-backup.json','linux-instagram-activation.json')){
        $path=Join-Path $access $file
        if(Test-Path -LiteralPath $path){Remove-Item -LiteralPath $path -Force}
    }
    $hash=$validHash;if($case -eq 'hash'){$hash='0'*64}
    $path=$package;if($case -eq 'path'){$path=Join-Path $fixture 'outside.tar.gz'}
    @{packagePath=$path;sha256=$hash}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'linux-instagram-package.json') -Encoding utf8
    $resume=$case -in @('resume','resume-download','id')
    if($resume){
        $requestId=$id;if($case -eq 'id'){$requestId='../outside'}
        @{requestId=$requestId}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'instagram-test-request.json') -Encoding utf8
        if($case -eq 'resume'){
            @{backupId=$id}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'backup-request.json') -Encoding utf8
            & (Join-Path $fixture 'scripts/backup-linux-preview.ps1') -DownloadOnly
            $global:instagramEvents.Clear()
        }
    }
    $failed=$false;$message=''
    try{& $scriptPath -ResumeActivation:$resume|Out-Null}catch{$failed=$true;$message=$_.Exception.Message}
    if($case -in @('valid','resume','resume-download')){
        $expected='transfer,prepare,copy,activate'
        if($case -eq 'resume'){$expected='activate'}
        if($case -eq 'resume-download'){$expected='copy,activate'}
        if($failed -or ($global:instagramEvents -join ',') -cne $expected -or -not(Test-Path -LiteralPath (Join-Path $access 'linux-instagram-activation.json'))){throw ('Valid flow failed: '+$case+' '+$message)}
    }else{
        if(-not $failed -or (Test-Path -LiteralPath (Join-Path $access 'linux-instagram-activation.json'))){throw ('False success: '+$case)}
        if($case -in @('hash','host','path','id') -and $global:instagramEvents.Count){throw 'Invalid input reached transfer.'}
        if($case -ne 'activate' -and $global:instagramEvents.Contains('activate')){throw ('Activation before verified copy: '+$case)}
    }
    $cases++
}
Write-Output ($cases.ToString()+' verificacoes de integracao aprovadas, incluindo retomada e bloqueio sem copia verificada. Nenhuma rede ou senha utilizada.')
