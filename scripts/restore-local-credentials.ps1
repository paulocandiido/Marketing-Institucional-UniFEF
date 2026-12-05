# Recreate only the private files used by the existing Windows launchers.
# Secret fields in the CLIXML stay protected by the original Windows account.
$ErrorActionPreference = 'Stop'
if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
    throw 'Os registros locais usam a protecao de dados do Windows.'
}
$root = Split-Path -Parent $PSScriptRoot
$paths = [ordered]@{
    MKOP_LOCAL_DEMO_MFA_CLIXML_BASE64 = 'demo/mfa-key.xml'
    MKOP_LOCAL_LAB_CONFIG_CLIXML_BASE64 = 'instagram-lab/secrets.xml'
    MKOP_LOCAL_LAB_OPERATOR_CLIXML_BASE64 = 'instagram-lab/test-operator.xml'
    MKOP_LOCAL_SSH_PROFILE_BASE64 = 'vps-access/ssh-auth.json'
    MKOP_LOCAL_SSH_KNOWN_HOSTS_BASE64 = 'vps-access/known_hosts'
}
$records = @{}
foreach ($line in [IO.File]::ReadLines((Join-Path $root '.env'))) {
    if ($line -cmatch '^(MKOP_LOCAL_[A-Z_0-9]+)=(.*)$' -and $paths.Contains($Matches[1])) {
        $name = $Matches[1]
        if ($records.ContainsKey($name)) { throw "Campo duplicado no .env: $name" }
        $records[$name] = [Convert]::FromBase64String($Matches[2])
    }
}

$owner = [Security.Principal.WindowsIdentity]::GetCurrent().User
$system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
$acl = [Security.AccessControl.FileSecurity]::new()
$acl.SetAccessRuleProtection($true, $false)
foreach ($sid in $owner, $system) {
    $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new($sid, 'FullControl', 'Allow'))
}

$runtime = Join-Path $root '.local'
$restored = 0
foreach ($name in $paths.Keys) {
    $bytes = $records[$name]
    if ($null -eq $bytes -or $bytes.Length -eq 0) { continue }
    $target = Join-Path $runtime $paths[$name]
    $folder = Split-Path -Parent $target
    foreach ($path in $runtime, $folder, $target) {
        $entry = Get-Item -LiteralPath $path -Force -ErrorAction SilentlyContinue
        if ($entry -and $entry.LinkType) { throw "Caminho redirecionado recusado: $path" }
    }
    if ([IO.File]::Exists($target)) {
        if ([Convert]::ToBase64String([IO.File]::ReadAllBytes($target)) -cne [Convert]::ToBase64String($bytes)) {
            throw "A configuracao existente diverge do .env: $($paths[$name])."
        }
        continue
    }
    [void][IO.Directory]::CreateDirectory($folder)
    $temp = [IO.FileInfo]::new((Join-Path $folder ([guid]::NewGuid().ToString('N') + '.tmp')))
    try {
        $mode = [IO.FileMode]::CreateNew
        $rights = [Security.AccessControl.FileSystemRights]::FullControl
        if ($PSVersionTable.PSEdition -eq 'Core') {
            $stream = [IO.FileSystemAclExtensions]::Create($temp, $mode, $rights, 'None', 4096, 'None', $acl)
        } else {
            $stream = [IO.FileStream]::new($temp.FullName, $mode, $rights, 'None', 4096, 'None', $acl)
        }
        try { $stream.Write($bytes, 0, $bytes.Length) } finally { $stream.Dispose() }
        [IO.File]::Move($temp.FullName, $target)
        $restored++
    } finally {
        if ([IO.File]::Exists($temp.FullName)) { [IO.File]::Delete($temp.FullName) }
    }
}
Write-Output "Arquivos de configuracao restaurados: $restored."
