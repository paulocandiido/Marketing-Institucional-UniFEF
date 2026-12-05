param(
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\17\bin',
    [ValidatePattern('^[A-Za-z0-9_,]*$')][string]$Tests=''
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$temporaryRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$clusterDirectory = Join-Path $temporaryRoot ('mkoperation-postgres-test-' + [guid]::NewGuid().ToString('N'))
$dataDirectory = Join-Path $clusterDirectory 'data'
$logPath = Join-Path $clusterDirectory 'postgres.log'
$serverStarted = $false
$testExitCode = 1
$savedVariables = @{}
foreach ($variableName in @('MKOP_TEST_DB_URL', 'MKOP_TEST_DB_USERNAME', 'MKOP_TEST_DB_PASSWORD')) {
    $savedVariables[$variableName] = [Environment]::GetEnvironmentVariable($variableName, 'Process')
}

try {
    $postgresVersion = & (Join-Path $PostgresBin 'postgres.exe') --version
    if ($LASTEXITCODE -ne 0 -or $postgresVersion -notmatch 'PostgreSQL\) 17\.') {
        throw 'O script exige os binarios do PostgreSQL 17.'
    }
    New-Item -ItemType Directory -Path $clusterDirectory | Out-Null
    $initOutput = & (Join-Path $PostgresBin 'initdb.exe') -D $dataDirectory -U codex_test --auth=trust --encoding=UTF8 --locale=C 2>&1
    if ($LASTEXITCODE -ne 0) { throw 'Nao foi possivel inicializar o cluster temporario.' }

    $portProbe = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback, 0)
    $portProbe.Start()
    $testPort = $portProbe.LocalEndpoint.Port
    $portProbe.Stop()
    $startArguments = @('start', '-w', '-D', ('"' + $dataDirectory + '"'), '-l', ('"' + $logPath + '"'),
        '-o', ('"-h 127.0.0.1 -p ' + $testPort + ' -c fsync=off -c max_connections=20"'))
    $serverProcess = Start-Process -FilePath (Join-Path $PostgresBin 'pg_ctl.exe') -ArgumentList $startArguments -WindowStyle Hidden -PassThru
    # Wait for pg_ctl itself; -Wait also waits for the long-lived postgres child.
    $serverProcess.WaitForExit()
    if ($serverProcess.ExitCode -ne 0) { throw 'Nao foi possivel iniciar o PostgreSQL temporario.' }
    $serverStarted = $true
    & (Join-Path $PostgresBin 'createdb.exe') --host=127.0.0.1 --port=$testPort --username=codex_test --no-password mkoperation_test
    if ($LASTEXITCODE -ne 0) { throw 'Nao foi possivel criar o banco de testes isolado.' }

    $env:MKOP_TEST_DB_URL = "jdbc:postgresql://127.0.0.1:$testPort/mkoperation_test"
    $env:MKOP_TEST_DB_USERNAME = 'codex_test'
    $env:MKOP_TEST_DB_PASSWORD = ''
    Push-Location $projectRoot
    try {
        $mavenArguments=@('-B','-ntp','verify')
        if($Tests){$mavenArguments+=('-Dtest='+$Tests)}
        & .\mvnw.cmd @mavenArguments
        $testExitCode = $LASTEXITCODE
    } finally {
        Pop-Location
    }
} finally {
    foreach ($variableName in $savedVariables.Keys) {
        [Environment]::SetEnvironmentVariable($variableName, $savedVariables[$variableName], 'Process')
    }
    $safeToRemove = -not $serverStarted
    if ($serverStarted) {
        & (Join-Path $PostgresBin 'pg_ctl.exe') stop -w -m fast -D $dataDirectory
        $safeToRemove = $LASTEXITCODE -eq 0
    }
    if ($safeToRemove -and (Test-Path -LiteralPath $clusterDirectory)) {
        $resolvedClusterPath = (Resolve-Path -LiteralPath $clusterDirectory).ProviderPath.TrimEnd('\')
        if ([IO.Path]::GetDirectoryName($resolvedClusterPath) -ne $temporaryRoot -or
            [IO.Path]::GetFileName($resolvedClusterPath) -notmatch '^mkoperation-postgres-test-[0-9a-f]{32}$') {
            throw 'Limpeza recusada: caminho temporario inesperado.'
        }
        Remove-Item -LiteralPath $resolvedClusterPath -Recurse -Force
    } elseif ($serverStarted) {
        Write-Warning 'O cluster temporario nao foi removido porque sua parada nao foi confirmada.'
        $testExitCode = 1
    }
}
exit $testExitCode
