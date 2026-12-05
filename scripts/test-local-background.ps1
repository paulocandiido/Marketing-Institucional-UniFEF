# Offline synthetic checks: never registers tasks, connects to a server or opens a database.
param()
$ErrorActionPreference='Stop'
$qaParent=[IO.Path]::GetFullPath((Join-Path (Split-Path -Parent $PSScriptRoot) '.local'))
$fixture=Join-Path $qaParent ('qa-background '+[char]0x00E1+' '+[guid]::NewGuid().ToString('N'))
$hostPath=Join-Path $env:SystemRoot 'System32/wscript.exe'
$checks=0
function Assert-Background([bool]$Condition,[string]$Message){if(-not $Condition){throw $Message};$script:checks++}
function Invoke-BackgroundFixture([string]$Arguments){
    $process=Start-Process -FilePath $hostPath -ArgumentList ('//B //Nologo "'+(Join-Path $fixture 'run-local-background.wsf')+'" '+$Arguments) -WindowStyle Hidden -PassThru
    try{
        if(-not $process.WaitForExit(20000)){$process.Kill();throw 'A rotina sintetica nao terminou.'}
        $process.Refresh()
        return $process.ExitCode
    }finally{$process.Dispose()}
}
try{
    New-Item -ItemType Directory -Path $fixture|Out-Null
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'run-local-background.wsf') -Destination $fixture
    $monitor=@'
param([string]$Instance)
$Instance|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'monitor.txt') -Encoding ascii
exit 7
'@
    $backup=@'
param([string]$Instance,[switch]$VerifyRestore)
($Instance+':'+$VerifyRestore.IsPresent)|Set-Content -LiteralPath (Join-Path $PSScriptRoot 'backup.txt') -Encoding ascii
exit 0
'@
    $monitor|Set-Content -LiteralPath (Join-Path $fixture 'check-local-availability.ps1') -Encoding ascii
    $backup|Set-Content -LiteralPath (Join-Path $fixture 'run-maintenance-backup.ps1') -Encoding ascii
    Assert-Background ((Invoke-BackgroundFixture 'monitor demo') -eq 7) 'Falha do monitor foi perdida.'
    Assert-Background ((Get-Content -LiteralPath (Join-Path $fixture 'monitor.txt') -Raw).Trim() -ceq 'demo') 'Instancia do monitor divergente.'
    Assert-Background ((Invoke-BackgroundFixture 'backup instagram-lab') -eq 0) 'Backup sintetico nao concluiu.'
    Assert-Background ((Get-Content -LiteralPath (Join-Path $fixture 'backup.txt') -Raw).Trim() -ceq 'instagram-lab:True') 'Backup precisa preservar a instancia e a verificacao de restauracao.'
    foreach($invalid in @('','monitor','other demo','monitor other','monitor demo extra','monitor "demo;exit 0"')){
        Assert-Background ((Invoke-BackgroundFixture $invalid) -eq 2) 'Argumento inesperado foi aceito.'
    }
    Remove-Item -LiteralPath (Join-Path $fixture 'check-local-availability.ps1')
    Assert-Background ((Invoke-BackgroundFixture 'monitor demo') -eq 3) 'Arquivo ausente nao foi recusado.'
    Write-Output ($checks.ToString()+' verificacoes sinteticas aprovadas; nenhum banco, tarefa ou servico alterado.')
}finally{
    $resolved=[IO.Path]::GetFullPath($fixture)
    if([IO.Path]::GetDirectoryName($resolved) -cne $qaParent -or [IO.Path]::GetFileName($resolved) -notmatch '^qa-background . [a-f0-9]{32}$'){throw 'Limpeza da pasta de teste recusada.'}
    if(Test-Path -LiteralPath $resolved){Remove-Item -LiteralPath $resolved -Recurse -Force}
}
