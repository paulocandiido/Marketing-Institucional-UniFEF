param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$area=Join-Path $root ('.local/native-ssh-command-test-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $area -Force|Out-Null
$python=Join-Path $env:LOCALAPPDATA 'Python/bin/python.exe'
if(-not(Test-Path -LiteralPath $python)){throw 'Python local necessario para conferir a passagem real de argumentos.'}
$capture=Join-Path $area 'capture.py'
[IO.File]::WriteAllText($capture,'import json,pathlib,sys;pathlib.Path(sys.argv[1]).write_text(json.dumps(sys.argv[2:]),encoding="utf-8")',[Text.UTF8Encoding]::new($false))
$source=Get-Content -LiteralPath (Join-Path $PSScriptRoot 'harden-linux-vps.ps1') -Raw
$match=[regex]::Match($source,'(?m)^\$proofCommand=''([^'']+)''\r?$')
if(-not $match.Success){throw 'Comando de prova nao identificado.'}
$command=$match.Groups[1].Value
if($command -cne 'id -u'){throw 'Comando de prova nao e a consulta de identidade permitida.'}
$output=Join-Path $area 'argv.json'
& $python $capture $output $command
if($LASTEXITCODE -ne 0){throw 'Captura de argumentos falhou.'}
$arguments=ConvertFrom-Json -InputObject ([IO.File]::ReadAllText($output))
if($arguments.Count -ne 1 -or $arguments[0] -cne 'id -u'){throw 'Consulta por chave foi alterada na fronteira do executavel nativo.'}
$cases=1
if($PSVersionTable.PSVersion.Major -eq 5){
    $old='test "$(id -u)" = 0 && printf "UNIFEF_ADMIN_KEY_LOGIN_OK\n"'
    & $python $capture $output $old
    if($LASTEXITCODE -ne 0){throw 'Reproducao local falhou.'}
    $arguments=ConvertFrom-Json -InputObject ([IO.File]::ReadAllText($output))
    $received=$arguments -join ' '
    if($received -ceq $old -or $received.Contains('"') -or -not $received.Contains('printf UNIFEF_ADMIN_KEY_LOGIN_OK')){throw 'Falha anterior de quoting nao foi reproduzida no PowerShell 5.1.'}
    $cases++
}
Write-Output ('WINDOWS_NATIVE_SSH_COMMAND_TESTS_OK: '+$cases)
