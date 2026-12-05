param(
    [string]$PostgresBin='C:\Program Files\PostgreSQL\17\bin',
    [int]$HttpPort=8088,
    [ValidatePattern('^(demo|qa-[a-z0-9]+)$')][string]$Instance='demo',
    [switch]$SkipBuild
)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$demoRoot=Join-Path $projectRoot ('.local/'+$Instance)
$databaseName=if($Instance -eq 'demo'){'mkoperation_demo'}else{'mkoperation_demo_'+$Instance.Replace('-','')}
$dataDirectory=Join-Path $demoRoot 'data'
$serverStarted=$false
$applicationProcess=$null
$savedVariables=@{}
foreach($name in @('MKOP_DEMO_DB_URL','MKOP_DEMO_HTTP_PORT','MKOP_MFA_ENCRYPTION_KEY')){$savedVariables[$name]=[Environment]::GetEnvironmentVariable($name,'Process')}
try {
    if($HttpPort -lt 1024 -or $HttpPort -gt 65535){throw 'Porta HTTP invalida.'}
    $httpProbe=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,$HttpPort)
    try{$httpProbe.Start()}finally{$httpProbe.Stop()}
    if(-not $SkipBuild){Push-Location $projectRoot;try{& .\mvnw.cmd -q -DskipTests package;if($LASTEXITCODE -ne 0){throw 'A compilacao falhou.'}}finally{Pop-Location}}
    $postgresVersion=& (Join-Path $PostgresBin 'postgres.exe') --version
    if($LASTEXITCODE -ne 0 -or $postgresVersion -notmatch 'PostgreSQL\) 17\.') {throw 'Use PostgreSQL 17.'}
    New-Item -ItemType Directory -Path $demoRoot -Force|Out-Null
    . (Join-Path $PSScriptRoot 'local-mfa-key.ps1')
    $env:MKOP_MFA_ENCRYPTION_KEY=Get-LocalMfaKey $demoRoot
    $stopMarker=Join-Path $demoRoot 'stop.requested'
    if(Test-Path -LiteralPath $stopMarker){Remove-Item -LiteralPath $stopMarker}
    if(-not(Test-Path -LiteralPath (Join-Path $dataDirectory 'PG_VERSION'))){
        $initOutput=& (Join-Path $PostgresBin 'initdb.exe') -D $dataDirectory -U codex_demo --auth=trust --encoding=UTF8 --locale=C 2>&1
        if($LASTEXITCODE -ne 0){throw 'Nao foi possivel criar o cluster local isolado.'}
    }
    & (Join-Path $PostgresBin 'pg_ctl.exe') status -D $dataDirectory *> $null
    if($LASTEXITCODE -eq 0){throw 'O cluster desta demonstracao ja esta em execucao. Encerre a instancia anterior antes de abrir outra.'}
    $probe=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0);$probe.Start();$databasePort=$probe.LocalEndpoint.Port;$probe.Stop()
    $startArguments=@('start','-w','-D',('"'+$dataDirectory+'"'),'-l',('"'+(Join-Path $demoRoot 'postgres.log')+'"'),'-o',('"-h 127.0.0.1 -p '+$databasePort+' -c max_connections=20"'))
    $control=Start-Process -FilePath (Join-Path $PostgresBin 'pg_ctl.exe') -ArgumentList $startArguments -WindowStyle Hidden -PassThru
    $control.WaitForExit();if($control.ExitCode -ne 0){throw 'Nao foi possivel iniciar o cluster local.'};$serverStarted=$true
    $exists=& (Join-Path $PostgresBin 'psql.exe') --host=127.0.0.1 --port=$databasePort --username=codex_demo --no-password --dbname=postgres -At -c "SELECT 1 FROM pg_database WHERE datname='$databaseName'"
    if($LASTEXITCODE -ne 0){throw 'Nao foi possivel verificar o banco local.'}
    if($exists -ne '1'){& (Join-Path $PostgresBin 'createdb.exe') --host=127.0.0.1 --port=$databasePort --username=codex_demo --no-password $databaseName;if($LASTEXITCODE -ne 0){throw 'Nao foi possivel criar o banco local.'}}
    $env:MKOP_DEMO_DB_URL="jdbc:postgresql://127.0.0.1:$databasePort/$databaseName"
    $env:MKOP_DEMO_HTTP_PORT=[string]$HttpPort
    Write-Output "MKOperation local: http://127.0.0.1:$HttpPort"
    Write-Output 'Use a tela de primeiro acesso. Para encerrar, pressione Ctrl+C ou execute scripts/stop-local-demo.ps1.'
    $sourceJarPath=Join-Path $projectRoot 'target/mkoperation-0.0.1-SNAPSHOT.jar'
    $jarPath=Join-Path $demoRoot 'application.jar'
    Copy-Item -LiteralPath $sourceJarPath -Destination $jarPath -Force
    $staticUri=([Uri]::new((Join-Path $projectRoot 'src/main/resources/static/') )).AbsoluteUri.TrimEnd('/')+'/'
    $applicationProcess=Start-Process -FilePath (Get-Command java).Source -ArgumentList @('-jar',('"'+$jarPath+'"'),'--spring.profiles.active=local-demo',("--server.port=$HttpPort"),("--mkoperation.local.instance=$Instance"),('"--spring.web.resources.static-locations='+$staticUri+'"')) -WindowStyle Hidden -PassThru -RedirectStandardOutput (Join-Path $demoRoot 'application.log') -RedirectStandardError (Join-Path $demoRoot 'application-error.log')
    @{applicationPid=$applicationProcess.Id;instance=$Instance;port=$HttpPort;url="http://127.0.0.1:$HttpPort"}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $demoRoot 'runtime.json') -Encoding utf8
    while(-not $applicationProcess.HasExited){[void]$applicationProcess.WaitForExit(1000)}
    if($applicationProcess.ExitCode -ne 0 -and -not(Test-Path -LiteralPath $stopMarker)){throw "A aplicacao encerrou com erro. Consulte .local/$Instance/application.log."}
} finally {
    if($applicationProcess -and -not $applicationProcess.HasExited){$applicationProcess.Kill();$applicationProcess.WaitForExit()}
    foreach($name in $savedVariables.Keys){[Environment]::SetEnvironmentVariable($name,$savedVariables[$name],'Process')}
    if($serverStarted){& (Join-Path $PostgresBin 'pg_ctl.exe') stop -w -m fast -D $dataDirectory}
}
