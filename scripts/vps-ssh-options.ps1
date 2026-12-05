# Shared authentication policy. Contains paths/fingerprints only, never a passphrase or private key value.
function Get-UniFefSshOptions {
    param([Parameter(Mandatory=$true)][string]$HostsFile,[Parameter(Mandatory=$true)][string]$AccessDirectory)
    $base=@('-o',('UserKnownHostsFile='+$HostsFile.Replace('\','/')),'-o','GlobalKnownHostsFile=none','-o','StrictHostKeyChecking=yes',
        '-o','HostKeyAlgorithms=ssh-ed25519','-o','KexAlgorithms=curve25519-sha256','-o','ConnectTimeout=10','-o','ServerAliveInterval=15','-o','ServerAliveCountMax=3')
    $authProfilePath=Join-Path $AccessDirectory 'ssh-auth.json'
    if(-not(Test-Path -LiteralPath $authProfilePath)){
        return $base+@('-o','PubkeyAuthentication=no','-o','PreferredAuthentications=password','-o','NumberOfPasswordPrompts=2')
    }
    $record=Get-Content -LiteralPath $authProfilePath -Raw|ConvertFrom-Json
    if($record.mode -cne 'key' -or $record.host -cne '179.188.193.35' -or $record.user -cne 'root' -or
            $record.publicKeyFingerprint -cnotmatch '^SHA256:[A-Za-z0-9+/]{43}$'){throw 'Perfil SSH invalido. Nao sera usada autenticacao alternativa.'}
    $key=[IO.Path]::GetFullPath([string]$record.keyPath)
    $ownerRoot=[IO.Path]::GetFullPath([Environment]::GetFolderPath('UserProfile')).TrimEnd('\')+'\'
    if(-not $key.StartsWith($ownerRoot,[StringComparison]::OrdinalIgnoreCase) -or -not(Test-Path -LiteralPath $key -PathType Leaf) -or
            ((Get-Item -LiteralPath $key -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)){throw 'Chave SSH local nao encontrada em um caminho permitido.'}
    $identity=@(& ssh-keygen -lf ($key+'.pub') -E sha256)
    if($LASTEXITCODE -ne 0 -or $identity.Count -ne 1 -or ($identity[0] -split '\s+')[1] -cne $record.publicKeyFingerprint){throw 'Chave publica divergente. Autenticacao interrompida.'}
    return $base+@('-i',$key,'-o','IdentitiesOnly=yes','-o','PubkeyAuthentication=yes','-o','PasswordAuthentication=no','-o','KbdInteractiveAuthentication=no','-o','PreferredAuthentications=publickey')
}
