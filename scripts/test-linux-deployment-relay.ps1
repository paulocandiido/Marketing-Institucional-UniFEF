# Synthetic relay checks. All SSH/SCP calls below are mocks; no network or credentials.
param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $root ('.local/deployment-relay-test-'+[guid]::NewGuid().ToString('N'))
$access=Join-Path $fixture '.local/vps-access'
$packages=Join-Path $fixture '.local/linux-packages'
New-Item -ItemType Directory -Path $access,$packages,(Join-Path $fixture 'scripts') -Force|Out-Null
$scriptPath=Join-Path $fixture 'scripts/deploy-linux-preview.ps1'
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'deploy-linux-preview.ps1') -Destination $scriptPath
'synthetic-host-key'|Set-Content -LiteralPath (Join-Path $access 'known_hosts') -Encoding ascii
$package=Join-Path $packages 'unifef-preview-20261107-120000-aabbccdd.tar.gz'
[IO.File]::WriteAllBytes($package,[byte[]](1,2,3,4,255))
$validHash=(Get-FileHash -LiteralPath $package).Hash.ToLowerInvariant()
$global:unifefRelayScenario='valid';$global:unifefRelayScpCalls=0;$global:unifefRelaySshCalls=0
function global:ssh-keygen {
    if($global:unifefRelayScenario -eq 'host'){Write-Output '256 SHA256:different synthetic (ED25519)'}
    else{Write-Output '256 SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4 synthetic (ED25519)'}
    $global:LASTEXITCODE=0
}
function global:scp {
    $global:unifefRelayScpCalls++
    if($args.Count -lt 4 -or $args[-1] -cne 'root@179.188.193.35:/root/'){throw 'Transfer arguments changed.'}
    if($global:unifefRelayScenario -eq 'scp'){$global:LASTEXITCODE=7}else{$global:LASTEXITCODE=0}
}
function global:ssh {
    $global:unifefRelaySshCalls++
    if($args[-1] -notmatch '^bash /root/unifef-preview-[0-9a-f]{16}\.sh$'){throw 'Remote command must be a fixed path, not inline shell code.'}
    if($global:unifefRelayScenario -eq 'ssh'){$global:LASTEXITCODE=8}else{$global:LASTEXITCODE=0}
}
$cases=0
foreach($case in @('valid','hash','host','scp','ssh','path')){
    $global:unifefRelayScenario=$case;$global:unifefRelayScpCalls=0;$global:unifefRelaySshCalls=0
    $hash=$validHash;if($case -eq 'hash'){$hash='0'*64}
    $path=$package;if($case -eq 'path'){$path=Join-Path $fixture 'outside.tar.gz'}
    @{packagePath=$path;sha256=$hash}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $access 'deploy-package.json') -Encoding utf8
    $failed=$false
    $failureMessage=''
    try{& $scriptPath|Out-Null}catch{$failed=$true;$failureMessage=$_.Exception.Message}
    if($case -eq 'valid'){
        if($failed -or $global:unifefRelayScpCalls -ne 1 -or $global:unifefRelaySshCalls -ne 1){throw ('Valid transfer did not complete: '+$failureMessage+' SCP='+$global:unifefRelayScpCalls+' SSH='+$global:unifefRelaySshCalls)}
        $dispatcher=Join-Path $access ('unifef-preview-'+$validHash.Substring(0,16)+'.sh')
        $bytes=[IO.File]::ReadAllBytes($dispatcher)
        if($bytes -contains 13 -or $bytes[0] -eq 239){throw 'Dispatcher must be UTF-8 without BOM and with LF lines.'}
        $text=[Text.Encoding]::UTF8.GetString($bytes)
        if(-not $text.Contains($validHash) -or -not $text.Contains('sha256sum --status -c -') -or -not $text.Contains('test "$expected" = "$actual"')){throw 'Dispatcher did not validate integrity and allowlist.'}
    }else{
        if(-not $failed){throw ('Expected refusal: '+$case)}
        if($case -in @('hash','host','path') -and ($global:unifefRelayScpCalls -or $global:unifefRelaySshCalls)){throw ('A refused package reached the network mock: '+$case)}
        if($case -eq 'scp' -and ($global:unifefRelayScpCalls -ne 1 -or $global:unifefRelaySshCalls)){throw 'Installation continued after transfer failure.'}
        if($case -eq 'ssh' -and $global:unifefRelaySshCalls -ne 1){throw 'SSH failure was not exercised.'}
    }
    $cases++
}
Write-Output ($cases.ToString()+' verificacoes aprovadas: transferencia, hash, identidade, falhas SCP/SSH e caminho permitido. Nenhuma rede utilizada.')
