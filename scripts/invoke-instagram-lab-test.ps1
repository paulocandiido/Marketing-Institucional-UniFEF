param(
    [Parameter(Mandatory=$true,ParameterSetName='Course')][ValidatePattern('^[a-z0-9._]{1,30}$')][string]$CourseUsername,
    [Parameter(Mandatory=$true,ParameterSetName='Institutional')][ValidatePattern('^[a-z0-9._]{1,30}$')][string]$InstitutionalUsername,
    [ValidateSet('POST','STORY','CAROUSEL','REEL')][string]$Format='POST',
    [switch]$Schedule,
    [switch]$Publish,
    [switch]$CheckApprovalGuard
)
$ErrorActionPreference='Stop'
if($InstitutionalUsername -and ($Format -ne 'POST' -or $Schedule)){throw 'O roteiro institucional atual permanece limitado ao Post imediato ja aprovado.'}
if($Schedule -and $Format -ne 'POST'){throw 'O roteiro de agendamento autorizado usa somente Post.'}
if($CheckApprovalGuard -and ($Publish -or -not $InstitutionalUsername)){throw 'Use -CheckApprovalGuard somente no preparo institucional, sem -Publish.'}
Add-Type -AssemblyName System.Net.Http
$projectRoot=Split-Path -Parent $PSScriptRoot
$labRoot=Join-Path $projectRoot '.local/instagram-lab'
$institutional=$PSCmdlet.ParameterSetName -eq 'Institutional'
$targetUsername=if($institutional){$InstitutionalUsername}else{$CourseUsername}
$targetType=if($institutional){'INSTITUTIONAL'}else{'COURSE'}
$configuration=Import-Clixml -LiteralPath (Join-Path $labRoot 'secrets.xml')
$operator=Import-Clixml -LiteralPath (Join-Path $labRoot 'test-operator.xml')
$runtime=Get-Content (Join-Path $labRoot 'runtime.json') -Raw|ConvertFrom-Json
$tunnel=Get-Content (Join-Path $labRoot 'tunnel-runtime.json') -Raw|ConvertFrom-Json
function Read-LocalSecret([Security.SecureString]$Value){return [PSCredential]::new('local',$Value).GetNetworkCredential().Password}
$base=Read-LocalSecret $configuration.PublicBaseUri
if($configuration.MetaEnabled -ne $true -or $runtime.metaEnabled -ne $true -or $runtime.instance -ne 'instagram-lab' -or
        $runtime.port -ne 8090 -or $tunnel.target -ne 'http://127.0.0.1:8090' -or $base -cne $tunnel.publicUrl -or
        ([Uri]$base).Scheme -ne 'https'){throw 'O laboratorio HTTPS autorizado precisa estar iniciado.'}
