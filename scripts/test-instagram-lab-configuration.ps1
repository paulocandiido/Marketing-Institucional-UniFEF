# Synthetic, noninteractive Windows DPAPI/ACL regression test. Does not start Java/PostgreSQL or contact Meta.
$ErrorActionPreference='Stop'
if([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT){throw 'Este teste usa DPAPI e ACL do Windows.'}
$projectRoot=Split-Path -Parent $PSScriptRoot
foreach($scriptName in @('configure-instagram-lab.ps1','start-instagram-lab.ps1','stop-instagram-lab.ps1')){
    $tokens=$null;$parseErrors=$null
    [void][Management.Automation.Language.Parser]::ParseFile((Join-Path $PSScriptRoot $scriptName),[ref]$tokens,[ref]$parseErrors)
    if($parseErrors.Count -ne 0){throw 'Um script do laboratorio nao passou na verificacao de sintaxe.'}
}
$qaParent=[IO.Path]::GetFullPath((Join-Path $projectRoot '.local'))
$qaRoot=Join-Path $qaParent ('qa-instagram-lab-config-'+[guid]::NewGuid().ToString('N'))
$qaScripts=Join-Path $qaRoot 'scripts'
$qaConfiguration=Join-Path $qaRoot '.local/instagram-lab/secrets.xml'
$global:MkopLabFixtureAnswers=[Collections.Generic.Queue[string]]::new()
function Read-Host([string]$Prompt,[switch]$AsSecureString){
    if(-not $AsSecureString -or $global:MkopLabFixtureAnswers.Count -eq 0){throw 'Prompt inesperado bloqueado pelo teste nao interativo.'}
    $answer=$global:MkopLabFixtureAnswers.Dequeue()
    if($answer.Length -eq 0){return [Security.SecureString]::new()}
    return ConvertTo-SecureString $answer -AsPlainText -Force
}
function Assert-Lab([bool]$Condition,[string]$Message){if(-not $Condition){throw $Message}}
function Plain-Fixture([Security.SecureString]$Value){return [PSCredential]::new('fixture',$Value).GetNetworkCredential().Password}
function Add-Answers([string[]]$Values){foreach($value in $Values){$global:MkopLabFixtureAnswers.Enqueue($value)}}

try{
    New-Item -ItemType Directory -Path $qaScripts -Force|Out-Null
    $qaScript=Join-Path $qaScripts 'configure-instagram-lab.ps1'
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'configure-instagram-lab.ps1') -Destination $qaScript
    $qaStart=Join-Path $qaScripts 'start-instagram-lab.ps1'
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'start-instagram-lab.ps1') -Destination $qaStart
    Add-Answers @('synthetic@example.invalid','synthetic-lab-password-only','synthetic-lab-password-only','synthetic.course,synthetic.institution')
    & $qaScript -LocalOnly|Out-Null
    Assert-Lab ($global:MkopLabFixtureAnswers.Count -eq 0) 'O fluxo inicial nao consumiu os campos esperados.'
    $configuration=Import-Clixml -LiteralPath $qaConfiguration
    Assert-Lab (-not $configuration.MetaEnabled) 'A preparacao local nao pode habilitar Meta.'
    foreach($field in @('BootstrapEmail','BootstrapPassword','AllowedUsernames','TokenKey','InstagramAppId','InstagramAppSecret','GraphVersion','PublicBaseUri')){
        Assert-Lab ($configuration.$field -is [Security.SecureString]) 'Todo campo da configuracao deve permanecer protegido.'
    }
    & $qaStart -ValidateOnly|Out-Null
    Assert-Lab ((Plain-Fixture $configuration.BootstrapPassword) -ceq 'synthetic-lab-password-only') 'A configuracao DPAPI nao fez roundtrip.'
    $key=Plain-Fixture $configuration.TokenKey
    Assert-Lab ([Convert]::FromBase64String($key).Length -eq 32) 'A chave do cofre precisa de 32 bytes.'
    $xml=[IO.File]::ReadAllText($qaConfiguration)
    foreach($plaintext in @('synthetic@example.invalid','synthetic-lab-password-only','synthetic.course,synthetic.institution',$key)){
        Assert-Lab (-not $xml.Contains($plaintext)) 'Um campo protegido foi escrito em texto aberto.'
    }
    $currentSid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    $acl=Get-Acl -LiteralPath $qaConfiguration
    Assert-Lab $acl.AreAccessRulesProtected 'O arquivo precisa bloquear heranca de ACL.'
    foreach($rule in $acl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])){
        Assert-Lab (@($currentSid,'S-1-5-18') -contains $rule.IdentityReference.Value) 'A configuracao concedeu acesso fora do usuario atual/SYSTEM.'
    }

    Add-Answers @('','','')
    & $qaScript -LocalOnly|Out-Null
    $configuration=Import-Clixml -LiteralPath $qaConfiguration
    Assert-Lab ((Plain-Fixture $configuration.TokenKey) -ceq $key) 'Reconfigurar nao deve trocar a chave anterior.'

    Add-Answers @('','','','https://lab.example.invalid','123456789','syntheticAppSecret','v25.0')
    & $qaScript|Out-Null
    $configuration=Import-Clixml -LiteralPath $qaConfiguration
    Assert-Lab $configuration.MetaEnabled 'O configurador completo nao preservou o modo solicitado.'
    Assert-Lab ((Plain-Fixture $configuration.PublicBaseUri) -ceq 'https://lab.example.invalid') 'A origem HTTPS nao foi normalizada corretamente.'
    Assert-Lab ((Plain-Fixture $configuration.TokenKey) -ceq $key) 'Habilitar a configuracao Meta nao pode trocar a chave.'
    & $qaStart -ValidateOnly|Out-Null
    $beforeInvalid=[IO.File]::ReadAllText($qaConfiguration)
    Add-Answers @('','','','http://127.0.0.1:8088')
    $rejected=$false
    try{& $qaScript|Out-Null}catch{$rejected=$true}
    Assert-Lab $rejected 'Uma origem HTTP local deveria ser recusada.'
    Assert-Lab ([IO.File]::ReadAllText($qaConfiguration) -ceq $beforeInvalid) 'Configuracao invalida nao deve sobrescrever segredos existentes.'
    Assert-Lab ($global:MkopLabFixtureAnswers.Count -eq 0) 'Restaram entradas sinteticas inesperadas.'
    Write-Output 'Scripts laboratorio: sintaxe, DPAPI, ACL, preservacao da chave e rejeicao de origem HTTP aprovados; sem rede ou processos.'
}finally{
    $key=$null;$configuration=$null;$xml=$null;$beforeInvalid=$null;$global:MkopLabFixtureAnswers.Clear()
    Remove-Variable -Name MkopLabFixtureAnswers -Scope Global -ErrorAction SilentlyContinue
    if(Test-Path -LiteralPath $qaRoot){
        $resolvedQa=(Resolve-Path -LiteralPath $qaRoot).ProviderPath.TrimEnd('\')
        if([IO.Path]::GetDirectoryName($resolvedQa) -ne $qaParent -or [IO.Path]::GetFileName($resolvedQa) -notmatch '^qa-instagram-lab-config-[0-9a-f]{32}$'){
            throw 'Limpeza recusada: pasta de teste fora do caminho esperado.'
        }
        Remove-Item -LiteralPath $resolvedQa -Recurse -Force
    }
}
