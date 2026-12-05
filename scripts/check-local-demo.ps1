param([switch]$Json)

# Read-only checks. Never starts services, decrypts secrets or sends a publication.
$ErrorActionPreference='Stop'
$workspace=Split-Path -Parent $PSScriptRoot
$checks=[Collections.Generic.List[object]]::new()
function Add-Check([string]$Name,[bool]$Ok,[string]$Detail) {
    $checks.Add([pscustomobject]@{check=$Name;state=$(if($Ok){'OK'}else{'ATENCAO'});detail=$Detail})
}
function Read-LocalHttp([int]$Port,[string]$Path) {
    $request=[Net.HttpWebRequest]::Create(('http://127.0.0.1:'+$Port+$Path))
    $request.AllowAutoRedirect=$false
    $request.Timeout=5000
    $request.ReadWriteTimeout=5000
    $request.Proxy=$null
    $response=$null
    try {
        try {$response=$request.GetResponse()}
        catch [Net.WebException] {if(-not $_.Exception.Response){throw};$response=$_.Exception.Response}
        $status=[int]$response.StatusCode
        $body=$null
        if($status -eq 200 -and $Path -eq '/api/runtime') {
            $reader=[IO.StreamReader]::new($response.GetResponseStream())
            try {$body=$reader.ReadToEnd()|ConvertFrom-Json}finally{$reader.Dispose()}
        }
        return [pscustomobject]@{status=$status;body=$body}
    } finally {if($response){$response.Dispose()}}
}

try {
    $runtime=Get-Content -LiteralPath (Join-Path $workspace '.local/demo/runtime.json') -Raw|ConvertFrom-Json
    $port=[int]$runtime.port
    if($runtime.instance -cne 'demo' -or $port -lt 1024 -or $port -gt 65535){throw 'Instancia invalida.'}
    $response=Read-LocalHttp $port '/api/runtime'
    $safe=$response.status -eq 200 -and $response.body.localDemo -is [bool] -and $response.body.localDemo -and $response.body.simulationEnabled -is [bool] -and $response.body.simulationEnabled
    Add-Check 'Demonstracao' $safe $(if($safe){'Disponivel em modo local de simulacao.'}else{'Modo local de simulacao nao confirmado.'})
    $setupDone=$safe -and $response.body.needsSetup -is [bool] -and -not $response.body.needsSetup
    Add-Check 'Primeiro acesso' $setupDone $(if($setupDone){'Contas existentes; nenhum cadastro foi alterado.'}else{'Conferir inicializacao e tela de primeiro acesso.'})
    $protected=$true
    foreach($path in @('/api/workspace/publications','/api/me/security','/api/operations/health')) {
        if((Read-LocalHttp $port $path).status -ne 401){$protected=$false}
    }
    Add-Check 'Acesso anonimo' $protected $(if($protected){'As tres APIs verificadas exigem login.'}else{'Uma API nao retornou o bloqueio esperado (401).'})
} catch {Add-Check 'Disponibilidade' $false 'Nao foi possivel conferir a demonstracao. Execute scripts/start-local-demo.ps1 e aguarde.'}

try {
    $prepared=Join-Path $workspace 'target/mkoperation-0.0.1-SNAPSHOT.jar'
    $deployed=Join-Path $workspace '.local/demo/application.jar'
    $same=(Get-FileHash -LiteralPath $prepared -Algorithm SHA256).Hash -ceq (Get-FileHash -LiteralPath $deployed -Algorithm SHA256).Hash
    Add-Check 'Pacote local' $same $(if($same){'Copia local igual ao JAR preparado; nao substitui a execucao dos testes.'}else{'Pacote preparado e copia local diferem; revisar antes de atualizar.'})
} catch {Add-Check 'Pacote local' $false 'JAR preparado ou copia local nao encontrado.'}

