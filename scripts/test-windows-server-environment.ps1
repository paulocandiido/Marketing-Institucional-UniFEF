param(
    [Parameter(Mandatory=$true)][string]$PackageRoot,
    [string]$PostgresBin='C:\Program Files\PostgreSQL\17\bin',
    [switch]$AsJson
)
$ErrorActionPreference='Stop'
$checks=[Collections.Generic.List[object]]::new()
function Add-Check([string]$Name,[bool]$Passed,[string]$Note){$checks.Add([pscustomobject]@{name=$Name;passed=$Passed;note=$Note})}
Add-Check 'Windows' ([Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT) 'O pacote destina-se ao servidor Windows.'
$javaOk=$false
try{$java=(Get-Command java -ErrorAction Stop).Source;$version=& $java --version 2>&1;$javaOk=$LASTEXITCODE -eq 0 -and @($version|Where-Object{$_ -match '^(openjdk|java) 17(?:\.|\s)'}).Count -gt 0}catch{}
Add-Check 'Java 17' $javaOk 'Somente a versao local foi consultada.'
$postgresOk=$false
try{$version=& (Join-Path $PostgresBin 'postgres.exe') --version 2>&1;$postgresOk=$LASTEXITCODE -eq 0 -and $version -match 'PostgreSQL\) 17\.'}catch{}
Add-Check 'PostgreSQL 17' $postgresOk 'Somente o executavel local foi consultado; nao houve conexao ao banco.'
$manifestOk=$false
try{
    $manifest=Get-Content -LiteralPath (Join-Path $PackageRoot 'manifest.json') -Raw|ConvertFrom-Json
    if($manifest.schemaVersion -eq 1 -and $manifest.files.Count -gt 0){
        $manifestOk=$true
        $root=[IO.Path]::GetFullPath($PackageRoot).TrimEnd('\')+'\'
        foreach($file in $manifest.files){
            $path=[IO.Path]::GetFullPath((Join-Path $root $file.path))
            if(-not $path.StartsWith($root,[StringComparison]::OrdinalIgnoreCase) -or $file.sha256 -notmatch '^[0-9a-fA-F]{64}$' -or
                    -not(Test-Path -LiteralPath $path -PathType Leaf) -or (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash -ine $file.sha256){$manifestOk=$false;break}
        }
        if(-not @($manifest.files|Where-Object{$_.path -ceq 'mkoperation.jar'}).Count){$manifestOk=$false}
    }
}catch{}
Add-Check 'Integridade do pacote' $manifestOk 'SHA-256 dos arquivos listado no manifesto; nenhum JAR foi executado.'
foreach($name in @('MKOP_PUBLIC_ORIGIN','MKOP_DB_URL','MKOP_DB_USERNAME','MKOP_DB_PASSWORD')){
    $value=[Environment]::GetEnvironmentVariable($name,'Process')
    Add-Check $name (-not [string]::IsNullOrWhiteSpace($value)) 'Somente presenca; valor omitido. O perfil Java valida os limites na inicializacao.'
    $value=$null
}
$profile=[Environment]::GetEnvironmentVariable('SPRING_PROFILES_ACTIVE','Process')
Add-Check 'Perfil exclusivo' ($profile -ceq 'windows-server') 'Defina apenas windows-server na conta que executara o servico.'
$mfaValid=$false;$keyBytes=$null
try{
    $value=[Environment]::GetEnvironmentVariable('MKOP_MFA_ENCRYPTION_KEY','Process')
    if($value -cmatch '^[A-Za-z0-9+/]{43}=?$'){
        $encoded=if($value.Length -eq 43){$value+'='}else{$value}
        $keyBytes=[Convert]::FromBase64String($encoded);$mfaValid=$keyBytes.Length -eq 32
    }
}catch{}
finally{if($keyBytes){[Array]::Clear($keyBytes,0,$keyBytes.Length)};$keyBytes=$null;$value=$null;$encoded=$null}
Add-Check 'Chave MFA' $mfaValid 'Exige chave Base64 de 32 bytes; valor omitido, sem gerar ou substituir chaves.'
$reauth=[Environment]::GetEnvironmentVariable('MKOP_REAUTHENTICATION_REQUIRED','Process')
Add-Check 'Confirmacao de identidade' ([string]::IsNullOrWhiteSpace($reauth) -or $reauth -ieq 'true') 'Reautenticacao deve permanecer ativa; adesao pessoal ao segundo fator continua separada.'
$reauth=$null
$unsafeFlags=@('MKOP_META_ENABLED','MKOP_REAL_PUBLISHING_ENABLED','MKOP_SIMULATION_ENABLED','MKOP_SCHEDULER_ENABLED',
    'MKOP_REAL_PUBLISHING_STORIES_ENABLED','MKOP_REAL_PUBLISHING_CAROUSELS_ENABLED','MKOP_REAL_PUBLISHING_SCHEDULING_ENABLED','MKOP_REAL_PUBLISHING_REELS_ENABLED')
$flagsSafe=$true
foreach($name in $unsafeFlags){if([Environment]::GetEnvironmentVariable($name,'Process') -match '^(?i:true|1|yes)$'){$flagsSafe=$false}}
Add-Check 'Efeitos externos desativados' $flagsSafe 'A preparacao Windows ainda nao habilita Meta, envios ou simulacao.'
$report=[pscustomobject]@{preparationReady=(@($checks|Where-Object{-not $_.passed}).Count -eq 0);networkConnectionsOpened=$false;databaseChanged=$false;servicesInstalled=$false;checks=$checks.ToArray()}
if($AsJson){$report|ConvertTo-Json -Depth 5;if($report.preparationReady){exit 0}else{exit 1}}
$report.checks|Select-Object name,passed,note|Format-Table -AutoSize
if($report.preparationReady){Write-Output 'Preparacao local conferida. Banco autenticado, DNS, certificado e proxy HTTPS ainda precisam de teste no servidor definitivo.';exit 0}
else{Write-Output 'Preparacao incompleta: resolva os itens marcados como False. Nenhum servico, porta, banco ou acesso externo foi iniciado.';exit 1}
