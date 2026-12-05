# Synthetic offline test. Uses local --version commands, never starts Java or PostgreSQL servers.
param()
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$qaParent=[IO.Path]::GetFullPath((Join-Path $projectRoot '.local'))
$fixture=Join-Path $qaParent ('qa-windows-preflight-'+[guid]::NewGuid().ToString('N'))
$saved=@{}
$values=@{SPRING_PROFILES_ACTIVE='windows-server';MKOP_PUBLIC_ORIGIN='https://synthetic.example.org';MKOP_DB_URL='jdbc:postgresql://127.0.0.1:5432/mkoperation_production';MKOP_DB_USERNAME='synthetic_server_user';MKOP_DB_PASSWORD='fixture-database-password-secret';MKOP_MFA_ENCRYPTION_KEY=[Convert]::ToBase64String((New-Object byte[] 32));MKOP_REAUTHENTICATION_REQUIRED='true';MKOP_META_ENABLED='false';MKOP_REAL_PUBLISHING_ENABLED='false';MKOP_SIMULATION_ENABLED='false';MKOP_SCHEDULER_ENABLED='false';MKOP_REAL_PUBLISHING_REELS_ENABLED='false'}
function Assert-Preflight([bool]$Condition,[string]$Message){if(-not $Condition){throw $Message}}
function Read-Report{
    $output=& (Join-Path $PSScriptRoot 'test-windows-server-environment.ps1') -PackageRoot $fixture -AsJson
    $code=$LASTEXITCODE;$report=$output|ConvertFrom-Json
    Assert-Preflight (($report.preparationReady -and $code -eq 0) -or (-not $report.preparationReady -and $code -eq 1)) 'Codigo de saida divergente do relatorio.'
    return $report
}
try{
    New-Item -ItemType Directory -Path $fixture -Force|Out-Null
    foreach($name in $values.Keys){$saved[$name]=[Environment]::GetEnvironmentVariable($name,'Process');[Environment]::SetEnvironmentVariable($name,$values[$name],'Process')}
    $jar=Join-Path $fixture 'mkoperation.jar'
    'synthetic-jar-never-executed'|Set-Content -LiteralPath $jar -Encoding ascii
    $manifest=[pscustomobject]@{schemaVersion=1;files=@([pscustomobject]@{path='mkoperation.jar';sha256=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash})}
    $manifestPath=Join-Path $fixture 'manifest.json'
    $manifest|ConvertTo-Json -Depth 4|Set-Content -LiteralPath $manifestPath -Encoding utf8
    $report=Read-Report
    Assert-Preflight $report.preparationReady 'Os requisitos sinteticos validos nao passaram; confira Java/PostgreSQL 17 locais.'
    Assert-Preflight (-not $report.networkConnectionsOpened -and -not $report.databaseChanged -and -not $report.servicesInstalled) 'O verificador nao pode alterar o ambiente.'
    Assert-Preflight (-not ($report|ConvertTo-Json -Depth 6).Contains($values.MKOP_DB_PASSWORD)) 'O relatorio revelou uma credencial sintetica.'
    Assert-Preflight (-not ($report|ConvertTo-Json -Depth 6).Contains($values.MKOP_MFA_ENCRYPTION_KEY)) 'O relatorio revelou a chave sintetica.'
    foreach($invalidKey in @('','not-base64',[Convert]::ToBase64String((New-Object byte[] 31)),(' '+$values.MKOP_MFA_ENCRYPTION_KEY))){
        [Environment]::SetEnvironmentVariable('MKOP_MFA_ENCRYPTION_KEY',$invalidKey,'Process')
        Assert-Preflight (-not (Read-Report).preparationReady) 'Chave MFA ausente/invalida nao pode passar.'
    }
    [Environment]::SetEnvironmentVariable('MKOP_MFA_ENCRYPTION_KEY',$values.MKOP_MFA_ENCRYPTION_KEY,'Process')
    [Environment]::SetEnvironmentVariable('MKOP_REAUTHENTICATION_REQUIRED','false','Process')
    Assert-Preflight (-not (Read-Report).preparationReady) 'Reautenticacao desativada nao pode passar.'
    [Environment]::SetEnvironmentVariable('MKOP_REAUTHENTICATION_REQUIRED','true','Process')
    [Environment]::SetEnvironmentVariable('MKOP_REAL_PUBLISHING_REELS_ENABLED','true','Process')
    Assert-Preflight (-not (Read-Report).preparationReady) 'Reels habilitado nao pode passar.'
    [Environment]::SetEnvironmentVariable('MKOP_REAL_PUBLISHING_REELS_ENABLED','false','Process')
    [Environment]::SetEnvironmentVariable('MKOP_DB_PASSWORD','','Process')
    Assert-Preflight (-not (Read-Report).preparationReady) 'Senha ausente nao pode passar.'
    [Environment]::SetEnvironmentVariable('MKOP_DB_PASSWORD',$values.MKOP_DB_PASSWORD,'Process')
    [Environment]::SetEnvironmentVariable('MKOP_META_ENABLED','true','Process')
    Assert-Preflight (-not (Read-Report).preparationReady) 'Meta habilitada nao pode passar nesta etapa.'
    [Environment]::SetEnvironmentVariable('MKOP_META_ENABLED','false','Process')
    [Environment]::SetEnvironmentVariable('SPRING_PROFILES_ACTIVE','local-demo,windows-server','Process')
    Assert-Preflight (-not (Read-Report).preparationReady) 'Perfis misturados nao podem passar.'
    [Environment]::SetEnvironmentVariable('SPRING_PROFILES_ACTIVE','windows-server','Process')
    'altered-synthetic-jar'|Set-Content -LiteralPath $jar -Encoding ascii
    Assert-Preflight (-not (Read-Report).preparationReady) 'JAR alterado deve invalidar o manifesto.'
    $manifest.files[0].path='../outside.jar'
    $manifest|ConvertTo-Json -Depth 4|Set-Content -LiteralPath $manifestPath -Encoding utf8
    Assert-Preflight (-not (Read-Report).preparationReady) 'Manifesto nao pode referenciar arquivos externos ao pacote.'
    Write-Output 'Preflight Windows aprovado: requisitos sinteticos, chave MFA, reautenticacao, ausencia de credenciais no relatorio, bloqueio de Meta/Reels/perfil misto, integridade e caminho externo; sem conexoes ou servidores.'
}finally{
    foreach($name in $saved.Keys){[Environment]::SetEnvironmentVariable($name,$saved[$name],'Process')}
    $saved.Clear();$values.Clear()
    if(Test-Path -LiteralPath $fixture){
        $resolved=(Resolve-Path -LiteralPath $fixture).ProviderPath.TrimEnd('\')
        if([IO.Path]::GetDirectoryName($resolved) -cne $qaParent -or [IO.Path]::GetFileName($resolved) -notmatch '^qa-windows-preflight-[0-9a-f]{32}$'){throw 'Limpeza fora da pasta de QA recusada.'}
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
exit 0
