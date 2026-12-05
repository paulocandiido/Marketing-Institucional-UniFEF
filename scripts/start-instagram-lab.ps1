param(
    [string]$PostgresBin='C:\Program Files\PostgreSQL\17\bin',
    [int]$HttpPort=8090,
    [switch]$SkipBuild,
    [switch]$ValidateOnly,
    [switch]$EnableStories,
    [switch]$EnableCarousels,
    [switch]$EnableRealScheduling,
    [switch]$EnableReels
)
$ErrorActionPreference='Stop'
if([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT){throw 'O laboratorio usa a protecao DPAPI do Windows.'}
$projectRoot=Split-Path -Parent $PSScriptRoot
$labRoot=[IO.Path]::GetFullPath((Join-Path $projectRoot '.local/instagram-lab'))
$configurationPath=Join-Path $labRoot 'secrets.xml'
$dataDirectory=Join-Path $labRoot 'data'
$databaseName='mkoperation_instagram_lab'
$applicationProcess=$null
$serverStarted=$false
$savedVariables=@{}
$processValues=@{}

function Get-LocalSecret([Security.SecureString]$Value){
    if($null -eq $Value){return ''}
    return [PSCredential]::new('local',$Value).GetNetworkCredential().Password
}
function Restore-LabEnvironment{
    foreach($name in $savedVariables.Keys){[Environment]::SetEnvironmentVariable($name,$savedVariables[$name],'Process')}
}

try{
    if(-not(Test-Path -LiteralPath $configurationPath)){throw 'Execute scripts/configure-instagram-lab.ps1 -LocalOnly antes de iniciar o laboratorio.'}
    $currentSid=[Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    $configurationAcl=Get-Acl -LiteralPath $configurationPath
    if(-not $configurationAcl.AreAccessRulesProtected -or $configurationAcl.GetOwner([Security.Principal.SecurityIdentifier]).Value -ne $currentSid){
        throw 'A configuracao precisa de ACL privada do usuario atual. Execute novamente o configurador.'
    }
    foreach($rule in $configurationAcl.GetAccessRules($true,$true,[Security.Principal.SecurityIdentifier])){
        if($rule.AccessControlType -eq [Security.AccessControl.AccessControlType]::Allow -and @($currentSid,'S-1-5-18') -notcontains $rule.IdentityReference.Value){
            throw 'A configuracao precisa de ACL privada. Execute novamente o configurador.'
        }
    }
    try{$configuration=Import-Clixml -LiteralPath $configurationPath}catch{throw 'Nao foi possivel ler a configuracao DPAPI com este usuario do Windows.'}
    if($configuration.SchemaVersion -ne 1 -or $configuration.MetaEnabled -isnot [bool]){throw 'Configuracao do laboratorio invalida.'}
    foreach($field in @('BootstrapEmail','BootstrapPassword','AllowedUsernames','TokenKey','InstagramAppId','InstagramAppSecret','GraphVersion','PublicBaseUri')){
        if($configuration.$field -isnot [Security.SecureString]){throw 'A configuracao precisa conter somente campos protegidos.'}
    }
    if($HttpPort -lt 1024 -or $HttpPort -gt 65535 -or $HttpPort -in @(8088,8089)){throw 'Use uma porta livre exclusiva para o laboratorio, por exemplo 8090.'}
    $metaEnabled=$configuration.MetaEnabled
    if(($EnableStories -or $EnableCarousels -or $EnableRealScheduling -or $EnableReels) -and -not $metaEnabled){throw 'Novos efeitos exigem o laboratorio HTTPS/Meta configurado e autorizacao especifica para ativacao.'}
    $allowedUsernames=Get-LocalSecret $configuration.AllowedUsernames
    if($allowedUsernames -notmatch '^[a-z0-9._]{1,100}(,[a-z0-9._]{1,100})*$'){throw 'Lista de perfis permitidos invalida.'}
    $validationPassword=Get-LocalSecret $configuration.BootstrapPassword
    $validationEmail=Get-LocalSecret $configuration.BootstrapEmail
    if([string]::IsNullOrWhiteSpace($validationPassword) -or $validationPassword.Length -lt 12 -or
            [Text.Encoding]::UTF8.GetByteCount($validationPassword) -gt 72 -or $validationEmail -notmatch '^[^\s@]+@[^\s@]+\.[^\s@]+$'){
        throw 'O primeiro acesso forte do laboratorio precisa ser configurado novamente.'
    }
    $validationPassword=$null;$validationEmail=$null
    try{$validationKey=[Convert]::FromBase64String((Get-LocalSecret $configuration.TokenKey));if($validationKey.Length -ne 32){throw 'invalid'}}
    catch{throw 'A chave protegida do cofre e invalida. Ela nao foi substituida.'}
    finally{if($validationKey){[Array]::Clear($validationKey,0,$validationKey.Length)};$validationKey=$null}
    $publicBase=''
    if($metaEnabled){
        try{$publicUri=[Uri]::new((Get-LocalSecret $configuration.PublicBaseUri),[UriKind]::Absolute)}catch{throw 'Origem HTTPS protegida invalida.'}
        if($publicUri.Scheme -ne 'https' -or $publicUri.HostNameType -ne [UriHostNameType]::Dns -or $publicUri.IsLoopback -or
                $publicUri.Host -notlike '*.*' -or $publicUri.AbsolutePath -ne '/' -or $publicUri.UserInfo -or $publicUri.Query -or $publicUri.Fragment){
            throw 'A origem publica precisa ser HTTPS, sem caminho, usuario, consulta ou fragmento.'
        }
        $publicBase=$publicUri.GetLeftPart([UriPartial]::Authority)
        $validationSecret=Get-LocalSecret $configuration.InstagramAppSecret
        if((Get-LocalSecret $configuration.InstagramAppId) -notmatch '^[0-9]{1,100}$' -or [string]::IsNullOrEmpty($validationSecret) -or
                $validationSecret.Length -gt 1024 -or $validationSecret -match '\s' -or
                (Get-LocalSecret $configuration.GraphVersion) -notmatch '^v[0-9]+\.[0-9]+$'){
            throw 'A configuracao protegida da Meta precisa ser revisada.'
        }
        $validationSecret=$null
    }
    if($ValidateOnly){
        Write-Output 'Configuracao protegida e ACL validas. Nenhum processo, banco, porta ou conexao externa foi iniciado.'
        if(-not $metaEnabled){Write-Output 'Modo somente local: Meta e publicacao real desativadas.'}
        return
    }
    $httpProbe=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,$HttpPort)
    try{$httpProbe.Start()}finally{$httpProbe.Stop()}
    $javaPath=(Get-Command java).Source
    $javaVersion=& $javaPath --version
    if($LASTEXITCODE -ne 0 -or -not($javaVersion|Where-Object{$_ -match '^(openjdk|java) 17(?:\.|\s)'})){throw 'Use o Java 17 configurado para este projeto.'}
    if(-not $SkipBuild){
        Push-Location $projectRoot
        try{& .\mvnw.cmd -q '-DskipTests' package;if($LASTEXITCODE -ne 0){throw 'A compilacao falhou.'}}
        finally{Pop-Location}
    }
    $sourceJarPath=Join-Path $projectRoot 'target/mkoperation-0.0.1-SNAPSHOT.jar'
    if(-not(Test-Path -LiteralPath $sourceJarPath)){throw 'O JAR ainda nao foi compilado.'}
    $postgresVersion=& (Join-Path $PostgresBin 'postgres.exe') --version
    if($LASTEXITCODE -ne 0 -or $postgresVersion -notmatch 'PostgreSQL\) 17\.') {throw 'Use PostgreSQL 17.'}
    $stopMarker=Join-Path $labRoot 'stop.requested'
    if(Test-Path -LiteralPath $stopMarker){Remove-Item -LiteralPath $stopMarker}
    if(-not(Test-Path -LiteralPath (Join-Path $dataDirectory 'PG_VERSION'))){
        $initOutput=& (Join-Path $PostgresBin 'initdb.exe') -D $dataDirectory -U codex_lab --auth=trust --encoding=UTF8 --locale=C 2>&1
        if($LASTEXITCODE -ne 0){throw 'Nao foi possivel criar o cluster isolado do laboratorio.'}
    }
    if((Get-Content -LiteralPath (Join-Path $dataDirectory 'PG_VERSION') -Raw).Trim() -ne '17'){throw 'Cluster do laboratorio em versao diferente de PostgreSQL 17.'}
    & (Join-Path $PostgresBin 'pg_ctl.exe') status -D $dataDirectory *> $null
    if($LASTEXITCODE -eq 0){throw 'O cluster do laboratorio ja esta em execucao. Encerre a instancia anterior antes de iniciar outra.'}
    $probe=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
    try{$probe.Start();$databasePort=$probe.LocalEndpoint.Port}finally{$probe.Stop()}
    if($databasePort -eq 5432){throw 'A porta padrao do PostgreSQL nao pode ser usada pelo laboratorio.'}
    $startArguments=@('start','-w','-D',('"'+$dataDirectory+'"'),'-l',('"'+(Join-Path $labRoot 'postgres.log')+'"'),
        '-o',('"-h 127.0.0.1 -p '+$databasePort+' -c max_connections=20"'))
    $control=Start-Process -FilePath (Join-Path $PostgresBin 'pg_ctl.exe') -ArgumentList $startArguments -WindowStyle Hidden -PassThru
    $control.WaitForExit()
    if($control.ExitCode -ne 0){throw 'Nao foi possivel iniciar o PostgreSQL do laboratorio.'}
    $serverStarted=$true
    $psqlPath=Join-Path $PostgresBin 'psql.exe'
    $observedData=& $psqlPath --host=127.0.0.1 --port=$databasePort --username=codex_lab --no-password --dbname=postgres -Atc 'SHOW data_directory'
    if($LASTEXITCODE -ne 0 -or [IO.Path]::GetFullPath($observedData).TrimEnd('\') -ne [IO.Path]::GetFullPath($dataDirectory).TrimEnd('\')){
        throw 'A conexao nao corresponde ao cluster isolado esperado.'
    }
    $databaseExists=& $psqlPath --host=127.0.0.1 --port=$databasePort --username=codex_lab --no-password --dbname=postgres -Atc "SELECT 1 FROM pg_database WHERE datname='$databaseName'"
    if($LASTEXITCODE -ne 0){throw 'Nao foi possivel verificar o banco do laboratorio.'}
    if($databaseExists -ne '1'){
        & (Join-Path $PostgresBin 'createdb.exe') --host=127.0.0.1 --port=$databasePort --username=codex_lab --no-password $databaseName
        if($LASTEXITCODE -ne 0){throw 'Nao foi possivel criar o banco do laboratorio.'}
    }
    $hasUsersTable=& $psqlPath --host=127.0.0.1 --port=$databasePort --username=codex_lab --no-password --dbname=$databaseName -Atc "SELECT to_regclass('public.app_users') IS NOT NULL"
    if($LASTEXITCODE -ne 0){throw 'Nao foi possivel conferir o primeiro acesso do laboratorio.'}
    [long]$userCount=0
    if($hasUsersTable -eq 't'){
        [string]$countResult=& $psqlPath --host=127.0.0.1 --port=$databasePort --username=codex_lab --no-password --dbname=$databaseName -Atc 'SELECT count(*) FROM app_users'
        if($LASTEXITCODE -ne 0 -or -not [long]::TryParse($countResult,[ref]$userCount)){throw 'Nao foi possivel verificar os usuarios do laboratorio.'}
    }
    $bootstrap=($userCount -eq 0)
    $processValues=@{
        MKOP_DB_URL="jdbc:postgresql://127.0.0.1:$databasePort/$databaseName";MKOP_DB_USERNAME='codex_lab';MKOP_DB_PASSWORD=''
        MKOP_DB_MIGRATIONS_ENABLED='true';MKOP_LAB_HTTP_PORT=[string]$HttpPort
        MKOP_BOOTSTRAP_ENABLED=([string]$bootstrap).ToLowerInvariant();MKOP_BOOTSTRAP_USERNAME='lab.management'
        MKOP_BOOTSTRAP_NAME=('Dire{0}{1}o - laboratorio' -f [char]0xE7,[char]0xE3);MKOP_BOOTSTRAP_EMAIL='';MKOP_BOOTSTRAP_PASSWORD=''
        MKOP_META_ENABLED=([string]$metaEnabled).ToLowerInvariant();MKOP_META_INSTAGRAM_APP_ID='';MKOP_META_INSTAGRAM_APP_SECRET=''
        MKOP_META_REDIRECT_URI='';MKOP_META_GRAPH_VERSION='';MKOP_META_TOKEN_KEY=''
        MKOP_REAL_PUBLISHING_ENABLED=([string]$metaEnabled).ToLowerInvariant();MKOP_REAL_ALLOWED_USERNAMES=$allowedUsernames
        MKOP_REAL_PUBLIC_BASE_URI=$publicBase;MKOP_LAB_COOKIE_SECURE=([string]$metaEnabled).ToLowerInvariant();MKOP_LAB_FORWARD_HEADERS='none'
    }
    if($bootstrap){
        $processValues.MKOP_BOOTSTRAP_EMAIL=Get-LocalSecret $configuration.BootstrapEmail
        $processValues.MKOP_BOOTSTRAP_PASSWORD=Get-LocalSecret $configuration.BootstrapPassword
        if($processValues.MKOP_BOOTSTRAP_PASSWORD.Length -lt 12 -or [Text.Encoding]::UTF8.GetByteCount($processValues.MKOP_BOOTSTRAP_PASSWORD) -gt 72){throw 'A senha inicial forte do laboratorio precisa ser configurada novamente.'}
    }
    if($metaEnabled){
        $processValues.MKOP_LAB_FORWARD_HEADERS='native'
        $processValues.MKOP_META_INSTAGRAM_APP_ID=Get-LocalSecret $configuration.InstagramAppId
        $processValues.MKOP_META_INSTAGRAM_APP_SECRET=Get-LocalSecret $configuration.InstagramAppSecret
        $processValues.MKOP_META_GRAPH_VERSION=Get-LocalSecret $configuration.GraphVersion
        $processValues.MKOP_META_TOKEN_KEY=Get-LocalSecret $configuration.TokenKey
        $processValues.MKOP_META_REDIRECT_URI=$publicBase+'/api/meta/instagram/callback'
    }
    foreach($name in $processValues.Keys){
        $savedVariables[$name]=[Environment]::GetEnvironmentVariable($name,'Process')
        [Environment]::SetEnvironmentVariable($name,$processValues[$name],'Process')
    }
    $jarPath=Join-Path $labRoot 'application.jar'
    Copy-Item -LiteralPath $sourceJarPath -Destination $jarPath -Force
    $staticUri=([Uri]::new((Join-Path $projectRoot 'src/main/resources/static/'))).AbsoluteUri.TrimEnd('/')+'/'
    $javaStart=@{
        FilePath=$javaPath;ArgumentList=@('-jar',('"'+$jarPath+'"'),'--spring.profiles.active=instagram-lab',
            '--mkoperation.local.instance=instagram-lab','--server.address=127.0.0.1',("--server.port=$HttpPort"),
            ('--mkoperation.real-publishing.stories-enabled='+([string][bool]$EnableStories).ToLowerInvariant()),
            ('--mkoperation.real-publishing.carousels-enabled='+([string][bool]$EnableCarousels).ToLowerInvariant()),
            ('--mkoperation.real-publishing.scheduling-enabled='+([string][bool]$EnableRealScheduling).ToLowerInvariant()),
            ('--mkoperation.real-publishing.reels-enabled='+([string][bool]$EnableReels).ToLowerInvariant()),
            ('"--spring.web.resources.static-locations='+$staticUri+'"'))
        WindowStyle='Hidden';PassThru=$true;RedirectStandardOutput=(Join-Path $labRoot 'application.log');RedirectStandardError=(Join-Path $labRoot 'application-error.log')
    }
    $applicationProcess=Start-Process @javaStart
    # Child environment is copied at process creation; promptly remove plaintext from the launcher.
    Restore-LabEnvironment
    $processValues.Clear();$configuration=$null;$allowedUsernames=$null
    @{applicationPid=$applicationProcess.Id;instance='instagram-lab';port=$HttpPort;url="http://127.0.0.1:$HttpPort";metaEnabled=$metaEnabled}|
        ConvertTo-Json|Set-Content -LiteralPath (Join-Path $labRoot 'runtime.json') -Encoding utf8
    Write-Output "Laboratorio separado iniciado em loopback, porta $HttpPort. Usuario inicial: lab.management."
    if($metaEnabled){Write-Output 'Use a origem HTTPS previamente configurada para entrar. Nenhum tunel foi aberto por este script.'}
    else{Write-Output "Modo local: http://127.0.0.1:$HttpPort. Meta, proxy e envio real permanecem desativados."}
    Write-Output 'Para encerrar: Ctrl+C neste inicializador ou scripts/stop-instagram-lab.ps1. Os dados sao preservados.'
    while(-not $applicationProcess.HasExited){[void]$applicationProcess.WaitForExit(1000)}
    if($applicationProcess.ExitCode -ne 0 -and -not(Test-Path -LiteralPath $stopMarker)){throw 'O laboratorio encerrou com erro. Consulte o log local sem compartilhar credenciais.'}
}finally{
    if($applicationProcess -and -not $applicationProcess.HasExited){$applicationProcess.Kill();$applicationProcess.WaitForExit()}
    Restore-LabEnvironment
    $processValues.Clear();$configuration=$null;$validationPassword=$null;$validationEmail=$null;$validationSecret=$null
    if($serverStarted){& (Join-Path $PostgresBin 'pg_ctl.exe') stop -w -m fast -D $dataDirectory}
}
