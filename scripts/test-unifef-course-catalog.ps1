param([string]$PostgresBin = 'C:\Program Files\PostgreSQL\17\bin')
$ErrorActionPreference = 'Stop'
$project = Split-Path -Parent $PSScriptRoot
$temporaryRoot = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$fixture = Join-Path $temporaryRoot ('unifef-catalog-test-' + [guid]::NewGuid().ToString('N'))
$data = Join-Path $fixture 'data'
$database = 'unifef_catalog_test_' + [guid]::NewGuid().ToString('N')
$psql = Join-Path $PostgresBin 'psql.exe'
$started = $false
$passed = 0
$savedEnvironment = @{}
$utf8 = New-Object Text.UTF8Encoding($false)
foreach ($name in @('PGHOST','PGPORT','PGUSER','PGDATABASE','PGPASSWORD','PGPASSFILE','PGSERVICE','PGSERVICEFILE','PGOPTIONS','PGCLIENTENCODING')) {
  $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name,'Process')
  [Environment]::SetEnvironmentVariable($name,$null,'Process')
}
$env:PGCLIENTENCODING = 'UTF8'
$env:PGPASSFILE = Join-Path $fixture 'no-password-file'

function Invoke-TestPsql([string]$File, [string]$Actor = '') {
  $arguments = @('-X','-qAt','--no-password','--host=127.0.0.1',('--port='+$script:testPort),'--username=codex_catalog',('--dbname='+$script:database),'-v','ON_ERROR_STOP=1')
  if ($Actor) { $arguments += @('-v',('actor_username='+$Actor)) }
  $arguments += @('-f',$File)
  $previous = $ErrorActionPreference
  try {
    $ErrorActionPreference = 'Continue'
    $output = @(& $script:psql @arguments 2>&1)
    $code = $LASTEXITCODE
  } finally { $ErrorActionPreference = $previous }
  return @{Code=$code; Lines=@($output | ForEach-Object { $_.ToString() })}
}
function Invoke-TestSql([string]$Sql) {
  $file = Join-Path $script:fixture 'query.sql'
  [IO.File]::WriteAllText($file,$Sql,$script:utf8)
  $result = Invoke-TestPsql $file
  if ($result.Code -ne 0) { throw ('Fixture SQL failed: '+($result.Lines -join "`n")) }
  return ($result.Lines -join "`n")
}
function Reset-Fixture([string]$ActorChanges = '') {
  if ($script:database -notmatch '^unifef_catalog_test_[a-f0-9]{32}$') { throw 'Unexpected test database.' }
  $sql = @"
DO `$`$ BEGIN
  IF current_database() <> '$script:database' THEN RAISE EXCEPTION 'Unexpected fixture database'; END IF;
END `$`$;
DROP SCHEMA public CASCADE;
CREATE SCHEMA public;
"@
  $sql += Get-Content -LiteralPath (Join-Path $script:project 'src/main/resources/db/migration/V1__create_access_foundation.sql') -Raw
  $sql += Get-Content -LiteralPath (Join-Path $script:project 'src/main/resources/db/migration/V10__invite_users_for_activation.sql') -Raw
  $sql += Get-Content -LiteralPath (Join-Path $script:project 'src/main/resources/db/migration/V2__create_instagram_account_registry.sql') -Raw
  $sql += @"
INSERT INTO public.app_users(id,name,username,email,password_hash,role,active,created_at,version,access_version,activation_pending)
VALUES ('00000000-0000-0000-0000-000000000001','Fixture owner','paulo.candido','owner@example.invalid',
 'synthetic-fixture-hash','MANAGEMENT',true,now(),0,0,false);
$ActorChanges
"@
  $null = Invoke-TestSql $sql
}
function Assert-Check([bool]$Condition,[string]$Name) {
  if (-not $Condition) { throw ('Catalog test failed: '+$Name) }
  $script:passed++
  Write-Output ('OK '+$Name)
}
function Run-Catalog([string]$Actor = 'paulo.candido') {
  return Invoke-TestPsql (Join-Path $script:project 'deployment/linux/register-unifef-courses.sql') $Actor
}
function Result-Json($Result) {
  if ($Result.Code -ne 0) { throw ('Catalog SQL failed: '+($Result.Lines -join "`n")) }
  if ($Result.Lines.Count -ne 1) { throw ('Unexpected catalog stdout: '+($Result.Lines -join "`n")) }
  return ($Result.Lines[0] | ConvertFrom-Json)
}

