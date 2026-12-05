param([switch]$LocalOnly)

$ErrorActionPreference='Stop'
if([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT){throw 'Este configurador usa a protecao DPAPI do Windows.'}
$projectRoot=Split-Path -Parent $PSScriptRoot
$labRoot=[IO.Path]::GetFullPath((Join-Path $projectRoot '.local/instagram-lab'))
$configurationPath=Join-Path $labRoot 'secrets.xml'
$temporaryPath=Join-Path $labRoot ('configuration-'+[guid]::NewGuid().ToString('N')+'.tmp')

function Set-PrivateAcl([string]$Path,[bool]$Directory){
    $currentSid=[Security.Principal.WindowsIdentity]::GetCurrent().User
    $systemSid=[Security.Principal.SecurityIdentifier]::new('S-1-5-18')
    $access=Get-Acl -LiteralPath $Path
    if($access.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $currentSid.Value){
        throw 'A pasta e a configuracao devem pertencer ao usuario atual do Windows.'
    }
    $access.SetAccessRuleProtection($true,$false)
    foreach($existingRule in $access.GetAccessRules($true,$false,[Security.Principal.SecurityIdentifier])){
        [void]$access.RemoveAccessRuleSpecific($existingRule)
    }
    foreach($sid in @($currentSid,$systemSid)){
        if($Directory){
            $rule=[Security.AccessControl.FileSystemAccessRule]::new($sid,[Security.AccessControl.FileSystemRights]::FullControl,
                ([Security.AccessControl.InheritanceFlags]::ContainerInherit -bor [Security.AccessControl.InheritanceFlags]::ObjectInherit),
                [Security.AccessControl.PropagationFlags]::None,[Security.AccessControl.AccessControlType]::Allow)
        }else{
            $rule=[Security.AccessControl.FileSystemAccessRule]::new($sid,[Security.AccessControl.FileSystemRights]::FullControl,[Security.AccessControl.AccessControlType]::Allow)
        }
        [void]$access.AddAccessRule($rule)
    }
    # Set-Acl may request SACL privileges unnecessarily. Persist only the modified access rules.
    if($PSVersionTable.PSEdition -eq 'Core'){
        if($Directory){[IO.FileSystemAclExtensions]::SetAccessControl([IO.DirectoryInfo]::new($Path),$access)}
        else{[IO.FileSystemAclExtensions]::SetAccessControl([IO.FileInfo]::new($Path),$access)}
    }else{
        (Get-Item -LiteralPath $Path).SetAccessControl($access)
    }
}

function Read-Protected([string]$Prompt,[Security.SecureString]$Existing){
    $value=Read-Host $Prompt -AsSecureString
    if($value.Length -eq 0){
        $value.Dispose()
        if($null -eq $Existing -or $Existing.Length -eq 0){throw 'Um campo obrigatorio nao foi preenchido. Nenhum segredo foi salvo.'}
        return $Existing
    }
    return $value
}

function Unprotect-InMemory([Security.SecureString]$Value){
    if($null -eq $Value){return ''}
    return [PSCredential]::new('local',$Value).GetNetworkCredential().Password
}

function Protect-Text([string]$Value){
    if([string]::IsNullOrEmpty($Value)){return [Security.SecureString]::new()}
    return ConvertTo-SecureString -String $Value -AsPlainText -Force
}

New-Item -ItemType Directory -Path $labRoot -Force|Out-Null
Set-PrivateAcl $labRoot $true
$previous=$null
if(Test-Path -LiteralPath $configurationPath){
    try{$previous=Import-Clixml -LiteralPath $configurationPath}catch{throw 'Nao foi possivel ler a configuracao protegida com este usuario do Windows.'}
    if($previous.SchemaVersion -ne 1 -or $previous.TokenKey -isnot [Security.SecureString]){throw 'Configuracao existente invalida; a chave anterior nao foi substituida.'}
    $existingKey=Unprotect-InMemory $previous.TokenKey
    try{$existingKeyBytes=[Convert]::FromBase64String($existingKey);if($existingKeyBytes.Length -ne 32){throw 'invalid'}}catch{throw 'Chave existente invalida; nenhuma nova chave foi gerada.'}
    finally{if($existingKeyBytes){[Array]::Clear($existingKeyBytes,0,$existingKeyBytes.Length)};$existingKey=$null}
}

try{
    Write-Output 'Configuracao do laboratorio isolado. Os campos sao ocultos e protegidos pelo usuario atual do Windows.'
    Write-Output 'Em configuracao existente, ENTER conserva o campo salvo. A senha inicial nao altera contas ja criadas.'
    $bootstrapEmail=Read-Protected 'E-mail da Direcao do laboratorio' $previous.BootstrapEmail
    $emailText=Unprotect-InMemory $bootstrapEmail
    if($emailText -notmatch '^[^\s@]+@[^\s@]+\.[^\s@]+$'){throw 'Informe um e-mail valido.'}
    $emailText=$null
    $bootstrapPassword=Read-Protected 'Senha inicial do usuario lab.management (minimo 12 caracteres)' $previous.BootstrapPassword
    $passwordText=Unprotect-InMemory $bootstrapPassword
    if($passwordText.Length -lt 12 -or [Text.Encoding]::UTF8.GetByteCount($passwordText) -gt 72 -or [string]::IsNullOrWhiteSpace($passwordText)){
        throw 'A senha inicial precisa ter pelo menos 12 caracteres e no maximo 72 bytes UTF-8.'
    }
    if($null -eq $previous -or $bootstrapPassword -ne $previous.BootstrapPassword){
        $confirmation=Read-Host 'Confirme a senha inicial' -AsSecureString
        $confirmationText=Unprotect-InMemory $confirmation
        if($confirmationText -cne $passwordText){throw 'As senhas nao coincidem. Nenhuma configuracao foi alterada.'}
        $confirmationText=$null
        $confirmation.Dispose()
    }
    $passwordText=$null
    $allowedInput=Read-Protected 'Usuarios Instagram de TESTE permitidos, separados por virgula e sem @' $previous.AllowedUsernames
    $allowedText=Unprotect-InMemory $allowedInput
    $allowedNames=@($allowedText.Split(',')|ForEach-Object{$_.Trim().ToLowerInvariant()}|Select-Object -Unique)
    if($allowedNames.Count -eq 0 -or @($allowedNames|Where-Object{$_ -notmatch '^[a-z0-9._]{1,100}$'}).Count -ne 0){throw 'Informe somente usernames de teste validos, separados por virgula.'}
    $allowed=Protect-Text ($allowedNames -join ',')
    $allowedText=$null

    if($previous){$tokenKey=$previous.TokenKey}else{
        $keyBytes=New-Object byte[] 32
        $generator=[Security.Cryptography.RandomNumberGenerator]::Create()
        try{$generator.GetBytes($keyBytes);$tokenKey=Protect-Text ([Convert]::ToBase64String($keyBytes))}
        finally{[Array]::Clear($keyBytes,0,$keyBytes.Length);$generator.Dispose()}
    }
    if($LocalOnly){
        $metaId=if($previous){$previous.InstagramAppId}else{Protect-Text ''}
        $metaSecret=if($previous){$previous.InstagramAppSecret}else{Protect-Text ''}
        $graphVersion=if($previous){$previous.GraphVersion}else{Protect-Text ''}
        $publicBase=if($previous){$previous.PublicBaseUri}else{Protect-Text ''}
    }else{
        $publicBase=Read-Protected 'Origem HTTPS publica aprovada para o laboratorio (ex.: https://seu-dominio)' $previous.PublicBaseUri
        try{$publicUri=[Uri]::new((Unprotect-InMemory $publicBase),[UriKind]::Absolute)}catch{throw 'Informe uma origem HTTPS publica valida.'}
        if($publicUri.Scheme -ne 'https' -or $publicUri.HostNameType -ne [UriHostNameType]::Dns -or $publicUri.IsLoopback -or
                $publicUri.Host -notlike '*.*' -or $publicUri.AbsolutePath -ne '/' -or $publicUri.UserInfo -or $publicUri.Query -or $publicUri.Fragment){
            throw 'A origem deve ser HTTPS publica, sem caminho, usuario, consulta ou fragmento.'
        }
        $publicBase=Protect-Text ($publicUri.GetLeftPart([UriPartial]::Authority))
        $metaId=Read-Protected 'ID do APP DO INSTAGRAM, mostrado na configuracao Instagram Login' $previous.InstagramAppId
        if((Unprotect-InMemory $metaId) -notmatch '^[0-9]{1,100}$'){throw 'ID do app do Instagram invalido.'}
        $metaSecret=Read-Protected 'Chave secreta do APP DO INSTAGRAM (nao enviar na conversa)' $previous.InstagramAppSecret
        $secretText=Unprotect-InMemory $metaSecret
        if($secretText.Length -gt 1024 -or $secretText -match '\s'){throw 'Confira a chave secreta do app do Instagram.'}
        $secretText=$null
        $graphVersion=Read-Protected 'Versao Graph API validada no app Meta (formato vN.N)' $previous.GraphVersion
        if((Unprotect-InMemory $graphVersion) -notmatch '^v[0-9]+\.[0-9]+$'){throw 'Versao Graph API invalida.'}
    }
    $configuration=[PSCustomObject]@{
        SchemaVersion=1;MetaEnabled=(-not $LocalOnly);BootstrapEmail=$bootstrapEmail;BootstrapPassword=$bootstrapPassword
        AllowedUsernames=$allowed;TokenKey=$tokenKey;InstagramAppId=$metaId;InstagramAppSecret=$metaSecret
        GraphVersion=$graphVersion;PublicBaseUri=$publicBase
    }
    $configuration|Export-Clixml -LiteralPath $temporaryPath -Depth 4
    Set-PrivateAcl $temporaryPath $false
    Move-Item -LiteralPath $temporaryPath -Destination $configurationPath -Force
    Set-PrivateAcl $configurationPath $false
    Write-Output 'Configuracao DPAPI salva somente neste usuario/Windows. Preserve este arquivo e sua chave; nao o envie na conversa.'
    if($LocalOnly){Write-Output 'Modo local preparado: Meta, proxy e publicacao real permanecem desativados.'}
    else{Write-Output 'Configuracao HTTPS preparada. Nenhum tunel foi aberto e nenhuma chamada foi feita a Meta.'}
}finally{
    $passwordText=$null;$confirmationText=$null;$secretText=$null;$emailText=$null;$allowedText=$null
    if(Test-Path -LiteralPath $temporaryPath){Remove-Item -LiteralPath $temporaryPath -Force}
}
