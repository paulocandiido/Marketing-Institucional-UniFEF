param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$fixture=Join-Path $root ('.local/ssh-options-test-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $fixture|Out-Null
$key=Join-Path $fixture 'synthetic-key'
'SYNTHETIC NO PRIVATE KEY MATERIAL'|Set-Content -LiteralPath $key -Encoding ascii
'SYNTHETIC PUBLIC FIXTURE'|Set-Content -LiteralPath ($key+'.pub') -Encoding ascii
$hosts=Join-Path $fixture 'known_hosts'
'SYNTHETIC HOST'|Set-Content -LiteralPath $hosts -Encoding ascii
. (Join-Path $PSScriptRoot 'vps-ssh-options.ps1')
$global:sshFixtureFingerprint='SHA256:'+('A'*43)
function global:ssh-keygen { '256 '+$global:sshFixtureFingerprint+' synthetic (ED25519)';$global:LASTEXITCODE=0 }
try{
    $options=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $fixture
    if($options -notcontains 'PreferredAuthentications=password' -or $options -notcontains 'StrictHostKeyChecking=yes'){throw 'Modo anterior sem chave nao preservado.'}
    $profileFile=Join-Path $fixture 'ssh-auth.json'
    $record=@{mode='key';host='179.188.193.35';user='root';keyPath=$key;publicKeyFingerprint=$global:sshFixtureFingerprint}
    $cases=1
    foreach($case in @('valid','mode','host','key','fingerprint')){
        $candidate=$record.Clone()
        switch($case){'mode'{$candidate.mode='fallback'} 'host'{$candidate.host='example.invalid'} 'key'{$candidate.keyPath=Join-Path $fixture 'missing'} 'fingerprint'{$candidate.publicKeyFingerprint='SHA256:'+('B'*43)}}
        $candidate|ConvertTo-Json|Set-Content -LiteralPath $profileFile -Encoding utf8
        $failed=$false
        try{$value=Get-UniFefSshOptions -HostsFile $hosts -AccessDirectory $fixture}catch{$failed=$true}
        if($case -eq 'valid'){
            if($failed -or $value -notcontains 'PasswordAuthentication=no' -or $value -notcontains 'PreferredAuthentications=publickey' -or $value -contains 'PreferredAuthentications=password' -or $value -notcontains $key){throw 'Autenticacao por chave nao conferida.'}
        }elseif(-not $failed){throw ('Perfil invalido teve fallback: '+$case)}
        $cases++
    }
    Write-Output ('VPS_SSH_OPTIONS_TESTS_OK: '+$cases)
}finally{Remove-Item Function:\global:ssh-keygen -ErrorAction SilentlyContinue;Remove-Variable sshFixtureFingerprint -Scope Global -ErrorAction SilentlyContinue}
