# No network: validate the destructive-operation gate and transfer protocol.
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $root ('.local/reset-relay-test-'+[guid]::NewGuid().ToString('N'))
$access=Join-Path $fixture '.local/vps-access'
New-Item -ItemType Directory -Path $access,(Join-Path $fixture 'scripts'),(Join-Path $fixture 'deployment/linux'),(Join-Path $fixture '.local/portable-exports/vps') -Force|Out-Null
New-Item -ItemType Directory -Path (Join-Path $fixture 'deployment/linux/security') -Force|Out-Null
Copy-Item -LiteralPath (Join-Path $root 'deployment/linux/security/database-runtime-privileges.sql') -Destination (Join-Path $fixture 'deployment/linux/security/database-runtime-privileges.sql')
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'reset-linux-presentation.ps1') -Destination (Join-Path $fixture 'scripts/reset-linux-presentation.ps1')
foreach($file in @('reset-presentation-database.sh','verify-presentation-database.sql','swap-presentation-database.sql')){Copy-Item -LiteralPath (Join-Path $root ('deployment/linux/'+$file)) -Destination (Join-Path $fixture ('deployment/linux/'+$file))}
$cipher=Join-Path $fixture '.local/portable-exports/vps/synthetic.ufbackup'
[IO.File]::WriteAllText($cipher,'UFCBK001synthetic-protocol-test')
$hash=(Get-FileHash -LiteralPath $cipher).Hash.ToLowerInvariant()
$id='1'*32;$jar='2'*64
'synthetic-host'|Set-Content -LiteralPath (Join-Path $access 'known_hosts')
$fakeUpdate=@'
$global:resetTrace+='update'
@{jarSha256=('2'*64)}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path (Split-Path -Parent $PSScriptRoot) '.local/vps-access/application-update-success.json')
'@
$fakeBackup=@'
$global:resetTrace+='backup'
'@
[IO.File]::WriteAllText((Join-Path $fixture 'scripts/update-linux-application.ps1'),$fakeUpdate)
[IO.File]::WriteAllText((Join-Path $fixture 'scripts/backup-linux-preview.ps1'),$fakeBackup)
function global:ssh-keygen {
  if($global:resetCase -eq 'host'){'256 SHA256:different synthetic (ED25519)'}else{'256 SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4 synthetic (ED25519)'}
  $global:LASTEXITCODE=0
}
function global:scp {
  $global:resetTrace+='scp'
  if($args[-1] -cne 'root@179.188.193.35:/root/'){throw 'Unexpected remote host.'}
  $names=@(& tar.exe -tzf $args[-3])
  if($LASTEXITCODE -ne 0 -or $names.Count -ne 5 -or $names -notcontains 'swap-presentation-database.sql' -or $names -notcontains 'database-runtime-privileges.sql'){throw 'Unexpected reset kit.'}
  $global:LASTEXITCODE=0;if($global:resetCase -eq 'transfer'){$global:LASTEXITCODE=9}
}
function global:ssh {
  $global:resetTrace+='ssh'
  if($args[-1] -cnotmatch '^bash /root/unifef-reset-[a-f0-9]{32}\.sh$'){throw 'Unexpected remote action.'}
  $global:LASTEXITCODE=0;if($global:resetCase -eq 'remote'){$global:LASTEXITCODE=1}
}
$checks=0
try{
  foreach($case in @('valid','normal','retry','retry-completed','modes','host','id','hash','stale','server-stale','future','unverified','wrong-jar','transfer','remote')){
    $global:resetCase=$case;$global:resetTrace=@()
    $copyTime=[DateTime]::UtcNow.ToString('o');if($case -eq 'stale'){$copyTime=[DateTime]::UtcNow.AddHours(-2).ToString('o')}
    if($case -eq 'future'){$copyTime=[DateTime]::UtcNow.AddHours(1).ToString('o')}
    $requestId=$id;if($case -eq 'id'){$requestId='../other'}
    $record=@{requestId=$requestId;backupId=$id;backupSha256=$hash;jarSha256=$jar;backupPath=$cipher;backupCopiedAtUtc=$copyTime}
    if($case -eq 'hash'){$record.backupSha256='3'*64}
    $record|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'presentation-reset-request.json')
    $proof=@{backupId=$id;sha256=$hash;path=$cipher;copiedAtUtc=$copyTime;encryptedCopyVerified=$true;serverIsolatedRestoreVerified=$true}
    if($case -eq 'unverified'){$proof.serverIsolatedRestoreVerified='true'}
    $proof|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'last-verified-vps-backup.json')
    $serverCreated=$copyTime;if($case -eq 'server-stale'){$serverCreated=[DateTime]::UtcNow.AddHours(-2).ToString('o')}
    @{backupId=$id;sha256=$hash;databaseName='mkoperation_staging';createdAt=$serverCreated;cryptoRoundTripVerified=$true;isolatedRestoreVerified=$true}|ConvertTo-Json|Set-Content -LiteralPath ([IO.Path]::ChangeExtension($cipher,'.json'))
    $installed=$jar;if($case -eq 'wrong-jar'){$installed='4'*64}
    if($case -eq 'normal'){
      $installed='3'*64
      @{jarSha256=$jar;packageVerified=$true}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'presentation-front-check.json')
      @{jarSha256=$jar;previousJarSha256=$installed}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'application-update-package.json')
    }
    @{jarSha256=$installed}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'application-update-success.json')
    $receipt=Join-Path $access 'presentation-reset-success.json'
    if(Test-Path -LiteralPath $receipt){Remove-Item -LiteralPath $receipt}
    if($case -eq 'retry-completed'){@{requestId=$id;serverResetConfirmed=$true}|ConvertTo-Json|Set-Content -LiteralPath $receipt}
    $failed=$false;$failureMessage=''
    try{& (Join-Path $fixture 'scripts/reset-linux-presentation.ps1') -Resume:($case -notin @('normal','retry','retry-completed')) -Retry:($case -in @('retry','retry-completed','modes')) *> $null}catch{$failed=$true;$failureMessage=$_.Exception.Message}
    if($case -in @('valid','normal','retry')){
      $expectedTrace=if($case -eq 'normal'){'update,backup,scp,ssh'}else{'scp,ssh'}
      if($failed -or -not(Test-Path -LiteralPath $receipt) -or ($global:resetTrace -join ',') -cne $expectedTrace){throw ('Valid synthetic reset protocol refused: '+$failureMessage+' Trace: '+($global:resetTrace -join ','))}
      if($case -eq 'retry'){
        $retried=Get-Content -LiteralPath (Join-Path $access 'presentation-reset-request.json') -Raw|ConvertFrom-Json
        if($retried.requestId -ceq $id -or $retried.previousRequestId -cne $id -or -not(Test-Path -LiteralPath (Join-Path $access ('presentation-reset-request-'+$id+'.json')))){throw 'Retry lost the failed request identity.'}
      }
    }else{
      if(-not $failed -or ($case -ne 'retry-completed' -and (Test-Path -LiteralPath $receipt))){throw ('Refusal missing: '+$case)}
      if($case -notin @('transfer','remote') -and $global:resetTrace.Count){throw ('Network attempted before validation: '+$case)}
      if($case -eq 'transfer' -and ($global:resetTrace -join ',') -cne 'scp'){throw 'Reset attempted after transfer failure.'}
    }
    $checks++
  }
  Write-Output ($checks.ToString()+' verificacoes do relay aprovadas: identidade SSH, backup recente/restaurado/copiado, versao e falhas de transferencia. Nenhuma rede ou VPS usada.')
}finally{
  foreach($functionName in @('ssh-keygen','scp','ssh')){Remove-Item -LiteralPath ('Function:\global:'+$functionName) -ErrorAction SilentlyContinue}
  $resolved=(Resolve-Path -LiteralPath $fixture).ProviderPath.TrimEnd('\')
  $allowed=[IO.Path]::GetFullPath((Join-Path $root '.local'))
  if([IO.Path]::GetDirectoryName($resolved) -cne $allowed -or [IO.Path]::GetFileName($resolved) -notmatch '^reset-relay-test-[a-f0-9]{32}$'){throw 'Temporary fixture path not verified.'}
  Remove-Item -LiteralPath $resolved -Recurse -Force
}
