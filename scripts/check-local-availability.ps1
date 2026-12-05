param([ValidateSet('demo','instagram-lab')][string]$Instance='demo')
$ErrorActionPreference='Stop'
$workspace=Split-Path -Parent $PSScriptRoot
$folder=Join-Path $workspace ('.local/monitoring/'+$Instance);New-Item -ItemType Directory -Path $folder -Force|Out-Null
$state='UNAVAILABLE'
try{
    $runtime=Get-Content -LiteralPath (Join-Path $workspace ('.local/'+$Instance+'/runtime.json')) -Raw|ConvertFrom-Json
    if($runtime.instance -cne $Instance){throw 'Instancia divergente.'}
    $port=[int]$runtime.port;if($port -lt 1024 -or $port -gt 65535){throw 'Porta invalida.'}
    $response=Invoke-WebRequest -UseBasicParsing -Uri ('http://127.0.0.1:'+$port+'/api/runtime') -TimeoutSec 10 -MaximumRedirection 0
    $body=$response.Content|ConvertFrom-Json
    $demoExpected=$Instance -eq 'demo'
    if($response.StatusCode -eq 200 -and $body.localDemo -is [bool] -and $body.localDemo -eq $demoExpected -and $body.simulationEnabled -is [bool] -and $body.simulationEnabled -eq $demoExpected -and $body.needsSetup -is [bool]){$state='AVAILABLE'}
}catch{# Keep operational output free of response bodies, URLs and credentials.
}
@{instance=$Instance;state=$state;checkedAt=[DateTime]::UtcNow.ToString('o')}|ConvertTo-Json|Set-Content -LiteralPath (Join-Path $folder 'status.json') -Encoding UTF8
Write-Output ($Instance+': '+$state)
if($state -ne 'AVAILABLE'){exit 1}
