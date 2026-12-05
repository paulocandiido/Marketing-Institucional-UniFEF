param([string]$PostgresBin='C:\Program Files\PostgreSQL\17\bin')
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$base=[IO.Path]::GetFullPath((Join-Path $root '.local'))
$fixture=Join-Path $base ('presentation-reset-test-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $fixture|Out-Null
$data=Join-Path $fixture 'data';$started=$false;$checks=0
$listener=New-Object Net.Sockets.TcpListener([Net.IPAddress]::Loopback,0)
$listener.Start();$port=$listener.LocalEndpoint.Port;$listener.Stop()
function Native([string]$Program,[string[]]$Arguments,[string]$InputFile='', [string]$OutputFile='', [switch]$Reject){
  $info=New-Object Diagnostics.ProcessStartInfo
  $info.FileName=Join-Path $PostgresBin $Program
  $info.Arguments=($Arguments|ForEach-Object{if($_.Contains('"')){throw 'Unexpected quoted test argument.'};'"'+$_+'"'}) -join ' '
  $info.UseShellExecute=$false;$info.CreateNoWindow=$true
  $info.RedirectStandardOutput=$true;$info.RedirectStandardError=$true;$info.RedirectStandardInput=$true
  $process=New-Object Diagnostics.Process;$process.StartInfo=$info
  [void]$process.Start();$errorTask=$process.StandardError.ReadToEndAsync()
  if($InputFile){$stream=[IO.File]::OpenRead($InputFile);try{$stream.CopyTo($process.StandardInput.BaseStream)}finally{$stream.Dispose()}}
  $process.StandardInput.Close()
  if($OutputFile){$stream=[IO.File]::Create($OutputFile);try{$process.StandardOutput.BaseStream.CopyTo($stream)}finally{$stream.Dispose()};$result=''}
  else{$result=$process.StandardOutput.ReadToEnd()}
  $process.WaitForExit();$errorText=$errorTask.GetAwaiter().GetResult();$code=$process.ExitCode;$process.Dispose()
  if($Reject){if($code -eq 0){throw 'Expected refusal did not occur.'}}
  elseif($code -ne 0){throw ($Program+' failed: '+$errorText)}
  return $result.Trim()
}
function Sql([string]$Database,[string]$Command,[switch]$Reject){Native 'psql.exe' (@('-X','-qAt','-h','127.0.0.1','-p',"$port",'-U','postgres','-v','ON_ERROR_STOP=1','-d',$Database,'-c',$Command)) -Reject:$Reject}
function SqlFile([string]$Database,[string]$File,[string[]]$Vars=@(),[switch]$Reject){Native 'psql.exe' (@('-X','-qAt','-h','127.0.0.1','-p',"$port",'-U','postgres','-v','ON_ERROR_STOP=1','-d',$Database)+$Vars) -InputFile $File -Reject:$Reject}
function Check([bool]$Value){if(-not $Value){throw 'Presentation reset assertion failed.'};$script:checks++}
try{
  $null=Native 'initdb.exe' @('-D',$data,'-U','postgres','--auth=trust','--encoding=UTF8','--locale=C')
  $startArgs=@('start','-w','-D',('"'+$data+'"'),'-l',('"'+(Join-Path $fixture 'postgres.log')+'"'),'-o',('"-h 127.0.0.1 -p '+$port+' -c fsync=off -c max_connections=20"'))
  $starter=Start-Process -FilePath (Join-Path $PostgresBin 'pg_ctl.exe') -ArgumentList $startArgs -WindowStyle Hidden -PassThru
  $starter.WaitForExit()
  if($starter.ExitCode -ne 0){throw 'Temporary PostgreSQL did not start.'}
  $started=$true
  $null=Sql 'postgres' 'CREATE ROLE unifef_preview LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION'
  $null=Sql 'postgres' 'CREATE DATABASE mkoperation_staging OWNER unifef_preview'
  foreach($migration in (Get-ChildItem -LiteralPath (Join-Path $root 'src/main/resources/db/migration') -Filter '*.sql'|Sort-Object {[int]([regex]::Match($_.Name,'^V(\d+)').Groups[1].Value)})){
    $null=SqlFile 'mkoperation_staging' $migration.FullName
  }
  $seed=Join-Path $fixture 'seed.sql'
  $text=@'
CREATE TABLE flyway_schema_history (installed_rank integer PRIMARY KEY,version varchar(50),success boolean NOT NULL);
INSERT INTO flyway_schema_history VALUES (1,'1',true),(2,'15',true);
INSERT INTO app_users(id,name,username,email,password_hash,role,active,created_at,version) VALUES
('11111111-1111-1111-1111-111111111111','Personal account','paulo.candido','owner@example.invalid','synthetic-password-hash','MANAGEMENT',true,now(),7),
('22222222-2222-2222-2222-222222222222','Other account','other','other@example.invalid','other-synthetic-hash','MARKETING',true,now(),2);
INSERT INTO courses VALUES ('33333333-3333-3333-3333-333333333333','Synthetic course',true,now(),0);
INSERT INTO instagram_accounts(id,account_type,course_id,username,display_name,active,registered_by,created_at,version) VALUES
('44444444-4444-4444-4444-444444444444','COURSE','33333333-3333-3333-3333-333333333333','synthetic.course','Synthetic course',true,'11111111-1111-1111-1111-111111111111',now(),0);
INSERT INTO audit_logs VALUES ('55555555-5555-5555-5555-555555555555','22222222-2222-2222-2222-222222222222','TEST','USER','22222222-2222-2222-2222-222222222222','synthetic',now());
INSERT INTO user_second_factors(user_id,secret_ciphertext,last_counter,recovery_hashes) VALUES
('11111111-1111-1111-1111-111111111111',decode('010203','hex'),42,'synthetic-recovery-hashes');
INSERT INTO management_recovery_keys VALUES ('11111111-1111-1111-1111-111111111111',repeat('a',64),0,now(),now()+interval '1 day',null);
'@
  [IO.File]::WriteAllText($seed,$text,(New-Object Text.UTF8Encoding($false)))
  $null=SqlFile 'mkoperation_staging' $seed
  $schema=Join-Path $fixture 'schema.dump'
  $null=Native 'pg_dump.exe' @('-h','127.0.0.1','-p',"$port",'-U','postgres','--schema-only','--format=custom','--no-owner','--no-privileges','-d','mkoperation_staging') -OutputFile $schema
  $id='a'*32;$candidate='unifef_reset_'+$id;$archive='unifef_before_reset_'+$id
  $null=Sql 'postgres' ('CREATE DATABASE '+$candidate+' OWNER unifef_preview')
  $null=Native 'pg_restore.exe' @('-h','127.0.0.1','-p',"$port",'-U','postgres','--exit-on-error','--single-transaction','--no-owner','--no-privileges','--role=unifef_preview',('--dbname='+$candidate),$schema)
  foreach($table in @('app_users','user_second_factors','management_recovery_keys','flyway_schema_history')){
    $where='';if($table -eq 'app_users'){$where=" WHERE username='paulo.candido'"}elseif($table -ne 'flyway_schema_history'){$where=" WHERE user_id=(SELECT id FROM app_users WHERE username='paulo.candido')"}
    $binary=Join-Path $fixture ($table+'.bin')
    $pgArgs=@('-X','-qAt','-h','127.0.0.1','-p',"$port",'-U','postgres','-v','ON_ERROR_STOP=1')
    $null=Native 'psql.exe' ($pgArgs+@('-d','mkoperation_staging','-c',"COPY (SELECT * FROM public.$table$where) TO STDOUT WITH (FORMAT binary)")) -OutputFile $binary
    $null=Native 'psql.exe' ($pgArgs+@('-d',$candidate,'-c',"COPY public.$table FROM STDIN WITH (FORMAT binary)")) -InputFile $binary
    $verify=Join-Path $fixture 'verify.bin'
    $null=Native 'psql.exe' ($pgArgs+@('-d',$candidate,'-c',"COPY (SELECT * FROM public.$table) TO STDOUT WITH (FORMAT binary)")) -OutputFile $verify
    Check ((Get-FileHash -LiteralPath $binary).Hash -ceq (Get-FileHash -LiteralPath $verify).Hash)
  }
  $verifySql=Join-Path $root 'deployment/linux/verify-presentation-database.sql'
  $swapSql=Join-Path $root 'deployment/linux/swap-presentation-database.sql'
  $null=SqlFile $candidate $verifySql @('-v','keep_username=paulo.candido');$checks++
  $null=SqlFile $candidate $verifySql @('-v','keep_username=other') -Reject;$checks++
  $null=Sql $candidate 'DELETE FROM audit_logs' -Reject;$checks++
  $null=Sql $candidate "INSERT INTO courses VALUES ('66666666-6666-6666-6666-666666666666','Unexpected',true,now(),0)"
  $null=SqlFile $candidate $verifySql @('-v','keep_username=paulo.candido') -Reject;$checks++
  $null=Sql $candidate 'DELETE FROM courses'
  $oldOid=Sql 'postgres' "SELECT oid FROM pg_database WHERE datname='mkoperation_staging'"
  $newOid=Sql 'postgres' "SELECT oid FROM pg_database WHERE datname='$candidate'"
  $vars=@('-v',"incoming=$candidate",'-v',"outgoing=$archive",'-v',"incoming_oid=$newOid",'-v','swap_mode=apply')
  $null=SqlFile 'postgres' $swapSql ($vars+@('-v','current_oid=0')) -Reject
  Check ((Sql 'postgres' "SELECT oid FROM pg_database WHERE datname='mkoperation_staging'") -ceq $oldOid)
  $null=SqlFile 'postgres' $swapSql ($vars+@('-v',"current_oid=$oldOid"))
  Check ((Sql 'postgres' "SELECT oid FROM pg_database WHERE datname='mkoperation_staging'") -ceq $newOid)
  Check ((Sql 'mkoperation_staging' "SELECT count(*)=1 AND bool_and(username='paulo.candido') FROM app_users") -ceq 't')
  Check ((Sql 'mkoperation_staging' 'SELECT (SELECT count(*) FROM courses)=0 AND (SELECT count(*) FROM instagram_accounts)=0 AND (SELECT count(*) FROM audit_logs)=0') -ceq 't')
  Check ((Sql 'postgres' "SELECT NOT datallowconn AND pg_get_userbyid(datdba)='postgres' FROM pg_database WHERE datname='$archive'") -ceq 't')
  $null=SqlFile 'postgres' $swapSql @('-v',"incoming=$archive",'-v',"outgoing=$candidate",'-v',"current_oid=$newOid",'-v',"incoming_oid=$oldOid",'-v','swap_mode=rollback')
  Check ((Sql 'postgres' "SELECT oid FROM pg_database WHERE datname='mkoperation_staging'") -ceq $oldOid)
  Check ((Sql 'mkoperation_staging' 'SELECT (SELECT count(*) FROM app_users)=2 AND (SELECT count(*) FROM audit_logs)=1 AND (SELECT count(*) FROM instagram_accounts)=1') -ceq 't')
  Write-Output ($checks.ToString()+' verificacoes PostgreSQL 17 aprovadas: acesso/MFA preservados, base vazia, auditoria imutavel, recusa de destino/OID e troca/retorno atomicos. Somente cluster sintetico isolado.')
}finally{
  if($started){$null=Native 'pg_ctl.exe' @('stop','-w','-m','fast','-D',$data);$started=$false}
  if(Test-Path -LiteralPath $fixture){
    $resolved=(Resolve-Path -LiteralPath $fixture).ProviderPath.TrimEnd('\')
    if([IO.Path]::GetDirectoryName($resolved) -cne $base -or [IO.Path]::GetFileName($resolved) -notmatch '^presentation-reset-test-[a-f0-9]{32}$'){throw 'Limpeza temporaria recusada.'}
    Remove-Item -LiteralPath $resolved -Recurse -Force
  }
}
