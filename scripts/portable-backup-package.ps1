# Shared by the portable export/restore scripts. No service or database operations.
Add-Type -AssemblyName System.IO.Compression.FileSystem

function Assert-PortableDirectoryPath([string]$Path) {
    $absolute=[IO.Path]::GetFullPath($Path).TrimEnd('\')
    $cursor=$absolute
    while($cursor) {
        if(Test-Path -LiteralPath $cursor) {
            $item=Get-Item -LiteralPath $cursor -Force
            if(-not $item.PSIsContainer -or ($item.Attributes -band [IO.FileAttributes]::ReparsePoint)){throw 'Pasta invalida ou link recusado.'}
        }
        $parent=Split-Path -Parent $cursor
        if($parent -eq $cursor){break};$cursor=$parent
    }
    return $absolute
}

function New-PortablePrivateDirectory([string]$Path) {
    $absolute=Assert-PortableDirectoryPath $Path
    if(Test-Path -LiteralPath $absolute){throw 'Escolha uma pasta NOVA e privada.'}
    $parent=Split-Path -Parent $absolute
    if(-not(Test-Path -LiteralPath $parent -PathType Container)){throw 'A pasta pai precisa existir.'}
    New-Item -ItemType Directory -Path $absolute -ErrorAction Stop|Out-Null
    try {
        $acl=Get-Acl -LiteralPath $absolute
        $acl.SetAccessRuleProtection($true,$false)
        foreach($rule in $acl.GetAccessRules($true,$false,[Security.Principal.SecurityIdentifier])){[void]$acl.RemoveAccessRuleSpecific($rule)}
        $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
        [void]$acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($sid,'FullControl','ContainerInherit,ObjectInherit','None','Allow'))
        (Get-Item -LiteralPath $absolute).SetAccessControl($acl)
        $observed=Get-Acl -LiteralPath $absolute
        if(-not $observed.AreAccessRulesProtected -or @($observed.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])|Where-Object{$_.AccessControlType -eq 'Allow' -and $_.IdentityReference.Value -ne $sid.Value}).Count){throw 'A pasta precisa ser privada.'}
    } catch {Remove-Item -LiteralPath $absolute -Force;throw}
    return $absolute
}

function Remove-PortableKnownFiles([string]$Directory) {
    # Never recurse: cleanup is confined to the exact files this workflow creates.
    foreach($name in @('database.dump','manifest.json','restore-secrets.json','bundle.zip')) {
        $file=Join-Path $Directory $name
        if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file -Force}
    }
    Remove-Item -LiteralPath $Directory -Force
}

