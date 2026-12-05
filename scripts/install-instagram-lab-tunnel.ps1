param([ValidateRange(15,180)][int]$TimeoutSeconds=120)

# Prepares the official binary only. Does not run cloudflared, open a tunnel, or change PATH.
$ErrorActionPreference='Stop'
if([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT){throw 'Este preparador destina-se ao Windows amd64.'}
Add-Type -AssemblyName System.Net.Http
$projectRoot=[IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot)).TrimEnd('\')
$localRoot=Join-Path $projectRoot '.local'
$toolsRoot=[IO.Path]::GetFullPath((Join-Path $localRoot 'tools'))
$assetName='cloudflared-windows-amd64.exe'
$targetPath=Join-Path $toolsRoot 'cloudflared.exe'
$temporaryPath=Join-Path $toolsRoot ('.cloudflared-'+[guid]::NewGuid().ToString('N')+'.download')
$releaseApi=[Uri]'https://api.github.com/repos/cloudflare/cloudflared/releases/latest'
$client=$null
$handler=$null

function Stop-OfficialInstaller([string]$Message){
    $failure=[InvalidOperationException]::new($Message)
    $failure.Data['MKOperation.SafeInstallerError']=$true
    throw $failure
}

function Assert-NoFilesystemRedirect([string]$Path){
    $entry=Get-Item -LiteralPath $Path -Force
    # OneDrive placeholders also carry ReparsePoint. Only actual link/junction metadata redirects the path.
    # PowerShell 5.1 exposes Target/LinkType; newer PowerShell/.NET can also expose LinkTarget.
    foreach($propertyName in @('LinkType','LinkTarget','Target')){
        $property=$entry.PSObject.Properties[$propertyName]
        if($null -ne $property){
            foreach($value in @($property.Value)){
                if(-not [string]::IsNullOrWhiteSpace([string]$value)){
                    Stop-OfficialInstaller 'O destino das ferramentas nao pode ser um link ou juncao.'
                }
            }
        }
    }
}

function Copy-BoundedBody($Response,$Destination,[long]$Maximum,$Cancellation){
    $source=$Response.Content.ReadAsStreamAsync().GetAwaiter().GetResult()
    $buffer=New-Object byte[] 65536
    [long]$received=0
    try{
        while(($read=$source.ReadAsync($buffer,0,$buffer.Length,$Cancellation).GetAwaiter().GetResult()) -gt 0){
            $received+=$read
            if($received -gt $Maximum){Stop-OfficialInstaller 'A resposta ultrapassou o limite de tamanho permitido.'}
            $Destination.Write($buffer,0,$read)
        }
        return $received
    }finally{$source.Dispose();[Array]::Clear($buffer,0,$buffer.Length)}
}

function Get-OfficialRelease{
    $deadline=[Threading.CancellationTokenSource]::new()
    $deadline.CancelAfter(30000)
    $request=[Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Get,$releaseApi)
    $request.Headers.Accept.ParseAdd('application/vnd.github+json')
    $response=$null
    $body=[IO.MemoryStream]::new()
    try{
        $response=$client.SendAsync($request,[Net.Http.HttpCompletionOption]::ResponseHeadersRead,$deadline.Token).GetAwaiter().GetResult()
        if([int]$response.StatusCode -ne 200){Stop-OfficialInstaller 'Os metadados oficiais do GitHub estao indisponiveis. Tente novamente mais tarde.'}
        [void](Copy-BoundedBody $response $body 2097152 $deadline.Token)
        return ([Text.Encoding]::UTF8.GetString($body.ToArray())|ConvertFrom-Json)
    }finally{
        if($response){$response.Dispose()}
        $request.Dispose();$body.Dispose();$deadline.Dispose()
    }
}

function Assert-OfficialDownloadUri([Uri]$Address,[string]$ExpectedGithubPath){
    if(-not $Address.IsAbsoluteUri -or $Address.Scheme -ne 'https' -or $Address.Port -ne 443 -or $Address.UserInfo -or $Address.Fragment -or
            @('github.com','release-assets.githubusercontent.com','objects.githubusercontent.com') -notcontains $Address.Host){
        Stop-OfficialInstaller 'O download apontou para um host ou protocolo fora da origem oficial permitida.'
    }
    if($Address.Host -eq 'github.com' -and ($Address.AbsolutePath -cne $ExpectedGithubPath -or $Address.Query)){
        Stop-OfficialInstaller 'O caminho do download nao corresponde ao arquivo oficial esperado.'
    }
}

function Open-OfficialDownload([Uri]$Address,[string]$ExpectedGithubPath,$Cancellation){
    for($redirect=0;$redirect -le 5;$redirect++){
        Assert-OfficialDownloadUri $Address $ExpectedGithubPath
        $request=[Net.Http.HttpRequestMessage]::new([Net.Http.HttpMethod]::Get,$Address)
        $request.Headers.Accept.ParseAdd('application/octet-stream')
        try{$response=$client.SendAsync($request,[Net.Http.HttpCompletionOption]::ResponseHeadersRead,$Cancellation).GetAwaiter().GetResult()}
        finally{$request.Dispose()}
        $status=[int]$response.StatusCode
        if($status -eq 200){return $response}
        try{
            if(@(301,302,303,307,308) -notcontains $status -or $null -eq $response.Headers.Location -or $redirect -eq 5){
                Stop-OfficialInstaller 'O GitHub nao retornou um download valido dentro do limite de redirecionamentos.'
            }
            $Address=[Uri]::new($Address,$response.Headers.Location)
        }finally{$response.Dispose()}
    }
    Stop-OfficialInstaller 'Nao foi possivel obter o arquivo oficial.'
}

try{
    foreach($directory in @($localRoot,$toolsRoot)){
        if(Test-Path -LiteralPath $directory){
            Assert-NoFilesystemRedirect $directory
        }else{New-Item -ItemType Directory -Path $directory|Out-Null}
    }
    $resolvedTools=[IO.Path]::GetFullPath((Resolve-Path -LiteralPath $toolsRoot).ProviderPath).TrimEnd('\')
    if($resolvedTools -ne $toolsRoot -or [IO.Path]::GetDirectoryName($resolvedTools) -ne [IO.Path]::GetFullPath($localRoot)){
        Stop-OfficialInstaller 'O destino das ferramentas nao esta na pasta local esperada do projeto.'
    }
    $handler=[Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect=$false
    $handler.UseCookies=$false
    $handler.UseDefaultCredentials=$false
    $client=[Net.Http.HttpClient]::new($handler)
    $client.Timeout=[TimeSpan]::FromSeconds($TimeoutSeconds)
    $client.DefaultRequestHeaders.UserAgent.ParseAdd('MKOperation-instagram-lab-installer/1.0')
    $release=Get-OfficialRelease
    if($release.draft -or $release.prerelease -or $release.tag_name -isnot [string] -or $release.tag_name -notmatch '^[A-Za-z0-9][A-Za-z0-9._-]{0,100}$'){
        Stop-OfficialInstaller 'A resposta nao corresponde a uma release publica estavel esperada.'
    }
    $assets=@($release.assets|Where-Object{$_.name -is [string] -and $_.name -ceq $assetName})
    if($assets.Count -ne 1 -or $assets[0].state -ne 'uploaded'){Stop-OfficialInstaller 'O arquivo Windows amd64 nao foi encontrado de forma unica na release oficial.'}
    $asset=$assets[0]
    if($asset.digest -isnot [string] -or $asset.digest -notmatch '^sha256:([a-fA-F0-9]{64})$'){
        Stop-OfficialInstaller 'A release nao informou um digest SHA-256 verificavel. Confira os checksums oficiais da Cloudflare antes de preparar o binario; nenhuma verificacao sera ignorada.'
    }
    $expectedHash=$Matches[1].ToLowerInvariant()
    [long]$expectedSize=0
    if(-not [long]::TryParse([string]$asset.size,[ref]$expectedSize) -or $expectedSize -le 0 -or $expectedSize -gt 157286400){
        Stop-OfficialInstaller 'O tamanho informado para o arquivo oficial e invalido.'
    }
    if($asset.browser_download_url -isnot [string]){Stop-OfficialInstaller 'A release nao informou um endereco de download valido.'}
    $downloadAddress=[Uri]::new($asset.browser_download_url,[UriKind]::Absolute)
    $expectedPath='/cloudflare/cloudflared/releases/download/'+[Uri]::EscapeDataString([string]$release.tag_name)+'/'+$assetName
    if($downloadAddress.Host -ne 'github.com'){Stop-OfficialInstaller 'A release nao indicou o endereco oficial esperado do GitHub.'}
    Assert-OfficialDownloadUri $downloadAddress $expectedPath
    if(Test-Path -LiteralPath $targetPath){
        Assert-NoFilesystemRedirect $targetPath
        $existingHash=(Get-FileHash -LiteralPath $targetPath -Algorithm SHA256).Hash.ToLowerInvariant()
        if($existingHash -ceq $expectedHash -and (Get-Item -LiteralPath $targetPath).Length -eq $expectedSize){
            Write-Output 'O binario existente corresponde ao digest oficial da release atual. Nenhum tunel foi iniciado.'
            return
        }
    }
    $downloadDeadline=[Threading.CancellationTokenSource]::new()
    $downloadDeadline.CancelAfter($TimeoutSeconds*1000)
    $downloadResponse=$null
    $destination=$null
    try{
        $downloadResponse=Open-OfficialDownload $downloadAddress $expectedPath $downloadDeadline.Token
        if($null -ne $downloadResponse.Content.Headers.ContentLength -and $downloadResponse.Content.Headers.ContentLength -ne $expectedSize){
            Stop-OfficialInstaller 'O tamanho anunciado pelo download diverge dos metadados oficiais.'
        }
        $destination=[IO.File]::Open($temporaryPath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
        $actualSize=Copy-BoundedBody $downloadResponse $destination $expectedSize $downloadDeadline.Token
        if($actualSize -ne $expectedSize){Stop-OfficialInstaller 'O download foi interrompido antes do tamanho esperado.'}
    }finally{
        if($destination){$destination.Dispose()}
        if($downloadResponse){$downloadResponse.Dispose()}
        $downloadDeadline.Dispose()
    }
    $actualHash=(Get-FileHash -LiteralPath $temporaryPath -Algorithm SHA256).Hash.ToLowerInvariant()
    if($actualHash -cne $expectedHash){Stop-OfficialInstaller 'O SHA-256 do arquivo divergiu do digest oficial. O binario nao foi instalado.'}
    if(Test-Path -LiteralPath $targetPath){
        $backupPath=Join-Path $toolsRoot ('cloudflared.previous-'+[guid]::NewGuid().ToString('N')+'.exe')
        [IO.File]::Replace($temporaryPath,$targetPath,$backupPath)
    }else{Move-Item -LiteralPath $temporaryPath -Destination $targetPath}
    Write-Output ('Binario oficial verificado e preparado em '+$targetPath)
    Write-Output ('Release: '+$release.tag_name+'; SHA-256: '+$expectedHash)
    Write-Output 'Nenhum tunel foi aberto, nenhum executavel foi iniciado e o PATH foi preservado.'
}catch{
    # Do not print redirect URLs or arbitrary upstream response bodies.
    $failure=$_.Exception
    while($null -ne $failure -and -not $failure.Data.Contains('MKOperation.SafeInstallerError')){$failure=$failure.InnerException}
    if($failure){throw ('Nao foi possivel preparar o cloudflared oficial: '+$failure.Message)}
    throw 'Nao foi possivel preparar o cloudflared oficial. Falha de comunicacao ou gravacao; tente novamente e confira a release oficial, sem ignorar a verificacao SHA-256.'
}finally{
    if($client){$client.Dispose()}elseif($handler){$handler.Dispose()}
    if(Test-Path -LiteralPath $temporaryPath){Remove-Item -LiteralPath $temporaryPath -Force}
}
