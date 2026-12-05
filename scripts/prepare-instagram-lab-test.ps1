param(
    [Parameter(Mandatory=$true)][ValidatePattern('^[a-z0-9._]{1,30}$')][string]$CourseUsername,
    [Parameter(Mandatory=$true)][ValidatePattern('^[a-z0-9._]{1,30}$')][string]$InstitutionalUsername
)
$ErrorActionPreference='Stop'
$projectRoot=Split-Path -Parent $PSScriptRoot
$labRoot=Join-Path $projectRoot '.local/instagram-lab'
$configuration=Import-Clixml -LiteralPath (Join-Path $labRoot 'secrets.xml')
if($configuration.SchemaVersion -ne 1 -or $configuration.MetaEnabled -isnot [bool] -or -not $configuration.MetaEnabled){throw 'Configure o HTTPS do laboratorio antes de preparar os registros de teste.'}
function Read-LocalSecret([Security.SecureString]$Value){return [PSCredential]::new('local',$Value).GetNetworkCredential().Password}
$base=Read-LocalSecret $configuration.PublicBaseUri
$origin=[Uri]$base
if(-not $origin.IsAbsoluteUri -or $origin.Scheme -ne 'https' -or $origin.IsLoopback -or $origin.HostNameType -ne [UriHostNameType]::Dns -or
        $origin.AbsolutePath -ne '/' -or $origin.UserInfo -or $origin.Query -or $origin.Fragment -or $base -cne $origin.GetLeftPart([UriPartial]::Authority)){
    throw 'Origem HTTPS invalida.'
}
$tunnel=Get-Content -LiteralPath (Join-Path $labRoot 'tunnel-runtime.json') -Raw|ConvertFrom-Json
if($tunnel.target -ne 'http://127.0.0.1:8090' -or $base -cne $tunnel.publicUrl){throw 'A origem precisa coincidir exatamente com o tunel autorizado antes de usar as credenciais.'}
$allowed=(Read-LocalSecret $configuration.AllowedUsernames).Split(',')
if($allowed -notcontains $CourseUsername -or $allowed -notcontains $InstitutionalUsername){throw 'Os perfis precisam constar na lista protegida do laboratorio.'}
$runtime=Get-Content -LiteralPath (Join-Path $labRoot 'runtime.json') -Raw|ConvertFrom-Json
if($runtime.instance -cne 'instagram-lab' -or $runtime.metaEnabled -isnot [bool] -or -not $runtime.metaEnabled -or
        $runtime.port -ne 8090 -or $runtime.url -cne 'http://127.0.0.1:8090'){throw 'O laboratorio HTTPS separado precisa estar iniciado na porta 8090.'}
