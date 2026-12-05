# Offline transport/receipt checks. All SSH commands are mocks inside a disposable fixture.
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixtureBase=[IO.Path]::GetFullPath((Join-Path $root '.local')).TrimEnd('\')
$fixture=Join-Path $fixtureBase ('course-catalog-relay-test-'+[guid]::NewGuid().ToString('N'))
$access=Join-Path $fixture '.local/vps-access'
$linux=Join-Path $fixture 'deployment/linux'
$scriptPath=Join-Path $fixture 'scripts/register-linux-courses.ps1'
$utf8=New-Object Text.UTF8Encoding($false)
$cases=0
try{
  New-Item -ItemType Directory -Path $access,$linux,(Split-Path -Parent $scriptPath) -Force|Out-Null
  Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'register-linux-courses.ps1') -Destination $scriptPath
  foreach($file in @('register-unifef-courses.sh','register-unifef-courses.sql')){
    $source=Join-Path $root ('deployment/linux/'+$file)
    if(Test-Path -LiteralPath $source){Copy-Item -LiteralPath $source -Destination (Join-Path $linux $file)}
    elseif($file.EndsWith('.sql')){[IO.File]::WriteAllText((Join-Path $linux $file),"SELECT 1;`n",$utf8)}
    else{throw 'Production shell missing.'}
  }
  [IO.File]::WriteAllText((Join-Path $access 'known_hosts'),"synthetic-host`n",$utf8)
  [IO.File]::WriteAllText((Join-Path $fixture 'scripts/vps-ssh-options.ps1'),@'
function Get-UniFefSshOptions {
  param([string]$HostsFile,[string]$AccessDirectory)
  $global:unifefCourseHelperCalls++
  if($HostsFile -cne (Join-Path $global:unifefCourseAccess 'known_hosts') -or $AccessDirectory -cne $global:unifefCourseAccess){throw 'Unexpected SSH policy paths.'}
  return @('-o','SYNTHETIC_KEY_ONLY_POLICY=yes')
}
'@,$utf8)
  $global:unifefCourseAccess=$access
  $global:unifefCourseJar='4'*64
  function global:ssh-keygen {
    if($args.Count -ne 4 -or $args[0] -cne '-lf' -or $args[1] -cne (Join-Path $global:unifefCourseAccess 'known_hosts') -or $args[2] -cne '-E' -or $args[3] -cne 'sha256'){throw 'Unexpected key query; private keys must not be read.'}
    if($global:unifefCourseCase -eq 'host'){'256 SHA256:different synthetic (ED25519)'}
    else{'256 SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4 synthetic (ED25519)'}
    $global:LASTEXITCODE=0
  }
  function global:scp {
    $global:unifefCourseScpCalls++
    if($args -notcontains 'SYNTHETIC_KEY_ONLY_POLICY=yes' -or $args[-1] -cne 'root@179.188.193.35:/root/'){throw 'Unexpected SCP policy or destination.'}
    $request=Get-Content -LiteralPath (Join-Path $global:unifefCourseAccess 'course-catalog-request.json') -Raw|ConvertFrom-Json
    $package=$args[-3];$dispatcher=$args[-2]
    if($package -cne $request.packagePath -or (Get-FileHash -LiteralPath $package).Hash -ine $request.sha256){throw 'Package identity diverged.'}
    $entries=@(& tar.exe -tzf $package)
    $expectedEntries=@('SHA256SUMS','register-unifef-courses.sh','register-unifef-courses.sql')
    if($LASTEXITCODE -ne 0 -or $entries.Count -ne 3 -or @($entries|Where-Object{$_ -cnotin $expectedEntries}).Count -ne 0 -or @($entries|Select-Object -Unique).Count -ne 3){throw 'Unexpected archive members.'}
    $sums=(& tar.exe -xOf $package SHA256SUMS) -join "`n"
    if($LASTEXITCODE -ne 0 -or $sums -notmatch '(?m)^[a-f0-9]{64}  register-unifef-courses\.sh$' -or $sums -notmatch '(?m)^[a-f0-9]{64}  register-unifef-courses\.sql$'){throw 'Package hashes missing.'}
    $text=Get-Content -LiteralPath $dispatcher -Raw
    if($text -notmatch [regex]::Escape($request.sha256) -or $text -notmatch [regex]::Escape($global:unifefCourseJar) -or
        $text -notmatch [regex]::Escape($request.requestId) -or $text -notmatch 'sha256sum --status -c -' -or
        $text -notmatch 'test "\$expected" = "\$actual"' -or $text -match '(?:ID|HASH|JAR)_TOKEN|reset-presentation|systemctl (?:restart|stop)|password'){throw 'Dispatcher integrity guards diverged.'}
    $global:LASTEXITCODE=0
    if($global:unifefCourseCase -eq 'transfer'){$global:LASTEXITCODE=11}
  }
  function global:ssh {
    $global:unifefCourseSshCalls++
    if($args -notcontains 'SYNTHETIC_KEY_ONLY_POLICY=yes' -or $args[-2] -cne 'root@179.188.193.35' -or $args[-1] -cnotmatch '^bash /root/unifef-courses-[a-f0-9]{32}\.sh$'){throw 'Unexpected remote command.'}
    $global:LASTEXITCODE=0
    if($global:unifefCourseCase -eq 'ssh'){$global:LASTEXITCODE=255;return}
    if($global:unifefCourseCase -eq 'malformed'){'not-json';return}
    $request=Get-Content -LiteralPath (Join-Path $global:unifefCourseAccess 'course-catalog-request.json') -Raw|ConvertFrom-Json
    $receipt=@{format='UNIFEF-COURSE-CATALOG-1';requestId=$request.requestId;catalogSha256=$request.catalogSha256;
      databaseName='mkoperation_staging';applicationUnchanged=$true;requested=32;created=32;existing=0;inactiveExisting=0;
      completedAtUtc=[DateTimeOffset]::UtcNow.ToString('o')}
    switch($global:unifefCourseCase){
      'existing'{$receipt.created=0;$receipt.existing=32}
      'partial'{$receipt.created=28;$receipt.existing=4}
      'inactive'{$receipt.created=28;$receipt.existing=4;$receipt.inactiveExisting=2}
      'format'{$receipt.format='OTHER'}
      'request'{$receipt.requestId='0'*32}
      'catalog'{$receipt.catalogSha256='0'*64}
      'database'{$receipt.databaseName='postgres'}
      'false-proof'{$receipt.applicationUnchanged=$false}
      'string-proof'{$receipt.applicationUnchanged='true'}
      'total'{$receipt.created=31}
      'negative'{$receipt.created=-1;$receipt.existing=33}
      'bool-count'{$receipt.requested=$true}
      'string-count'{$receipt.created='32'}
      'fraction-count'{$receipt.created=31.5;$receipt.existing=0.5}
      'inactive-count'{$receipt.inactiveExisting=1}
      'future'{$receipt.completedAtUtc=[DateTimeOffset]::UtcNow.AddHours(1).ToString('o')}
      'old'{$receipt.completedAtUtc=[DateTimeOffset]::UtcNow.AddHours(-1).ToString('o')}
      'date'{$receipt.completedAtUtc='invalid'}
      'missing'{$receipt.Remove('created')}
    }
    if($global:unifefCourseCase -eq 'extra-output'){'unexpected banner'}
    $receipt|ConvertTo-Json -Compress
  }
  foreach($case in @('prepare','valid','existing','partial','inactive','host','installed-hash','transfer','ssh','malformed','format','request','catalog','database','false-proof','string-proof','total','negative','bool-count','string-count','fraction-count','inactive-count','future','old','date','missing','extra-output')){
    $global:unifefCourseCase=$case
    $global:unifefCourseScpCalls=0;$global:unifefCourseSshCalls=0;$global:unifefCourseHelperCalls=0
    $receiptPath=Join-Path $access 'course-catalog-success.json'
    foreach($file in @($receiptPath,(Join-Path $access 'course-catalog-request.json'))){if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file -Force}}
    $jar=$global:unifefCourseJar;if($case -eq 'installed-hash'){$jar='../invalid'}
    [IO.File]::WriteAllText((Join-Path $access 'application-update-success.json'),(@{jarSha256=$jar}|ConvertTo-Json),$utf8)
    $failed=$false;$failure=''
    try{if($case -eq 'prepare'){$out=@(& $scriptPath -PrepareOnly)}else{$out=@(& $scriptPath)}}catch{$failed=$true;$failure=$_.Exception.Message}
    if($case -in @('valid','existing','partial','inactive')){
      if($failed -or -not(Test-Path -LiteralPath $receiptPath) -or $out -notcontains 'UNIFEF_COURSE_CATALOG_REGISTERED_OK' -or $global:unifefCourseScpCalls -ne 1 -or $global:unifefCourseSshCalls -ne 1 -or $global:unifefCourseHelperCalls -ne 1){throw ('Valid case failed: '+$case+' / '+$failure)}
      $saved=Get-Content -LiteralPath $receiptPath -Raw|ConvertFrom-Json
      if($saved.requested -ne 32 -or $saved.created+$saved.existing -ne 32){throw 'Saved receipt inconsistent.'}
    }elseif($case -eq 'prepare'){
      if($failed -or $out -notcontains 'UNIFEF_COURSE_CATALOG_PREPARED_OK' -or (Test-Path -LiteralPath $receiptPath) -or $global:unifefCourseScpCalls -or $global:unifefCourseSshCalls -or $global:unifefCourseHelperCalls){throw ('Preparation used transport or failed: '+$failure)}
    }else{
      if(-not $failed -or (Test-Path -LiteralPath $receiptPath)){throw ('False successful registration: '+$case)}
      if($case -in @('host','installed-hash') -and ($global:unifefCourseScpCalls -or $global:unifefCourseSshCalls -or $global:unifefCourseHelperCalls)){throw 'Refused preflight used transport.'}
      if($case -eq 'transfer' -and $global:unifefCourseSshCalls){throw 'SQL SSH attempted after failed transfer.'}
    }
    $cases++
  }
  Write-Output ($cases.ToString()+' verificacoes do relay de cursos aprovadas; nenhuma rede, chave privada ou banco utilizado.')
}finally{
  foreach($name in @('ssh-keygen','ssh','scp','Get-UniFefSshOptions')){Remove-Item -LiteralPath ('Function:\'+$name) -ErrorAction SilentlyContinue}
  foreach($name in @('unifefCourseAccess','unifefCourseJar','unifefCourseCase','unifefCourseScpCalls','unifefCourseSshCalls','unifefCourseHelperCalls')){Remove-Variable -Name $name -Scope Global -ErrorAction SilentlyContinue}
  if(Test-Path -LiteralPath $fixture){
    $resolved=(Resolve-Path -LiteralPath $fixture).ProviderPath.TrimEnd('\')
    if([IO.Path]::GetDirectoryName($resolved) -cne $fixtureBase -or [IO.Path]::GetFileName($resolved) -cnotmatch '^course-catalog-relay-test-[a-f0-9]{32}$'){throw 'Temporary fixture path not verified.'}
    Remove-Item -LiteralPath $resolved -Recurse -Force
  }
}
