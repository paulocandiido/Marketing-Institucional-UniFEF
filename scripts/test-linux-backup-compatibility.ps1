# Synthetic package interoperability only; no real database, backup or network.
param([string]$Python=(Join-Path $env:LOCALAPPDATA 'Python/pythoncore-3.14-64/python.exe'),[switch]$IncludeMeta)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'portable-backup-package.ps1')
$root=Split-Path -Parent $PSScriptRoot
$fixture=New-PortablePrivateDirectory (Join-Path ([IO.Path]::GetTempPath()) ('unifef-linux-compat-'+[guid]::NewGuid().ToString('N')))
$content=Join-Path $fixture 'content'
$password=ConvertTo-SecureString 'synthetic-portable-password-for-compatibility' -AsPlainText -Force
$meta=$null
try{
    $dump=Join-Path $fixture 'source.dump'
    [IO.File]::WriteAllBytes($dump,[Text.Encoding]::UTF8.GetBytes('PGDMP - synthetic payload; not a restorable database'))
    $mfa=Join-Path $fixture 'mfa.txt'
    [IO.File]::WriteAllText($mfa,[Convert]::ToBase64String([byte[]](1..32)),[Text.Encoding]::ASCII)
    $zip=Join-Path $fixture 'bundle.zip'
    $metaArgs=@()
    if($IncludeMeta){
        $meta=New-PortablePrivateDirectory (Join-Path $fixture 'meta')
        $values=@{MKOP_META_TOKEN_KEY=[Convert]::ToBase64String([byte[]](33..64));MKOP_META_INSTAGRAM_APP_ID='123456789';MKOP_META_INSTAGRAM_APP_SECRET='synthetic-app-secret';MKOP_META_GRAPH_VERSION='v99.0'}
        foreach($field in $values.Keys){
            $file=Join-Path $meta $field
            [IO.File]::WriteAllText($file,$values[$field],[Text.Encoding]::ASCII)
            $acl=Get-Acl -LiteralPath $file
            $acl.SetAccessRuleProtection($true,$true)
            (Get-Item -LiteralPath $file).SetAccessControl($acl)
        }
        $metaArgs=@('--meta-credentials',$meta)
    }
    & $Python -B (Join-Path $root 'deployment/linux/portable-package.py') pack --dump $dump --mfa-file $mfa --output $zip @metaArgs
    if($LASTEXITCODE -ne 0){throw 'Pack sintetico falhou.'}
    $cipher=Join-Path $fixture 'export.ufbackup'
    Invoke-PortableBackupTool -Mode encrypt -InputPath $zip -OutputPath $cipher -Password $password
    $roundtrip=Join-Path $fixture 'roundtrip.zip'
    Invoke-PortableBackupTool -Mode decrypt -InputPath $cipher -OutputPath $roundtrip -Password $password
    if((Get-FileHash -LiteralPath $zip).Hash -ine (Get-FileHash -LiteralPath $roundtrip).Hash){throw 'Roundtrip sintetico divergente.'}
    $result=Expand-PortableBackupPackage -ArchivePath $roundtrip -OutputDirectory $content
    if($result.databaseName -cne 'mkoperation_staging' -or (Get-FileHash -LiteralPath $dump).Hash -ine (Get-FileHash -LiteralPath (Join-Path $content 'database.dump')).Hash){throw 'Leitor Windows recusou o contrato Linux.'}
    if($IncludeMeta){
        $secrets=Get-Content -LiteralPath (Join-Path $content 'restore-secrets.json') -Raw|ConvertFrom-Json
        if(@($secrets.PSObject.Properties).Count -ne 6 -or $secrets.AllowedUsernames -cne 'curso.sistemas,instituicaofef' -or $secrets.InstagramAppSecret -cne $values.MKOP_META_INSTAGRAM_APP_SECRET){throw 'Material de recuperacao Meta divergente.'}
        $secrets=$null
    }
    $checked=Join-Path $fixture 'checked.dump'
    & $Python -B (Join-Path $root 'deployment/linux/portable-package.py') verify --zip $roundtrip --dump-output $checked
    if($LASTEXITCODE -ne 0 -or (Get-FileHash -LiteralPath $checked).Hash -ine (Get-FileHash -LiteralPath $dump).Hash){throw 'Verify sintetico falhou.'}
    Write-Output 'Compatibilidade Linux/Windows, cifra autenticada e hash de pacote sintetico aprovados. Nenhum banco foi restaurado neste teste.'
}finally{
    $password.Dispose()
    if(Test-Path -LiteralPath $content){Remove-PortableKnownFiles $content}
    if($meta){
        foreach($field in $values.Keys){Remove-Item -LiteralPath (Join-Path $meta $field) -Force}
        Remove-Item -LiteralPath $meta -Force
    }
    foreach($name in @('source.dump','mfa.txt','bundle.zip','roundtrip.zip','export.ufbackup','checked.dump')){
        $path=Join-Path $fixture $name
        if(Test-Path -LiteralPath $path){Remove-Item -LiteralPath $path -Force}
    }
    Remove-Item -LiteralPath $fixture -Force
}