function Invoke-PortableBackupTool {
    param([ValidateSet('encrypt','decrypt')][string]$Mode,[string]$InputPath,[string]$OutputPath,[Security.SecureString]$Password)
    $pointer=[IntPtr]::Zero;$bytes=$null;$plain=$null;$process=$null
    try {
        $pointer=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($Password)
        $plain=[Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
        if($plain.Length -lt 16 -or $plain.Contains("`n") -or $plain.Contains("`r")){throw 'Use uma senha de pelo menos 16 caracteres, sem quebras de linha.'}
        $bytes=[Text.UTF8Encoding]::new($false).GetBytes($plain+"`n");$plain=$null
        $info=[Diagnostics.ProcessStartInfo]::new()
        $info.FileName=(Get-Command java -ErrorAction Stop).Source
        $info.UseShellExecute=$false;$info.CreateNoWindow=$true
        $info.RedirectStandardInput=$true;$info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true
        $inputFile=[IO.Path]::GetFullPath($InputPath);$outputFile=[IO.Path]::GetFullPath($OutputPath)
        if($inputFile.Contains('"') -or $outputFile.Contains('"')){throw 'Caminho invalido.'}
        $info.Arguments='"'+(Join-Path $PSScriptRoot 'PortableBackup.java')+'" '+$Mode+' "'+$inputFile+'" "'+$outputFile+'"'
        $process=[Diagnostics.Process]::Start($info)
        $stdout=$process.StandardOutput.ReadToEndAsync();$stderr=$process.StandardError.ReadToEndAsync()
        # Explicit UTF-8 bytes: Windows PowerShell console encoding must not alter passwords.
        $process.StandardInput.BaseStream.Write($bytes,0,$bytes.Length)
        $process.StandardInput.BaseStream.Flush();$process.StandardInput.Close()
        $process.WaitForExit();[void]$stdout.GetAwaiter().GetResult();[void]$stderr.GetAwaiter().GetResult()
        if($process.ExitCode -ne 0){throw 'Senha, integridade ou destino invalido. Nenhum arquivo existente foi substituido.'}
    } finally {
        $plain=$null
        if($bytes){[Array]::Clear($bytes,0,$bytes.Length)}
        if($pointer -ne [IntPtr]::Zero){[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)}
        if($process){$process.Dispose()}
    }
}

function Expand-PortableBackupPackage([string]$ArchivePath,[string]$OutputDirectory) {
    $folder=Assert-PortableDirectoryPath $OutputDirectory
    if(Test-Path -LiteralPath $folder){throw 'A pasta de extracao ja existe.'}
    $archive=$null;$created=$false
    try {
        $archive=[IO.Compression.ZipFile]::OpenRead($ArchivePath)
        $expected=@('database.dump','manifest.json','restore-secrets.json')
        $names=[Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
        if($archive.Entries.Count -ne $expected.Count){throw 'Pacote de restauracao invalido.'}
        foreach($entry in $archive.Entries) {
            if(-not $names.Add($entry.FullName) -or -not ($expected -ccontains $entry.FullName)){throw 'Arquivo repetido ou inesperado no pacote.'}
            $limit=if($entry.FullName -ceq 'database.dump'){[long]1099511627776}else{[long]131072}
            if($entry.Length -lt 1 -or $entry.Length -gt $limit){throw 'Arquivo fora do limite.'}
        }
        [void](New-PortablePrivateDirectory $folder);$created=$true
        foreach($entry in $archive.Entries){[IO.Compression.ZipFileExtensions]::ExtractToFile($entry,(Join-Path $folder $entry.FullName),$false)}
        $manifest=Get-Content -LiteralPath (Join-Path $folder 'manifest.json') -Raw -Encoding UTF8|ConvertFrom-Json
        $secrets=Get-Content -LiteralPath (Join-Path $folder 'restore-secrets.json') -Raw -Encoding UTF8|ConvertFrom-Json
        if($manifest -isnot [pscustomobject] -or $manifest.format -isnot [string] -or $manifest.format -cne 'UNIFEF-PORTABLE-1' -or $manifest.databaseName -isnot [string] -or $manifest.databaseName -cnotmatch '^[a-z_][a-z0-9_]{0,62}$' -or $manifest.dumpSha256 -isnot [string] -or $manifest.dumpSha256 -cnotmatch '^[A-Fa-f0-9]{64}$' -or -not $manifest.createdAt){throw 'Manifesto invalido.'}
        [void]([DateTimeOffset]$manifest.createdAt)
        if($secrets -isnot [pscustomobject]){throw 'Configuracao de recuperacao invalida.'}
        $allowed=@('TokenKey','InstagramAppId','InstagramAppSecret','GraphVersion','AllowedUsernames','MfaEncryptionKey')
        foreach($property in $secrets.PSObject.Properties) {
            if(-not ($allowed -ccontains $property.Name) -or $property.Value -isnot [string]){throw 'Campo de recuperacao invalido.'}
            if(@('TokenKey','MfaEncryptionKey') -ccontains $property.Name) {
                $key=[Convert]::FromBase64String($property.Value)
                try {if($key.Length -ne 32){throw 'Chave de recuperacao invalida.'}}finally{[Array]::Clear($key,0,$key.Length)}
            }
        }
        if((Get-FileHash -LiteralPath (Join-Path $folder 'database.dump') -Algorithm SHA256).Hash -ine $manifest.dumpSha256){throw 'Conferencia do dump falhou.'}
        return [pscustomobject]@{databaseName=$manifest.databaseName;files=$expected}
    } catch {
        if($archive){$archive.Dispose();$archive=$null}
        if($created){Remove-PortableKnownFiles $folder}
        throw 'Pacote invalido ou extracao incompleta. Nenhum banco foi alterado.'
    } finally {if($archive){$archive.Dispose()};$secrets=$null}
}