if((Read-LocalSecret $configuration.AllowedUsernames).Split(',') -notcontains $targetUsername){throw 'Perfil fora da lista permitida.'}
$session=$null;$csrf=$null;$password=$null;$client=$null;$handler=$null
$verifySessionEnded=$false
$stateName=if($institutional){'institutional-test-publication.json'}else{'test-publication.json'}
if(-not $institutional -and ($Format -ne 'POST' -or $Schedule)){$stateName='test-'+$Format.ToLowerInvariant()+$(if($Schedule){'-scheduled'})+'.json'}
$statePath=Join-Path $labRoot $stateName
$caption=('Publica{0}{1}o de teste t{2}cnico do MKOperation. Integra{0}{1}o em valida{0}{1}o.' -f [char]0xE7,[char]0xE3,[char]0xE9)
if($Format -eq 'STORY'){$caption=('Teste t{0}cnico MKOperation: Story vertical.' -f [char]0xE9)}
if($Format -eq 'CAROUSEL'){$caption=('Teste t{0}cnico MKOperation: carrossel de duas imagens em ordem.' -f [char]0xE9)}
if($Format -eq 'REEL'){$caption=('Teste t{0}cnico da Central UNIFEF: valida{1}{2}o da publica{1}{2}o de Reels.' -f [char]0xE9,[char]0xE7,[char]0xE3)}
if($Schedule){$caption=('Teste t{0}cnico MKOperation: envio autom{1}tico de Post agendado.' -f [char]0xE9,[char]0xE1)}
$imagePaths=@((Join-Path $projectRoot '.local/instagram-test-post.jpg'))
$formatImages=Join-Path $projectRoot '.local/instagram-format-tests'
if($Format -eq 'STORY'){$imagePaths=@((Join-Path $formatImages 'story.jpg'))}
if($Format -eq 'CAROUSEL'){$imagePaths=@((Join-Path $formatImages 'carousel-1.jpg'),(Join-Path $formatImages 'carousel-2.jpg'))}
if($Format -eq 'REEL'){$imagePaths=@((Join-Path $projectRoot '.local/audit-review/reels-validacao-central-unifef.mp4'))}
if($Schedule){$imagePaths=@((Join-Path $formatImages 'scheduled-post.jpg'))}
function Invoke-TestApi([string]$Path,[string]$Method='GET',$Body=$null){
    $arguments=@{Uri=($base+'/api'+$Path);Method=$Method;WebSession=$script:session;TimeoutSec=45;MaximumRedirection=0}
    if($Method -ne 'GET'){
        $arguments.Headers=@{};$arguments.Headers[$script:csrf.headerName]=$script:csrf.token
        if($null -ne $Body){$arguments.ContentType='application/json';$arguments.Body=[Text.Encoding]::UTF8.GetBytes(($Body|ConvertTo-Json -Depth 6))}
    }
    # Windows PowerShell 5 may decode JSON without an explicit charset as Latin-1.
    # JSON API responses use UTF-8; compare the actual caption, never mojibake.
    $response=Invoke-WebRequest @arguments -UseBasicParsing
    $response.RawContentStream.Position=0
    $reader=[IO.StreamReader]::new($response.RawContentStream,[Text.Encoding]::UTF8,$true)
    try{
        $json=$reader.ReadToEnd()
        if(-not [string]::IsNullOrWhiteSpace($json)){return $json|ConvertFrom-Json}
    }finally{$reader.Dispose()}
}
function Get-TestMediaDigest($Detail){
    $expectedPrefix='/api/publications/'+$Detail.id+'/media/'
    if($Detail.media.Count -ne $imagePaths.Count){throw 'A quantidade de imagens foi alterada.'}
    $digests=@()
    foreach($item in $Detail.media){
    if(-not $item.url.StartsWith($expectedPrefix,[StringComparison]::Ordinal)){throw 'A referencia da imagem foi alterada.'}
    $response=$client.GetAsync($base+$item.url).GetAwaiter().GetResult()
    try{
        if(-not $response.IsSuccessStatusCode){throw 'Nao foi possivel conferir a imagem aprovada.'}
        $bytes=$response.Content.ReadAsByteArrayAsync().GetAwaiter().GetResult()
        $sha=[Security.Cryptography.SHA256]::Create()
        try{$digests+=([BitConverter]::ToString($sha.ComputeHash($bytes))).Replace('-','').ToLowerInvariant()}
        finally{$sha.Dispose();[Array]::Clear($bytes,0,$bytes.Length)}
    }finally{$response.Dispose()}
    }
    return $digests -join ':'
}
try{
    $csrf=Invoke-RestMethod ($base+'/api/auth/csrf') -SessionVariable session -MaximumRedirection 0 -TimeoutSec 20
    $headers=@{};$headers[$csrf.headerName]=$csrf.token
    $password=Read-LocalSecret $operator.Password
    Invoke-RestMethod ($base+'/api/auth/login') -Method Post -WebSession $session -Headers $headers -Body @{username=$operator.Username;password=$password} -MaximumRedirection 0 -TimeoutSec 20|Out-Null
    $password=$null
    $csrf=Invoke-RestMethod ($base+'/api/auth/csrf') -WebSession $session -MaximumRedirection 0 -TimeoutSec 20
    $me=Invoke-TestApi '/me'
    if($me.id -ne $operator.UserId -or $me.role -ne 'MARKETING' -or -not $me.canPublish){throw 'O operador Marketing precisa continuar ativo e autorizado.'}
    $registered=Invoke-TestApi '/instagram-accounts?size=100'
    $target=@($registered.content|Where-Object{$_.username -eq $targetUsername})
    if($target.Count -ne 1 -or $target[0].type -ne $targetType -or -not $target[0].active){throw 'O perfil precisa estar ativo e com o tipo correto antes deste teste.'}
    if($Publish -and $target[0].connectionStatus -ne 'CONNECTED'){throw 'O perfil precisa estar conectado antes do envio real.'}
    $handler=[Net.Http.HttpClientHandler]::new();$handler.AllowAutoRedirect=$false;$handler.UseCookies=$true;$handler.CookieContainer=$session.Cookies
    $client=[Net.Http.HttpClient]::new($handler);$client.Timeout=[TimeSpan]::FromSeconds(45)
    [void]$client.DefaultRequestHeaders.TryAddWithoutValidation($csrf.headerName,$csrf.token)
    if(Test-Path -LiteralPath $statePath){
        $state=Get-Content -LiteralPath $statePath -Raw|ConvertFrom-Json
        if($state.username -ne $targetUsername -or $state.accountId -ne $target[0].id){throw 'O destino do rascunho de teste mudou.'}
        $detail=Invoke-TestApi ('/publications/'+$state.publicationId)
    }else{
        if($Publish){throw 'Prepare e revise primeiro o rascunho sem o parametro -Publish.'}
        $title=if($institutional){'MKOperation - teste institucional'}else{'MKOperation - teste de integracao'}
        if($Format -ne 'POST' -or $Schedule){$title='MKOperation - teste '+$Format+$(if($Schedule){' agendado'})}
        if($Format -eq 'REEL'){$title='Central UNIFEF - teste de Reels'}
        $payload=@{title=$title;format=$Format;caption=$caption;destinations=@(@{accountId=$target[0].id;requestApproval=$institutional});mediaOrder=@(0..($imagePaths.Count-1)|ForEach-Object{'new:'+$_})}
        $form=[Net.Http.MultipartFormDataContent]::new()
        try{
            $dataPart=[Net.Http.StringContent]::new(($payload|ConvertTo-Json -Depth 6),[Text.Encoding]::UTF8,'application/json');$form.Add($dataPart,'data')
            foreach($imagePath in $imagePaths){
            $imageBytes=[IO.File]::ReadAllBytes($imagePath)
            $imagePart=[Net.Http.ByteArrayContent]::new($imageBytes);$imagePart.Headers.ContentType=[Net.Http.Headers.MediaTypeHeaderValue]::new($(if($Format -eq 'REEL'){'video/mp4'}else{'image/jpeg'}))
            $form.Add($imagePart,'files',[IO.Path]::GetFileName($imagePath))
            }
            $response=$client.PostAsync($base+'/api/publications',$form).GetAwaiter().GetResult()
            try{
                if(-not $response.IsSuccessStatusCode){throw 'A criacao do rascunho de teste foi recusada.'}
                $detail=$response.Content.ReadAsStringAsync().GetAwaiter().GetResult()|ConvertFrom-Json
            }finally{$response.Dispose()}
        }finally{$form.Dispose();if($imageBytes){[Array]::Clear($imageBytes,0,$imageBytes.Length)}}
        $state=[pscustomobject]@{publicationId=$detail.id;revision=$detail.revision;username=$targetUsername;accountId=$target[0].id;caption=$caption;mediaDigest=(Get-TestMediaDigest $detail)}
        $state|ConvertTo-Json|Set-Content -LiteralPath $statePath -Encoding utf8
    }
    $differences=@()
    if($detail.revision -ne $state.revision){$differences+='versao'}
    if($detail.format -ne $Format){$differences+='formato'}
    if($detail.caption -cne $state.caption){$differences+='legenda geral'}
    if($detail.destinations.Count -ne 1){$differences+='quantidade de destinos'}
    if($detail.destinations[0].accountId -ne $state.accountId -or $detail.destinations[0].username -ne $targetUsername -or $detail.destinations[0].type -ne $targetType){$differences+='perfil de destino'}
    if($detail.destinations[0].caption -cne $state.caption){$differences+='legenda do destino'}
    if((Get-TestMediaDigest $detail) -cne $state.mediaDigest){$differences+='bytes da midia'}
    if($differences.Count){throw ('O conteudo de teste diverge: '+($differences -join ', ')+'. O envio foi bloqueado para revisao.')}
    $institutionalRequiresApproval=$institutional -and ((Invoke-TestApi '/runtime').institutionalApprovalRequired -eq $true)
    if($CheckApprovalGuard -and -not $institutionalRequiresApproval){throw 'A aprovacao institucional esta desativada. O teste negativo nao sera executado; nenhum envio foi solicitado.'}
    if($detail.destinations[0].status -eq 'DRAFT'){$detail=Invoke-TestApi ('/publications/'+$detail.id+'/submit') 'POST' @{revision=$detail.revision}}
    if($institutional -and $detail.destinations[0].requiredApprover -ne $(if($institutionalRequiresApproval){'MANAGEMENT'}else{'NONE'})){throw 'O destino nao corresponde a politica atual de aprovacao institucional. Revise antes de continuar.'}
    if($CheckApprovalGuard){
        if($detail.destinations[0].status -ne 'PENDING_APPROVAL' -or $detail.destinations[0].approval -ne 'PENDING'){
            throw 'A verificacao negativa exige um destino ainda aguardando aprovacao. Nenhum envio foi solicitado.'
        }
        $blockedStatus=0
        try{
            Invoke-TestApi ('/publications/'+$detail.id+'/confirm') 'POST' @{revision=$detail.revision;confirmation='CONFIRMAR';mode='REAL';retryFailures=$false;acknowledgeDuplicates=$false;failAccounts=@();unknownAccounts=@()}|Out-Null
        }catch{
            if($_.Exception.Response){$blockedStatus=[int]$_.Exception.Response.StatusCode}
        }
        if($blockedStatus -ne 409){throw 'A verificacao da aprovacao nao produziu o bloqueio esperado. Revise o laboratorio antes de continuar.'}
        $detail=Invoke-TestApi ('/publications/'+$detail.id)
        if($detail.destinations[0].status -ne 'PENDING_APPROVAL' -or $detail.destinations[0].lastAttemptAt -or $detail.destinations[0].metaMediaId){
            throw 'A situacao do destino mudou durante a verificacao. Revise antes de continuar.'
        }
        Write-Output 'Verificacao aprovada: o backend recusou a confirmacao REAL do Marketing sem aprovacao da Direcao (HTTP 409), mantendo o destino pendente e sem tentativa de envio.'
    }
    if(-not $Publish){
        Write-Output ('Rascunho conferido: '+$detail.id+'; destino=@'+$targetUsername+'; status='+$detail.destinations[0].status)
        Write-Output ('Legenda: '+$caption)
        if($institutionalRequiresApproval -and $detail.destinations[0].approval -ne 'APPROVED'){Write-Output 'A Direcao precisa revisar e aprovar esta versao pela interface. O script nao concede aprovacao.'}
        Write-Output 'Este comando nao envia publicacoes. Revise a midia e o destino antes de usar -Publish.';return
    }
    if($institutionalRequiresApproval -and ($detail.destinations[0].approval -ne 'APPROVED' -or $detail.destinations[0].status -notin @('READY','SENDING','PUBLISHED'))){throw 'Envio bloqueado: a Direcao precisa aprovar esta versao do destino institucional.'}
    if(-not $detail.realPublishingEnabled){throw 'O envio real nao esta habilitado neste ambiente.'}
    if($Format -eq 'STORY' -and -not $detail.realStoryEnabled){throw 'Story real permanece desativado.'}
    if($Format -eq 'CAROUSEL' -and -not $detail.realCarouselEnabled){throw 'Carrossel real permanece desativado.'}
    if($Format -eq 'REEL' -and -not $detail.realReelEnabled){throw 'Reels real permanece desativado.'}
    if($Schedule -and -not $detail.realSchedulingEnabled){throw 'Agendamento real permanece desativado.'}
    if($detail.destinations[0].status -eq 'READY'){
        $confirmationBody=@{revision=$detail.revision;confirmation='CONFIRMAR';mode='REAL';retryFailures=$false;acknowledgeDuplicates=$false;failAccounts=@();unknownAccounts=@()}
        if($Schedule){
            if($state.scheduledAt){throw 'O agendamento ja foi preparado antes. Confira o resultado sem confirmar outro horario.'}
            $when=[DateTime]::UtcNow.AddMinutes(2).ToString('o')
            $state|Add-Member -NotePropertyName scheduledAt -NotePropertyValue $when
            $state|ConvertTo-Json|Set-Content -LiteralPath $statePath -Encoding utf8
            $confirmationBody.scheduledAt=$when
        }
        $detail=Invoke-TestApi ('/publications/'+$detail.id+'/confirm') 'POST' $confirmationBody
    }
    if($Schedule -and $detail.destinations[0].status -eq 'SCHEDULED'){
        $verifySessionEnded=$true
        Write-Output ('Agendamento confirmado: @'+$targetUsername+'; UTC='+$state.scheduledAt+'; publicacao='+$detail.id)
        Write-Output 'A sessao do Marketing sera encerrada agora. Somente o worker do servidor executara o envio no horario confirmado.';return
    }
    $deadline=[DateTime]::UtcNow.AddMinutes(6)
    while($detail.destinations[0].status -eq 'SENDING' -and [DateTime]::UtcNow -lt $deadline){
        Write-Output 'Container em processamento; aguardando sem repetir o envio.';Start-Sleep -Seconds 15
        $detail=Invoke-TestApi ('/publications/'+$detail.id)
    }
    $destination=$detail.destinations[0]
    Write-Output ('Resultado='+$destination.status+'; destino=@'+$targetUsername)
    if($destination.status -eq 'PUBLISHED' -and $destination.metaMediaId){
        Write-Output ('MetaMediaId='+$destination.metaMediaId)
        if($destination.permalink -and $destination.permalink -match '^https://(?:www\.)?instagram\.com/'){Write-Output ('Comprovante='+$destination.permalink)}
    }else{Write-Output 'Nenhum reenvio automatico sera feito. Confira a situacao no sistema antes de qualquer outra tentativa.'}
}finally{
    $password=$null
    if($session -and $csrf){
        try{Invoke-TestApi '/auth/logout' 'POST'|Out-Null}catch{if($verifySessionEnded){throw 'O agendamento foi confirmado, mas o logout nao foi conferido. Nao confirme novamente; consulte a situacao.'}}
        if($verifySessionEnded){
            $meStatus=0
            try{Invoke-TestApi '/me'|Out-Null}catch{if($_.Exception.Response){$meStatus=[int]$_.Exception.Response.StatusCode}}
            if($meStatus -ne 401){throw 'O agendamento ja existe, mas o encerramento da sessao nao foi confirmado. Nao reenviar.'}
            Write-Output 'Logout do Marketing comprovado: a sessao passou a receber HTTP 401 em /api/me. O envio depende somente do servidor.'
        }
    }
    if($client){$client.Dispose()}elseif($handler){$handler.Dispose()}
    $configuration=$null;$operator=$null;$session=$null;$csrf=$null
}
