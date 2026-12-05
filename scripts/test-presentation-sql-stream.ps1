param()
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$base=[IO.Path]::GetFullPath((Join-Path $root '.local'))
$fixture=Join-Path $base ('sql-stream-test-'+[guid]::NewGuid().ToString('N'))
$kit=Join-Path $fixture 'private-kit'
New-Item -ItemType Directory -Path $kit -Force|Out-Null
$utf8=New-Object Text.UTF8Encoding($false)
try{
  $source=(Get-Content -LiteralPath (Join-Path $root 'deployment/linux/reset-presentation-database.sh') -Raw).Replace("`r`n","`n")
  $swap=[regex]::Match($source,'(?ms)^swap\(\)\{.*?^\}').Value
  $verify=[regex]::Match($source,'(?m)^"\$\{psql\[@\]\}" -d "\$candidate" -v keep_username=.*$').Value
  if(-not $swap -or -not $verify){throw 'Production SQL consumers not found.'}
  foreach($name in @('swap-presentation-database.sql','verify-presentation-database.sql')){
    [IO.File]::WriteAllText((Join-Path $kit $name),(Get-Content -LiteralPath (Join-Path $root ('deployment/linux/'+$name)) -Raw).Replace("`r`n","`n"),$utf8)
  }
  $header=@'
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
kit=$(cd private-kit && pwd -P)
trace=$(pwd -P)/trace.txt
candidate=unifef_reset_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
mock_psql(){
  for item in "$@"; do
    case "$item" in -f|--file*) return 77;; esac
  done
  input=$(cat)
  if [[ $input == *'unifef.keep_username'* ]]; then echo verify >> "$trace"
  elif [[ $input == *'unifef.incoming'* ]]; then echo swap >> "$trace"
  else return 78;fi
}
psql=(mock_psql)
'@
  $footer=@'
swap incoming outgoing 100 200 apply
VERIFY_TOKEN
[[ $(cat "$trace") == $'swap\nverify' ]]
if mock_psql -f "$kit/verify-presentation-database.sql" </dev/null; then exit 79; fi
printf '3 SQL_STREAM_CHECKS_OK: production SQL passed on stdin; private-path access refused by the child.\n'
'@
  $body=$header+"`n"+$swap+"`n"+$footer.Replace('VERIFY_TOKEN',$verify)
  $path=Join-Path $fixture 'test.sh'
  [IO.File]::WriteAllText($path,$body.Replace("`r`n","`n"),$utf8)
  & 'C:\Program Files\Git\bin\bash.exe' $path
  if($LASTEXITCODE -ne 0){throw 'SQL stdin protocol failed.'}
}finally{
  $resolved=(Resolve-Path -LiteralPath $fixture).ProviderPath.TrimEnd('\')
  if([IO.Path]::GetDirectoryName($resolved) -cne $base -or [IO.Path]::GetFileName($resolved) -notmatch '^sql-stream-test-[a-f0-9]{32}$'){throw 'Temporary fixture path not verified.'}
  Remove-Item -LiteralPath $resolved -Recurse -Force
}
