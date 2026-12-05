param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $root ('.local/security-delivery-test-'+[guid]::NewGuid().ToString('N'))
$scripts=Join-Path $fixture 'scripts'
$access=Join-Path $fixture '.local/vps-access'
New-Item -ItemType Directory -Path $scripts,$access -Force|Out-Null
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'apply-linux-security-fixes.ps1') -Destination $scripts
$stages=@{update='update-linux-application.ps1';backup='backup-linux-preview.ps1';harden='harden-linux-vps.ps1';reboot='reboot-linux-vps.ps1'}
foreach($name in $stages.Keys){
    $body='$global:securityDeliveryArguments["STAGE"]=@($args);$global:securityDeliveryEvents.Add("STAGE");if($global:securityDeliveryFailure -eq "STAGE"){throw "Synthetic stage failure"}'.Replace('STAGE',$name)
    [IO.File]::WriteAllText((Join-Path $scripts $stages[$name]),$body,[Text.UTF8Encoding]::new($false))
}
@{jarSha256=('2'*64)}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'application-update-package.json')
$cases=0
try{
    foreach($scenario in @('new','current','update','backup','harden','reboot')){
        $global:securityDeliveryEvents=New-Object 'System.Collections.Generic.List[string]'
        $global:securityDeliveryArguments=@{}
        $global:securityDeliveryFailure=$scenario
        $hash=if($scenario -eq 'current'){'2'*64}else{'1'*64}
        @{jarSha256=$hash}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'application-update-success.json')
        $failed=$false;$result=@()
        try{$result=@(& (Join-Path $scripts 'apply-linux-security-fixes.ps1'))}catch{$failed=$true}
        if($scenario -in @('new','current')){
            $expected=if($scenario -eq 'new'){'update,backup,harden,reboot'}else{'backup,harden,reboot'}
            if($failed -or ($global:securityDeliveryEvents -join ',') -cne $expected -or $result -cnotcontains 'UNIFEF_SECURITY_DELIVERY_CONFIRMED_OK'){throw ('Invalid completion: '+$scenario)}
        }else{
            if(-not $failed -or $result -ccontains 'UNIFEF_SECURITY_DELIVERY_CONFIRMED_OK'){throw ('False completion: '+$scenario)}
            $last=$global:securityDeliveryEvents[$global:securityDeliveryEvents.Count-1]
            if($last -cne $scenario){throw ('Continued after a failed stage: '+$scenario)}
        }
        $cases++
    }
    $copy=Join-Path $access 'synthetic.ufbackup'
    $id='1'*32
    foreach($scenario in @('resume','old','old-backup-failure','future','copy','evidence','identity','version','configured','complete')){
        $global:securityDeliveryEvents=New-Object 'System.Collections.Generic.List[string]'
        $global:securityDeliveryArguments=@{}
        $global:securityDeliveryFailure=if($scenario -eq 'old-backup-failure'){'backup'}else{$scenario}
        foreach($name in @('ssh-auth.json','security-success.json')){if(Test-Path -LiteralPath (Join-Path $access $name)){Remove-Item -LiteralPath (Join-Path $access $name)}}
        'synthetic ciphertext'|Set-Content -LiteralPath $copy
        $digest=(Get-FileHash -LiteralPath $copy).Hash.ToLowerInvariant()
        $hash=if($scenario -eq 'version'){'3'*64}else{'2'*64}
        @{jarSha256=$hash}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'application-update-success.json')
        @{requestId=$id;jarSha256=('2'*64);backupId=$id;backupSha256=$digest}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'security-request.json')
        @{backupId=$id;sha256=$digest;path=$copy;encryptedCopyVerified=$true;serverIsolatedRestoreVerified=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json')
        $time=[DateTimeOffset]::UtcNow.AddMinutes(-5)
        if($scenario -in @('old','old-backup-failure')){$time=$time.AddHours(-3)}
        if($scenario -eq 'future'){$time=$time.AddHours(1)}
        $verified=if($scenario -eq 'evidence'){'true'}else{$true}
        $backupId=if($scenario -eq 'identity'){'4'*32}else{$id}
        @{createdAt=$time.ToString('o');backupId=$backupId;sha256=$digest;cryptoRoundTripVerified=$verified;isolatedRestoreVerified=$true;liveDatabaseReplaced=$false}|ConvertTo-Json|Set-Content -LiteralPath ([IO.Path]::ChangeExtension($copy,'.json'))
        if($scenario -eq 'copy'){'changed ciphertext'|Set-Content -LiteralPath $copy}
        if($scenario -eq 'configured'){'{}'|Set-Content -LiteralPath (Join-Path $access 'ssh-auth.json')}
        if($scenario -eq 'complete'){'{}'|Set-Content -LiteralPath (Join-Path $access 'security-success.json')}
        $failed=$false;$result=@()
        $newKey=Join-Path $fixture 'synthetic-admin-v2'
        try{$result=@(& (Join-Path $scripts 'apply-linux-security-fixes.ps1') -Resume -KeyPath $newKey)}catch{$failed=$true}
        if($scenario -in @('resume','old')){
            $expected=if($scenario -eq 'resume'){'harden,reboot'}else{'backup,harden,reboot'}
            if($failed -or ($global:securityDeliveryEvents -join ',') -cne $expected -or $result -cnotcontains 'UNIFEF_SECURITY_DELIVERY_CONFIRMED_OK'){throw 'Valid resume repeated update/backup or did not finish.'}
            if($global:securityDeliveryArguments['harden'] -notcontains '-KeyPath' -or $global:securityDeliveryArguments['harden'] -notcontains $newKey){throw 'New key was not forwarded to hardening.'}
        }elseif($scenario -eq 'old-backup-failure'){
            if(-not $failed -or ($global:securityDeliveryEvents -join ',') -cne 'backup'){throw 'Resume continued without the required fresh backup.'}
        }elseif(-not $failed -or $global:securityDeliveryEvents.Count -ne 0){throw ('Invalid resume reached a remote stage: '+$scenario)}
        $cases++
    }
    Write-Output ('LINUX_SECURITY_DELIVERY_TESTS_OK: '+$cases)
}finally{
    Remove-Variable securityDeliveryEvents,securityDeliveryFailure,securityDeliveryArguments -Scope Global -ErrorAction SilentlyContinue
}