try {
  $version = & (Join-Path $PostgresBin 'postgres.exe') --version
  if ($LASTEXITCODE -ne 0 -or $version -notmatch 'PostgreSQL\) 17\.') { throw 'PostgreSQL 17 is required.' }
  New-Item -ItemType Directory -Path $fixture | Out-Null
  $null = & (Join-Path $PostgresBin 'initdb.exe') -D $data -U codex_catalog --auth=trust --encoding=UTF8 --locale=C 2>&1
  if ($LASTEXITCODE -ne 0) { throw 'Temporary PostgreSQL initialization failed.' }
  $probe = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
  $probe.Start(); $testPort=$probe.LocalEndpoint.Port; $probe.Stop()
  $startArguments=@('start','-w','-D',('"'+$data+'"'),'-l',('"'+(Join-Path $fixture 'postgres.log')+'"'),'-o',('"-h 127.0.0.1 -p '+$testPort+' -c fsync=off -c max_connections=10"'))
  $process=Start-Process -FilePath (Join-Path $PostgresBin 'pg_ctl.exe') -ArgumentList $startArguments -WindowStyle Hidden -PassThru
  $process.WaitForExit()
  if ($process.ExitCode -ne 0) { throw 'Temporary PostgreSQL startup failed.' }
  $started=$true
  & (Join-Path $PostgresBin 'createdb.exe') --host=127.0.0.1 --port=$testPort --username=codex_catalog --no-password $database
  if ($LASTEXITCODE -ne 0) { throw 'Temporary database creation failed.' }

  Reset-Fixture
  $first=Result-Json (Run-Catalog)
  Assert-Check ($first.requested -eq 32 -and $first.created -eq 32 -and $first.existing -eq 0 -and $first.inactiveExisting -eq 0) 'empty database imports all 32 exact courses'
  $baseline=Invoke-TestSql "SELECT json_build_object('courses',(SELECT json_agg(c ORDER BY id) FROM public.courses c),'audit',(SELECT json_agg(a ORDER BY id) FROM public.audit_logs a));"
  $again=Result-Json (Run-Catalog)
  $after=Invoke-TestSql "SELECT json_build_object('courses',(SELECT json_agg(c ORDER BY id) FROM public.courses c),'audit',(SELECT json_agg(a ORDER BY id) FROM public.audit_logs a));"
  Assert-Check ($again.created -eq 0 -and $again.existing -eq 32 -and $baseline -ceq $after) 'rerun preserves every course and audit record'
  $auditCheck=Invoke-TestSql "SELECT count(*)=32 AND bool_and(actor_id='00000000-0000-0000-0000-000000000001' AND action='COURSE_CREATED' AND resource_type='COURSE') FROM public.audit_logs;"
  Assert-Check ($auditCheck -eq 't') 'additions are attributed to the active owner in append-only audit'
  $noEffects=Invoke-TestSql "SELECT (SELECT count(*) FROM public.app_users)=1 AND NOT EXISTS(SELECT 1 FROM public.instagram_accounts) AND NOT EXISTS(SELECT 1 FROM public.user_courses);"
  Assert-Check ($noEffects -eq 't') 'no invented Instagram profiles or user/link changes'

  Reset-Fixture
  $null=Invoke-TestSql @'
INSERT INTO public.courses(id,name,active,created_at,version) VALUES
 ('00000000-0000-0000-0000-000000000011','  ADMINISTRACAO  ',true,'2020-01-01Z',4),
 ('00000000-0000-0000-0000-000000000012','AGRONOMIA',false,'2020-01-02Z',7),
 ('00000000-0000-0000-0000-000000000013',E'LETRAS  -  PORTUGUES\tE   INGLES',true,'2020-01-03Z',3),
 ('00000000-0000-0000-0000-000000000014',U&'  CI\00CANCIAS   BIOL\00D3GICAS ',true,'2020-01-04Z',9),
 ('00000000-0000-0000-0000-000000000015','Curso externo preservado',false,'2020-01-05Z',2),
 ('00000000-0000-0000-0000-000000000016',U&'FARMA\0301CIA',true,'2020-01-06Z',6);
INSERT INTO public.user_courses VALUES ('00000000-0000-0000-0000-000000000020','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-000000000011');
INSERT INTO public.instagram_accounts(id,account_type,course_id,username,display_name,active,registered_by,created_at,version)
VALUES ('00000000-0000-0000-0000-000000000021','COURSE','00000000-0000-0000-0000-000000000011','synthetic.fixture','Existing fixture',false,'00000000-0000-0000-0000-000000000001','2020-01-01Z',5);
'@
  $snapshotQuery="SELECT json_build_object('courses',(SELECT json_agg(c ORDER BY id) FROM public.courses c WHERE id::text LIKE '00000000-%'),'profiles',(SELECT json_agg(p ORDER BY id) FROM public.instagram_accounts p),'links',(SELECT json_agg(l ORDER BY id) FROM public.user_courses l));"
  $before=Invoke-TestSql $snapshotQuery
  $mixed=Result-Json (Run-Catalog)
  $after=Invoke-TestSql $snapshotQuery
  Assert-Check ($mixed.created -eq 27 -and $mixed.existing -eq 5 -and $mixed.inactiveExisting -eq 1 -and $before -ceq $after) 'case composed/decomposed accents whitespace inactive names IDs versions and links stay unchanged'
  Assert-Check ((Invoke-TestSql "SELECT count(*) FROM public.courses;") -eq '33') 'unrelated existing course remains and normalized matches are not duplicated'

  foreach($scenario in @(
    @{Name='missing actor';Change='';Actor='missing.owner'},
    @{Name='inactive owner';Change='UPDATE public.app_users SET active=false;';Actor='paulo.candido'},
    @{Name='pending activation';Change='UPDATE public.app_users SET activation_pending=true;';Actor='paulo.candido'},
    @{Name='nonmanagement owner';Change="UPDATE public.app_users SET role='MARKETING';";Actor='paulo.candido'},
    @{Name='SQL metacharacters in actor';Change='';Actor="paulo.candido' OR true --"}
  )) {
    Reset-Fixture $scenario.Change
    $rejected=Run-Catalog $scenario.Actor
    $unchanged=Invoke-TestSql 'SELECT NOT EXISTS(SELECT 1 FROM public.courses) AND NOT EXISTS(SELECT 1 FROM public.audit_logs);'
    Assert-Check ($rejected.Code -ne 0 -and $unchanged -eq 't' -and -not ($rejected.Lines -match '^\{')) ($scenario.Name+' rejects without writes or success JSON')
  }
  Reset-Fixture
  $null=Invoke-TestSql "ALTER TABLE public.audit_logs ADD CONSTRAINT fixture_reject_audit CHECK (action <> 'COURSE_CREATED');"
  $failed=Run-Catalog
  Assert-Check ($failed.Code -ne 0 -and (Invoke-TestSql 'SELECT NOT EXISTS(SELECT 1 FROM public.courses) AND NOT EXISTS(SELECT 1 FROM public.audit_logs);') -eq 't') 'audit insertion failure rolls back the entire catalog'
  Reset-Fixture
  $null=Result-Json (Run-Catalog)
  $null=Invoke-TestSql @'
CREATE ROLE unifef_runtime;
GRANT USAGE ON SCHEMA public TO unifef_runtime;
GRANT SELECT, INSERT, UPDATE ON public.courses, public.instagram_accounts, public.app_users TO unifef_runtime;
GRANT SELECT, INSERT ON public.audit_logs TO unifef_runtime;
'@
  $profileSql = Join-Path $fixture 'register-profiles.sql'
  $registration = & (Join-Path $PSScriptRoot 'register-linux-course-profiles.ps1') -RenderSql
  [IO.File]::WriteAllText($profileSql, $registration, $utf8)
  $result=Result-Json (Invoke-TestPsql $profileSql)
  Assert-Check ($result.created -eq 27 -and $result.existing -eq 0) 'all 27 course profiles registered and audited with the restricted role'
  $again=Result-Json (Invoke-TestPsql $profileSql)
  Assert-Check ($again.created -eq 0 -and $again.existing -eq 27) 'second profile import recognizes all existing links'
  $null=Invoke-TestSql "UPDATE public.instagram_accounts SET active=false WHERE username='letras.unifef'; UPDATE public.instagram_accounts SET course_id=(SELECT id FROM public.courses WHERE name='Agronomia') WHERE username='sistemas.unifef';"
  $mixed=Result-Json (Invoke-TestPsql $profileSql)
  Assert-Check ($mixed.created -eq 0 -and $mixed.existing -eq 25 -and $mixed.profiles.'letras.unifef' -eq 'perfil inativo' -and $mixed.profiles.'sistemas.unifef' -eq 'perfil vinculado a outro destino') 'existing deactivation and conflicting course remain intact'
  Assert-Check ((Invoke-TestSql "SELECT count(*) FROM public.audit_logs WHERE action='INSTAGRAM_ACCOUNT_REGISTERED';") -eq 27) 'no duplicate profile audit on rerun'
  $null=Invoke-TestSql "UPDATE public.app_users SET active=false;"
  Assert-Check ((Invoke-TestPsql $profileSql).Code -ne 0) 'inactive owner cannot register profiles'
  Write-Output ('UNIFEF_COURSE_CATALOG_TESTS_OK '+$passed)
} finally {
  $safe=-not $started
  if($started){
    & (Join-Path $PostgresBin 'pg_ctl.exe') stop -w -m fast -D $data
    $safe=$LASTEXITCODE -eq 0
  }
  foreach($name in $savedEnvironment.Keys){[Environment]::SetEnvironmentVariable($name,$savedEnvironment[$name],'Process')}
  if($safe -and (Test-Path -LiteralPath $fixture)){
    $resolved=(Resolve-Path -LiteralPath $fixture).ProviderPath.TrimEnd('\')
    if([IO.Path]::GetDirectoryName($resolved) -cne $temporaryRoot -or [IO.Path]::GetFileName($resolved) -notmatch '^unifef-catalog-test-[a-f0-9]{32}$'){throw 'Temporary cleanup path not verified.'}
    Remove-Item -LiteralPath $resolved -Recurse -Force
  }elseif($started){throw 'Temporary PostgreSQL shutdown was not confirmed; fixture preserved.'}
}
