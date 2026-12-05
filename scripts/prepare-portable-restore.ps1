param([Parameter(Mandatory=$true)][string]$InputPath,[Parameter(Mandatory=$true)][string]$OutputDirectory)
$ErrorActionPreference='Stop'
if($PSVersionTable.PSEdition -eq 'Core'){
    & (Join-Path $env:SystemRoot 'System32/WindowsPowerShell/v1.0/powershell.exe') -NoProfile -File $PSCommandPath -InputPath $InputPath -OutputDirectory $OutputDirectory
    if($LASTEXITCODE -ne 0){throw 'Preparacao nao concluida.'};return
}
. (Join-Path $PSScriptRoot 'portable-backup-package.ps1')
$sourceFile=[IO.Path]::GetFullPath($InputPath)
if(-not(Test-Path -LiteralPath $sourceFile -PathType Leaf)){throw 'Arquivo de backup nao encontrado.'}
$folder=Assert-PortableDirectoryPath $OutputDirectory
if(Test-Path -LiteralPath $folder){throw 'Escolha uma pasta NOVA e privada para a recuperacao.'}
$parent=Split-Path -Parent $folder
if(-not(Test-Path -LiteralPath $parent -PathType Container)){throw 'Crie antes a pasta pai da recuperacao.'}
$stage=$null;$content=$null;$delivery=$null;$password=$null
try {
    # Unverified plaintext stays only in a private OS temporary directory.
    $stage=New-PortablePrivateDirectory (Join-Path ([IO.Path]::GetTempPath()) ('unifef-restore-'+[guid]::NewGuid().ToString('N')))
    $zip=Join-Path $stage 'bundle.zip'
    $password=Read-Host 'Senha da exportacao' -AsSecureString
    Invoke-PortableBackupTool -Mode decrypt -InputPath $sourceFile -OutputPath $zip -Password $password
    $password.Dispose();$password=$null
    $content=Join-Path $stage 'content'
    $package=Expand-PortableBackupPackage -ArchivePath $zip -OutputDirectory $content
    # Promote only a fully validated, private sibling directory, without overwrite.
    $delivery=New-PortablePrivateDirectory (Join-Path $parent ('unifef-restore-'+[guid]::NewGuid().ToString('N')))
    foreach($name in $package.files) {
        $source=Join-Path $content $name;$destination=Join-Path $delivery $name
        [IO.File]::Copy($source,$destination,$false)
        if((Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash -cne (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash){throw 'Copia de recuperacao incompleta.'}
    }
    [void](Assert-PortableDirectoryPath $parent)
    if([IO.Path]::GetDirectoryName($delivery) -ine $parent -or [IO.Path]::GetDirectoryName($folder) -ine $parent -or (Split-Path -Leaf $delivery) -notmatch '^unifef-restore-[a-f0-9]{32}$'){throw 'Promocao fora da pasta aprovada recusada.'}
    [IO.Directory]::Move($delivery,$folder);$delivery=$null
    Write-Output 'Pacote autenticado e conferido. A pasta privada de destino foi criada completa. Nenhum banco ou servico foi iniciado. Siga docs/disaster-recovery.md antes da restauracao.'
} finally {
    if($password){$password.Dispose()}
    if($delivery -and (Test-Path -LiteralPath $delivery)){Remove-PortableKnownFiles $delivery}
    if($content -and (Test-Path -LiteralPath $content)){Remove-PortableKnownFiles $content}
    if($stage -and (Test-Path -LiteralPath $stage)){Remove-PortableKnownFiles $stage}
}