try {
    $base=Join-Path $workspace '.local/maintenance/demo'
    $status=Get-Content -LiteralPath (Join-Path $base 'status.json') -Raw|ConvertFrom-Json
    # PowerShell 7 may deserialize ISO timestamps as DateTime; preserve its UTC kind.
    $last=[DateTimeOffset]$status.lastSuccess
    $age=([DateTimeOffset]::UtcNow-$last).TotalHours
    $recent=$status.databaseName -ceq 'mkoperation_demo' -and $status.state -ceq 'OK' -and $status.restoreVerified -is [bool] -and $status.restoreVerified -and $age -ge 0 -and $age -le 26
    Add-Check 'Backup recente' $recent $(if($recent){'Ultimo backup restaurado e conferido ha menos de 26 horas.'}else{'Backup atrasado, falho ou sem restauracao conferida. Execute a manutencao com -VerifyRestore.'})
    $backup=Get-ChildItem -LiteralPath $base -Directory|Where-Object{$_.Name -match '^backup-[0-9]{8}-[0-9]{6}-[a-f0-9]{32}$'}|Sort-Object Name -Descending|Select-Object -First 1
    if(-not $backup){throw 'Backup ausente.'}
    $manifest=Get-Content -LiteralPath (Join-Path $backup.FullName 'manifest.json') -Raw|ConvertFrom-Json
    $integrity=$manifest.databaseName -ceq 'mkoperation_demo' -and $manifest.format -ceq 'CUDBK001-DPAPI' -and $manifest.restoreVerified -is [bool] -and $manifest.restoreVerified
    if((Get-FileHash -LiteralPath (Join-Path $backup.FullName 'database.dump.dpapi') -Algorithm SHA256).Hash -cne $manifest.dumpSha256){$integrity=$false}
    # Only hashes of protected snapshots are read; never import/decrypt key files.
    foreach($pair in @(@('mfaSha256','mfa-key.dpapi.xml'),@('vaultSha256','vault.dpapi.xml'))) {
        $expected=$manifest.($pair[0])
        $file=Join-Path $backup.FullName $pair[1]
        if($expected){if((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -cne $expected){$integrity=$false}}
        elseif(Test-Path -LiteralPath $file){$integrity=$false}
    }
    if((Test-Path -LiteralPath (Join-Path $workspace '.local/demo/mfa-key.xml')) -and -not $manifest.mfaSha256){$integrity=$false}
    Add-Check 'Integridade do backup' $integrity $(if($integrity){'Arquivo cifrado e snapshots de chaves conferem com o manifesto.'}else{'Backup ou chave protegida diverge. Preserve os arquivos e refaca a manutencao.'})
} catch {Add-Check 'Integridade do backup' $false 'Nao foi possivel conferir os arquivos do backup local.'}

foreach($name in @('Central UNIFEF - Backup demo','UniFEF Comunica - Disponibilidade demo')) {
    try {
        $task=Get-ScheduledTask -TaskName $name -ErrorAction Stop
        $info=$task|Get-ScheduledTaskInfo -ErrorAction Stop
        $running=$task.State.ToString() -eq 'Running'
        $ok=$task.State.ToString() -eq 'Ready' -and $info.LastTaskResult -eq 0 -and -not $task.Settings.DisallowStartIfOnBatteries -and -not $task.Settings.StopIfGoingOnBatteries
        Add-Check $name $ok $(if($running){'Em execucao; conferir o resultado quando terminar.'}elseif($ok){'Habilitada, ultima execucao sem erro e permitida na bateria.'}else{'Conferir tarefa, ultima execucao e condicoes de energia no Agendador.'})
    } catch {Add-Check $name $false 'Tarefa ausente ou sem permissao de consulta neste Windows.'}
}

$attention=@($checks|Where-Object{$_.state -ne 'OK'}).Count
if($Json) {
    [pscustomobject]@{checkedAt=[DateTimeOffset]::UtcNow.ToString('o');scope='LOCAL_DEMO_ONLY';ok=($attention -eq 0);checks=$checks.ToArray();externalBackupChecked=$false;institutionalReleaseChecked=$false}|ConvertTo-Json -Depth 5
} else {
    Write-Output 'UniFEF Comunica - verificacao local'
    foreach($check in $checks){Write-Output ('['+$check.state+'] '+$check.check+': '+$check.detail)}
    Write-Output 'Nao comprova backup externo nem liberacao institucional. Nao altera bancos, contas ou configuracoes.'
}
if($attention){exit 1}