$csrf=$null;$session=$null;$adminPassword=$null;$operatorPassword=$null
function Invoke-LabApi([string]$Path,[string]$Method='GET',$Body=$null){
    $arguments=@{Uri=($base+'/api'+$Path);Method=$Method;WebSession=$script:session;TimeoutSec=30;MaximumRedirection=0}
    if($Method -ne 'GET'){
        $arguments.Headers=@{};$arguments.Headers[$script:csrf.headerName]=$script:csrf.token
        if($null -ne $Body){$arguments.ContentType='application/json';$arguments.Body=[Text.Encoding]::UTF8.GetBytes(($Body|ConvertTo-Json -Depth 5))}
    }
    try{return Invoke-RestMethod @arguments}catch{throw 'A API do laboratorio recusou a operacao. Confira estado e permissoes na interface; detalhes de autenticacao foram omitidos.'}
}
function Protect-OperatorFile([string]$Path){
    $sid=[Security.Principal.WindowsIdentity]::GetCurrent().User
    $access=Get-Acl -LiteralPath $Path
    $access.SetAccessRuleProtection($true,$false)
    foreach($rule in $access.GetAccessRules($true,$false,[Security.Principal.SecurityIdentifier])){[void]$access.RemoveAccessRuleSpecific($rule)}
    foreach($principal in @($sid,[Security.Principal.SecurityIdentifier]::new('S-1-5-18'))){
        [void]$access.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($principal,[Security.AccessControl.FileSystemRights]::FullControl,[Security.AccessControl.AccessControlType]::Allow))
    }
    if($PSVersionTable.PSEdition -eq 'Core'){[IO.FileSystemAclExtensions]::SetAccessControl([IO.FileInfo]::new($Path),$access)}
    else{(Get-Item -LiteralPath $Path).SetAccessControl($access)}
}
try{
    $csrf=Invoke-RestMethod ($base+'/api/auth/csrf') -SessionVariable session -TimeoutSec 20 -MaximumRedirection 0
    $headers=@{};$headers[$csrf.headerName]=$csrf.token
    $adminPassword=Read-LocalSecret $configuration.BootstrapPassword
    Invoke-RestMethod ($base+'/api/auth/login') -Method Post -WebSession $session -Headers $headers -ContentType 'application/x-www-form-urlencoded' -Body @{username='lab.management';password=$adminPassword} -TimeoutSec 20 -MaximumRedirection 0|Out-Null
    $adminPassword=$null
    $csrf=Invoke-RestMethod ($base+'/api/auth/csrf') -WebSession $session -TimeoutSec 20 -MaximumRedirection 0
    $me=Invoke-LabApi '/me'
    if($me.role -ne 'MANAGEMENT' -or $me.username -ne 'lab.management'){throw 'A conta inicial da Direcao precisa autorizar o preparo.'}
    $operatorPath=Join-Path $labRoot 'test-operator.xml'
    $registeredUsers=Invoke-LabApi '/users?size=100'
    $operator=@($registeredUsers.content|Where-Object{$_.username -eq 'lab.marketing'})
    $newOperator=$false
    if($operator.Count -eq 0){
        if(Test-Path -LiteralPath $operatorPath){throw 'A conta de teste foi removida. Revise antes de recriar suas credenciais.'}
        $random=New-Object byte[] 32;$generator=[Security.Cryptography.RandomNumberGenerator]::Create()
        try{$generator.GetBytes($random);$operatorPassword=[Convert]::ToBase64String($random)}finally{[Array]::Clear($random,0,$random.Length);$generator.Dispose()}
        $created=Invoke-LabApi '/users' 'POST' @{name='Marketing - teste tecnico';username='lab.marketing';email='marketing.lab@example.test';role='MARKETING';password=$operatorPassword}
        $operator=@($created)
        $record=[pscustomobject]@{SchemaVersion=1;Username='lab.marketing';UserId=$created.id;Password=(ConvertTo-SecureString -String $operatorPassword -AsPlainText -Force)}
        $record|Export-Clixml -LiteralPath $operatorPath
        Protect-OperatorFile $operatorPath
        $newOperator=$true
        $operatorPassword=$null
    }elseif($operator.Count -ne 1 -or -not(Test-Path -LiteralPath $operatorPath)){
        throw 'A conta lab.marketing ja existe sem registro protegido deste teste. Nao sera alterada.'
    }
    $protectedOperator=Import-Clixml -LiteralPath $operatorPath
    if($protectedOperator.SchemaVersion -ne 1 -or $protectedOperator.Username -cne 'lab.marketing' -or $protectedOperator.Password -isnot [Security.SecureString] -or
            $protectedOperator.UserId -ne $operator[0].id -or $operator[0].role -ne 'MARKETING' -or -not $operator[0].active -or $operator[0].marketingLead){
        throw 'A conta de teste mudou. Revise os acessos pela Direcao.'
    }
    if($newOperator){Invoke-LabApi ('/users/'+$operator[0].id+'/publishing-permissions') 'PATCH' @{canPublish=$true;marketingLead=$false}|Out-Null}
    elseif(-not $operator[0].canPublish){throw 'A permissao de publicar foi retirada. A Direcao precisa revisar antes de um novo teste.'}
    $courseName='Sistemas - laboratorio Instagram'
    $courses=Invoke-LabApi '/courses?size=100'
    $course=@($courses.content|Where-Object{$_.name -eq $courseName})
    if($course.Count -eq 0){$course=@((Invoke-LabApi '/courses' 'POST' @{name=$courseName}))}
    if($course.Count -ne 1 -or -not $course[0].active){throw 'O curso de teste precisa estar ativo e sem duplicidade.'}
    $profiles=Invoke-LabApi '/instagram-accounts?size=100'
    foreach($target in @(@{username=$CourseUsername;type='COURSE';courseId=$course[0].id;displayName='Sistemas - perfil de teste'},@{username=$InstitutionalUsername;type='INSTITUTIONAL';courseId=$null;displayName='Institucional - perfil de teste'})){
        $existing=@($profiles.content|Where-Object{$_.username -eq $target.username})
        if($existing.Count -eq 0){Invoke-LabApi '/instagram-accounts' 'POST' $target|Out-Null}
        elseif($existing.Count -ne 1 -or $existing[0].type -ne $target.type -or $existing[0].courseId -ne $target.courseId){throw 'Um perfil ja possui outro vinculo. O cadastro nao sera sobrescrito.'}
    }
    Write-Output 'Curso, dois cadastros de teste e Marketing habilitado preparados no laboratorio separado.'
    Write-Output 'As credenciais do operador foram protegidas com DPAPI. Nenhuma conta foi conectada ou publicada por este preparo.'
}catch{
    throw 'O preparo do laboratorio nao foi concluido. Confira o estado pela interface da Direcao; nenhuma credencial sera mostrada neste erro.'
}finally{
    $adminPassword=$null;$operatorPassword=$null
    if($session -and $csrf){try{Invoke-LabApi '/auth/logout' 'POST'|Out-Null}catch{}}
    $configuration=$null;$session=$null;$csrf=$null
}
