# Dot-source this helper. It never prints a secret or writes an unprotected key.
function Get-LocalMfaKey([string]$InstanceRoot){
    if($env:MKOP_MFA_ENCRYPTION_KEY){return $env:MKOP_MFA_ENCRYPTION_KEY}
    $file=Join-Path $InstanceRoot 'mfa-key.xml'
    if(-not(Test-Path -LiteralPath $file)){
        $bytes=New-Object byte[] 32;$random=[Security.Cryptography.RandomNumberGenerator]::Create()
        $temporary=Join-Path $InstanceRoot ('mfa-key-'+[guid]::NewGuid().ToString('N')+'.tmp')
        try{$random.GetBytes($bytes);$protected=ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force;$protected|Export-Clixml -LiteralPath $temporary;[IO.File]::Move($temporary,$file)}
        finally{[Array]::Clear($bytes,0,$bytes.Length);$random.Dispose();if(Test-Path -LiteralPath $temporary){Remove-Item -LiteralPath $temporary}}
    }
    if((Get-Item -LiteralPath $file -Force).LinkType){throw 'Arquivo de chave MFA invalido.'}
    $secret=Import-Clixml -LiteralPath $file
    if($secret -isnot [Security.SecureString]){throw 'Chave MFA precisa de configuracao protegida.'}
    $pointer=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($secret)
    try{[Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)}finally{[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)}
}
