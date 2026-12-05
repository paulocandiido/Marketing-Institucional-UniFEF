$ErrorActionPreference='Stop'
if($PSVersionTable.PSEdition -eq 'Core'){
    & (Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe') -NoProfile -File $PSCommandPath
    if($LASTEXITCODE -ne 0){throw 'Teste de criptografia falhou.'};return
}
. (Join-Path $PSScriptRoot 'maintenance-crypto.ps1')
$temporaryBase=[IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$folder=Join-Path $temporaryBase ('central-unifef-crypto-test-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $folder|Out-Null
try{
    $plain=Join-Path $folder 'synthetic.bin';$encrypted=Join-Path $folder 'encrypted.dpapi';$restored=Join-Path $folder 'restored.bin'
    $bytes=New-Object byte[] 1500000;$random=[Security.Cryptography.RandomNumberGenerator]::Create();try{$random.GetBytes($bytes)}finally{$random.Dispose()}
    [IO.File]::WriteAllBytes($plain,$bytes);Protect-MaintenanceDump $plain $encrypted;Unprotect-MaintenanceDump $encrypted $restored
    if((Get-FileHash -LiteralPath $plain -Algorithm SHA256).Hash -cne (Get-FileHash -LiteralPath $restored -Algorithm SHA256).Hash){throw 'Round trip divergente.'}
    foreach($mode in @('corrupt','truncated','header')){
        $copy=Join-Path $folder ($mode+'.dpapi');Copy-Item -LiteralPath $encrypted -Destination $copy
        $stream=[IO.File]::Open($copy,[IO.FileMode]::Open,[IO.FileAccess]::ReadWrite)
        try{
            if($mode -eq 'truncated'){$stream.SetLength($stream.Length-7)}
            else{$stream.Position=if($mode -eq 'header'){24}else{120};$value=$stream.ReadByte();$stream.Position--;$stream.WriteByte([byte]($value -bxor 1))}
        }finally{$stream.Dispose()}
        $refused=$false;try{Unprotect-MaintenanceDump $copy (Join-Path $folder ($mode+'.plain'))}catch{$refused=$true}
        if(-not $refused){throw 'Arquivo alterado foi aceito.'}
    }
    Write-Output 'Quatro verificacoes aprovadas: arquivo de varios blocos, adulteracao, truncamento e cabecalho alterado.'
}finally{
    $absolute=[IO.Path]::GetFullPath($folder)
    if(-not $absolute.StartsWith($temporaryBase+'\',[StringComparison]::OrdinalIgnoreCase) -or (Split-Path -Leaf $absolute) -notmatch '^central-unifef-crypto-test-[a-f0-9]{32}$'){throw 'Diretorio temporario divergente.'}
    foreach($file in @(Get-ChildItem -LiteralPath $absolute -File)){Remove-Item -LiteralPath $file.FullName -Force}
    Remove-Item -LiteralPath $absolute -Force
}
