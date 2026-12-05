param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $root ('.local/security-relay-test-'+[guid]::NewGuid().ToString('N'))
$access=Join-Path $fixture '.local/vps-access'
$scripts=Join-Path $fixture 'scripts'
$homeFixture=Join-Path $fixture 'personal'
New-Item -ItemType Directory -Path $access,$scripts,(Join-Path $homeFixture '.ssh'),(Join-Path $fixture 'deployment/linux/security') -Force|Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
$key=Join-Path $homeFixture '.ssh/unifef-comunica-admin'
'SYNTHETIC-PRIVATE-PLACEHOLDER'|Set-Content -LiteralPath $key -Encoding ascii
('ssh-ed25519 '+('A'*68)+' synthetic')|Set-Content -LiteralPath ($key+'.pub') -Encoding ascii
'synthetic host'|Set-Content -LiteralPath (Join-Path $access 'known_hosts')
$copy=Join-Path $access 'synthetic.ufbackup';'ciphertext'|Set-Content -LiteralPath $copy
$copyHash=(Get-FileHash -LiteralPath $copy).Hash.ToLowerInvariant()
$backup=@{backupId=('2'*32);path=$copy;sha256=$copyHash;serverIsolatedRestoreVerified=$true;encryptedCopyVerified=$true}
$backup|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json')
@{jarSha256=('3'*64)}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'application-update-success.json')
$text=(Get-Content -LiteralPath (Join-Path $PSScriptRoot 'harden-linux-vps.ps1') -Raw).Replace("[Environment]::GetFolderPath('UserProfile')",("'"+$homeFixture.Replace("'","''")+"'"))
[IO.File]::WriteAllText((Join-Path $scripts 'harden-linux-vps.ps1'),$text,$utf8)
'function Get-UniFefSshOptions { param($HostsFile,$AccessDirectory) @("-o","StrictHostKeyChecking=yes") }'|Set-Content -LiteralPath (Join-Path $scripts 'vps-ssh-options.ps1')
Copy-Item -LiteralPath (Join-Path $root 'deployment/linux/Caddyfile') -Destination (Join-Path $fixture 'deployment/linux/Caddyfile')
foreach($name in @('harden-vps.sh','Caddyfile.previous')){Copy-Item -LiteralPath (Join-Path $root ('deployment/linux/security/'+$name)) -Destination (Join-Path $fixture ('deployment/linux/security/'+$name))}
function global:ssh-keygen {
    if($args -contains '-y'){
        if($global:securityRelayCase -eq 'unlock'){$global:LASTEXITCODE=255;return}
        $blob=if($global:securityRelayCase -eq 'keypair'){'B'*68}else{'A'*68}
        'ssh-ed25519 '+$blob+' synthetic';$global:LASTEXITCODE=0;return
    }
    $fp=if($args -contains (Join-Path $global:securityRelayAccess 'known_hosts')){'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4'}else{'SHA256:'+('A'*43)}
    if($global:securityRelayCase -eq 'host'){$fp='SHA256:wrong'}
    '256 '+$fp+' synthetic (ED25519)';$global:LASTEXITCODE=0
}
function global:scp {$global:securityRelayEvents.Add('transfer');$global:LASTEXITCODE=0}
function global:ssh {
    $command=$args[-1]
    $phase=if($command -ceq 'id -u'){'proof'}elseif($command -match ' apply '){'apply'}elseif($command -match ' confirm '){'confirm'}else{'authorize'}
    $global:securityRelayEvents.Add($phase)
    if($phase -in @('proof','apply','confirm') -and ($args -notcontains 'PasswordAuthentication=no' -or $args -notcontains 'PreferredAuthentications=publickey')){throw 'Password fallback in key-only phase.'}
    $global:LASTEXITCODE=if($phase -eq $global:securityRelayCase){7}else{0}
    if($phase -eq 'proof' -and $global:LASTEXITCODE -eq 0){if($global:securityRelayCase -eq 'wrong-identity'){'1000'}elseif($global:securityRelayCase -eq 'missing-identity'){}else{'0'}}
    if($phase -eq 'confirm' -and $global:LASTEXITCODE -eq 0 -and $global:securityRelayCase -ne 'missing-marker'){'UNIFEF_VPS_SECURITY_CONFIRMED_OK'}
}
$cases=0;$global:securityRelayAccess=$access
try{
    foreach($scenario in @('valid','host','backup','unlock','keypair','authorize','proof','wrong-identity','missing-identity','apply','confirm','missing-marker')){
        $global:securityRelayCase=$scenario;$global:securityRelayEvents=New-Object 'System.Collections.Generic.List[string]'
        $receipt=Join-Path $access 'security-success.json'
        if(Test-Path -LiteralPath $receipt){Remove-Item -LiteralPath $receipt}
        $backup.serverIsolatedRestoreVerified=if($scenario -eq 'backup'){'true'}else{$true}
        $backup|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json')
        $failed=$false
        try{& (Join-Path $scripts 'harden-linux-vps.ps1')|Out-Null}catch{$failed=$true}
        if($scenario -eq 'valid'){
            if($failed -or ($global:securityRelayEvents -join ',') -cne 'transfer,authorize,proof,apply,confirm' -or -not(Test-Path -LiteralPath $receipt)){throw 'Valid hardening relay did not finish.'}
            $record=Get-Content -LiteralPath $receipt -Raw|ConvertFrom-Json
            if($record.keyOnlySshConfirmed -isnot [bool] -or -not $record.keyOnlySshConfirmed){throw 'Invalid confirmation receipt.'}
        }else{
            if(-not $failed -or (Test-Path -LiteralPath $receipt)){throw ('False success: '+$scenario)}
            if($scenario -in @('host','backup','unlock','keypair') -and $global:securityRelayEvents.Count){throw 'Invalid evidence or key reached SSH.'}
            if($scenario -in @('authorize','proof','wrong-identity','missing-identity') -and $global:securityRelayEvents.Contains('apply')){throw 'Password disabled without a successful new key connection.'}
        }
        $cases++
    }
    Write-Output ('LINUX_SECURITY_RELAY_TESTS_OK: '+$cases)
}finally{
    foreach($name in @('ssh-keygen','scp','ssh')){Remove-Item ('Function:\global:'+$name) -ErrorAction SilentlyContinue}
    foreach($name in @('securityRelayAccess','securityRelayCase','securityRelayEvents')){Remove-Variable $name -Scope Global -ErrorAction SilentlyContinue}
}
