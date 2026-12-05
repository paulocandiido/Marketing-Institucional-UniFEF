param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $root ('.local/update-relay-test-'+[guid]::NewGuid().ToString('N'))
$access=Join-Path $fixture '.local/vps-access'
$packages=Join-Path $fixture '.local/linux-updates'
New-Item -ItemType Directory -Path $access,$packages,(Join-Path $fixture 'scripts') -Force|Out-Null
$scriptPath=Join-Path $fixture 'scripts/update-linux-application.ps1'
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'update-linux-application.ps1') -Destination $scriptPath
'synthetic-host'|Set-Content -LiteralPath (Join-Path $access 'known_hosts') -Encoding ascii
$package=Join-Path $packages 'unifef-update-20261107-120000-aabbccdd.tar.gz'
[IO.File]::WriteAllBytes($package,[byte[]](0,255,1,7,8))
$validHash='1b6a156fadf96ffb60ebd30efc92fea89a907ddc2b37bde49eb75394102d57c8'
$copy=Join-Path $access 'synthetic.ufbackup'
[IO.File]::WriteAllBytes($copy,[byte[]](5,6,7))
$copyHash='3774fed6f81e6d77fb664109f8ac3e35088e89722c6c8747166afe631cfcf43a'
# Reproduce a Windows PowerShell session where this optional command is unavailable.
function Get-FileHash { throw 'Get-FileHash unavailable in this test session.' }
$id='12345678123412341234123456789abc'
function global:ssh-keygen {
    if ($args[0] -ceq '-y') {
        $global:updateEvents.Add('unlock')
        if ($global:updateScenario -eq 'locked') { $global:LASTEXITCODE=255; return }
        $global:LASTEXITCODE=0
        if ($global:updateScenario -eq 'mismatch') { 'ssh-ed25519 DIFFERENT fixture' }
        else { 'ssh-ed25519 SYNTHETIC fixture' }
        return
    }
    if($global:updateScenario -eq 'host'){'256 SHA256:wrong synthetic (ED25519)'}
    else{'256 SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4 synthetic (ED25519)'}
    $global:LASTEXITCODE=0
}
function global:scp {
    $global:updateEvents.Add('transfer')
    if($args[-1] -cne 'root@179.188.193.35:/root/'){throw 'Unexpected transfer.'}
    if(($args -join ' ') -notmatch 'StrictHostKeyChecking=yes'){throw 'Host verification missing.'}
    $bytes=[IO.File]::ReadAllBytes($args[-2]);$dispatcher=[Text.Encoding]::UTF8.GetString($bytes)
    if($bytes -contains 13 -or $bytes[0] -eq 239 -or $dispatcher -match '_TOKEN' -or -not $dispatcher.Contains('sha256sum --status -c -') -or -not $dispatcher.Contains('test "$expected" = "$actual"')){throw 'Invalid dispatcher.'}
    if($global:updateScenario -eq 'transfer'){$global:LASTEXITCODE=7}else{$global:LASTEXITCODE=0}
}
function global:ssh {
    if($args[-1] -like '*psql *'){
        $global:updateEvents.Add('profiles')
        $global:LASTEXITCODE=0
        if($global:updateScenario -eq 'denied'){$global:LASTEXITCODE=255;return}
        $firstLine=([string]($input | Select-Object -First 1) -split "\r?\n")[0]
        if($firstLine -notmatch "^\\set catalog '(.+)'$"){throw 'Catalog SQL was not provided.'}
        $entries=($Matches[1]|ConvertFrom-Json).PSObject.Properties
        $profiles=[ordered]@{}
        foreach($item in $entries){$profiles[$item.Name]='existente'}
        if($profiles.Count -ne 27){throw 'Incomplete test catalog.'}
        $existing=27
        if($global:updateScenario -eq 'partial'){$profiles['sistemas.unifef']='curso ausente';$existing--}
        @{database='mkoperation_staging';created=0;existing=$existing;profiles=$profiles}|ConvertTo-Json -Depth 3 -Compress
        return
    }
    if($args[-1] -cnotmatch '^bash /root/unifef-update-[0-9a-f]{32}\.sh$'){throw 'Unexpected command.'}
    $global:updateEvents.Add('update')
    if($global:updateScenario -eq 'update'){$global:LASTEXITCODE=8}else{$global:LASTEXITCODE=0}
}
$cases=0
foreach($case in @('valid','resume','hash','host','path','proof','copyhash','transfer','update','id')){
    $global:updateScenario=$case;$global:updateEvents=New-Object 'System.Collections.Generic.List[string]'
    $success=Join-Path $access 'application-update-success.json'
    if(Test-Path -LiteralPath $success){Remove-Item -LiteralPath $success -Force}
    $hash=$validHash;if($case -eq 'hash'){$hash='0'*64}
    $path=$package;if($case -eq 'path'){$path=Join-Path $fixture 'outside.tar.gz'}
    $packageRecord=@{packagePath=$path;sha256=$hash;previousJarSha256=('1'*64);jarSha256=('2'*64)}
    $packageRecord|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'application-update-package.json') -Encoding utf8
    $verified=$true;if($case -eq 'proof'){$verified='true'}
    $backupHash=$copyHash;if($case -eq 'copyhash'){$backupHash='0'*64}
    @{backupId=$id;path=$copy;sha256=$backupHash;serverIsolatedRestoreVerified=$verified;encryptedCopyVerified=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json') -Encoding utf8
    $resume=$case -in @('resume','id')
    if($resume){
        $requestId=$id;if($case -eq 'id'){$requestId='../outside'}
        $request=@{requestId=$requestId;backupId=$id;backupSha256=$copyHash}
        foreach($key in $packageRecord.Keys){$request[$key]=$packageRecord[$key]}
        $request|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'application-update-request.json') -Encoding utf8
    }
    $failed=$false;$message=''
    try{& $scriptPath -Resume:$resume|Out-Null}catch{$failed=$true;$message=$_.Exception.Message}
    if($case -in @('valid','resume')){
        if($failed -or ($global:updateEvents -join ',') -cne 'transfer,update' -or -not(Test-Path -LiteralPath $success)){throw ('Valid flow failed: '+$case+' '+$message)}
        $receipt=Get-Content -LiteralPath $success -Raw|ConvertFrom-Json
        if($receipt.jarSha256 -cne ('2'*64)){throw 'Wrong deployed version receipt.'}
    }else{
        if(-not $failed -or (Test-Path -LiteralPath $success)){throw ('False success: '+$case)}
        if($case -notin @('transfer','update') -and $global:updateEvents.Count){throw 'Invalid input reached transfer.'}
        if($case -eq 'transfer' -and $global:updateEvents.Contains('update')){throw 'Update ran after transfer failure.'}
    }
    $cases++
}
$registration=Join-Path $fixture 'scripts/register-linux-course-profiles.ps1'
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'register-linux-course-profiles.ps1') -Destination $registration
foreach($relative in @('src/main/resources/unifef-course-instagram.properties','deployment/linux/register-unifef-course-profiles.sql')){
    $to=Join-Path $fixture $relative
    New-Item -ItemType Directory -Path (Split-Path -Parent $to) -Force|Out-Null
    Copy-Item -LiteralPath (Join-Path $root $relative) -Destination $to
}
$testPublicKey=Join-Path $access 'fixture-key.pub'
'ssh-ed25519 SYNTHETIC public-comment' | Set-Content -Encoding ascii -LiteralPath $testPublicKey
'function Get-UniFefSshOptions {param($AccessDirectory,$HostsFile) return @("-o","StrictHostKeyChecking=yes","-i",(Join-Path $AccessDirectory "fixture-key"))}' | Set-Content -Encoding ascii -LiteralPath (Join-Path $fixture 'scripts/vps-ssh-options.ps1')
foreach($case in @('locked','mismatch','denied','partial','registered')){
    $global:updateScenario=$case
    $global:updateEvents.Clear()
    $failed=$false
    try{& $registration -UpdateApplication -CheckSshKey | Out-Null}catch{$failed=$true;$message=$_.Exception.Message}
    if($case -eq 'registered'){
        if($failed -or ($global:updateEvents -join ',') -cne 'unlock,profiles,transfer,update'){throw ('Complete registration and update failed: '+$message)}
    }elseif($case -in @('locked','mismatch')){
        if(-not $failed -or ($global:updateEvents -join ',') -cne 'unlock'){throw ('Unverified key was used: '+$case)}
    }elseif(-not $failed -or ($global:updateEvents -join ',') -cne 'unlock,profiles'){throw ('Update proceeded after '+$case)}
    $cases++
}
Write-Output ($cases.ToString()+' verificacoes de atualizacao aprovadas; SSH/SCP ficticios, nenhuma rede ou senha.')
