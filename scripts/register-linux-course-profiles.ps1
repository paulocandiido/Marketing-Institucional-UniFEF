param([switch]$RenderSql, [switch]$UpdateApplication, [switch]$CheckSshKey)
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$catalogFile = Join-Path $project 'src/main/resources/unifef-course-instagram.properties'
$catalog = [ordered]@{}
foreach ($line in (Get-Content -LiteralPath $catalogFile -Encoding UTF8)) {
    if ($line -cnotmatch '^([a-z0-9._]{1,30})=([\p{L} -]{1,150})$') { throw 'Entrada de catalogo invalida.' }
    if ($catalog.Contains($Matches[1]) -or $catalog.Values -contains $Matches[2]) { throw 'Cadastro duplicado na lista.' }
    $catalog.Add($Matches[1], $Matches[2])
}
if ($catalog.Count -ne 27) { throw 'A lista desta inclusao deve conter os 27 perfis conferidos.' }
$sqlFile = Join-Path $project 'deployment/linux/register-unifef-course-profiles.sql'
$sql = "\set catalog '" + ($catalog | ConvertTo-Json -Compress) + "'`n" + (Get-Content -LiteralPath $sqlFile -Encoding UTF8 -Raw)
if ($RenderSql) { return $sql }

$access = Join-Path $project '.local/vps-access'
$hostsFile = Join-Path $access 'known_hosts'
$hostKey = @(& ssh-keygen -lf $hostsFile -E sha256)
if ($LASTEXITCODE -ne 0 -or $hostKey.Count -ne 1 -or ($hostKey[0] -split '\s+')[1] -cne 'SHA256:Yh/CDQWKO4PBceSi74IFx47X6Br9KpP/mLFJw8ECyz4') { throw 'Identidade da VPS divergente.' }
. (Join-Path $PSScriptRoot 'vps-ssh-options.ps1')
$options = Get-UniFefSshOptions -HostsFile $hostsFile -AccessDirectory $access
if ($CheckSshKey) {
    $keyOption = [array]::IndexOf($options, '-i')
    if ($keyOption -lt 0) { throw 'Nao ha uma chave administrativa configurada para conferir.' }
    $keyFile = $options[$keyOption + 1]
    Write-Host 'Teste local da chave. Digite a frase que protege a chave quando aparecer Enter passphrase.'
    $publicKey = @(& ssh-keygen -y -f $keyFile)
    if ($LASTEXITCODE -ne 0 -or $publicKey.Count -ne 1) { throw 'A chave nao foi desbloqueada no PC. Cadastro e atualizacao aguardam.' }
    $derived = $publicKey[0].Trim() -split '\s+'
    $expected = (Get-Content -LiteralPath ($keyFile + '.pub') -Raw).Trim() -split '\s+'
    if ($derived.Count -lt 2 -or $expected.Count -lt 2 -or $derived[0] -cne $expected[0] -or $derived[1] -cne $expected[1]) {
        throw 'A chave desbloqueada difere da chave publica cadastrada para esta VPS.'
    }
    Write-Host 'Chave conferida no PC. Nos proximos prompts SSH e SCP, use a mesma frase.'
}
$remote = 'test "$(hostname -s)" = vps73354 && grep -Fxq MKOP_DB_URL=jdbc:postgresql://127.0.0.1:5432/mkoperation_staging /etc/unifef-comunica/runtime.env && systemctl is-active --quiet unifef-comunica && flock -n /var/lib/unifef-deployment/.instagram-test.lock runuser -u postgres -- /usr/lib/postgresql/17/bin/psql -X -qAt -w -h /var/run/postgresql -p 5432 -d mkoperation_staging -f -'
Write-Host 'Cadastro dos 27 perfis oficiais. Informe a frase da chave somente no prompt SSH.'
$previousEncoding = $OutputEncoding
try {
    $OutputEncoding = New-Object Text.UTF8Encoding($false)
    $output = @($sql | & ssh @options -T root@179.188.193.35 $remote)
    if ($LASTEXITCODE -eq 255) { throw 'SSH nao confirmou o cadastro. Se apareceu Permission denied (publickey), confira a frase da chave administrativa no PC.' }
    if ($LASTEXITCODE -ne 0) { throw 'Cadastro nao confirmado. Repetir este roteiro preserva perfis existentes.' }
} finally { $OutputEncoding = $previousEncoding }
$receipt = ($output -join "`n") | ConvertFrom-Json
$records = @($receipt.profiles.PSObject.Properties)
if ($receipt.database -cne 'mkoperation_staging' -or $records.Count -ne $catalog.Count -or
    @(Compare-Object @($catalog.Keys) @($records.Name) -CaseSensitive).Count -ne 0 -or
    $receipt.created -ne @($records | Where-Object Value -eq 'novo').Count -or
    $receipt.existing -ne @($records | Where-Object Value -eq 'existente').Count) { throw 'Comprovante de cadastro divergente.' }
$receipt | Add-Member -NotePropertyName completedAtUtc -NotePropertyValue ([DateTime]::UtcNow.ToString('o'))
$receipt | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $access 'course-profiles-receipt.json') -Encoding UTF8
foreach ($record in $records) { Write-Host ($catalog[$record.Name] + ' - @' + $record.Name + ' - ' + $record.Value) }
if ($receipt.created + $receipt.existing -ne $catalog.Count) { throw 'Cadastro parcial. Confira os cursos sinalizados acima.' }
Write-Host ('Incluidos: ' + $receipt.created + '. Ja cadastrados: ' + $receipt.existing + '.')
Write-Output 'UNIFEF_COURSE_PROFILES_REGISTERED_OK'
if ($UpdateApplication) {
    & (Join-Path $PSScriptRoot 'update-linux-application.ps1')
}
