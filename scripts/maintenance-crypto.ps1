# Internal streaming format. DPAPI authenticates every ordered chunk, bound to
# this file's salt, total length and chunk index. No plaintext key is persisted.
Add-Type -AssemblyName System.Security
function Protect-MaintenanceDump([string]$InputPath,[string]$OutputPath){
    $input=[IO.File]::OpenRead($InputPath);$output=$null
    try{
        $output=[IO.File]::Open($OutputPath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
        $writer=[IO.BinaryWriter]::new($output);$salt=New-Object byte[] 16;$random=[Security.Cryptography.RandomNumberGenerator]::Create();try{$random.GetBytes($salt)}finally{$random.Dispose()}
        $writer.Write([Text.Encoding]::ASCII.GetBytes('CUDBK001'));$writer.Write($salt);$writer.Write([long]$input.Length)
        $buffer=New-Object byte[] 1048576;[long]$index=0
        while($input.Position -lt $input.Length){
            $length=[int][Math]::Min($buffer.Length,$input.Length-$input.Position);$offset=0
            while($offset -lt $length){$read=$input.Read($buffer,$offset,$length-$offset);if($read -eq 0){throw 'Unexpected backup end'};$offset+=$read}
            $plain=New-Object byte[] $length;[Array]::Copy($buffer,$plain,$length)
            [byte[]]$entropy=$salt+[BitConverter]::GetBytes([long]$input.Length)+[BitConverter]::GetBytes($index)
            $sealed=[Security.Cryptography.ProtectedData]::Protect($plain,$entropy,[Security.Cryptography.DataProtectionScope]::CurrentUser)
            $writer.Write([int]$sealed.Length);$writer.Write($sealed);[Array]::Clear($plain,0,$plain.Length);$index++
        }
        $writer.Flush();[Array]::Clear($buffer,0,$buffer.Length)
    }finally{if($output){$output.Dispose()};$input.Dispose()}
}
function Unprotect-MaintenanceDump([string]$InputPath,[string]$OutputPath){
    $input=[IO.File]::OpenRead($InputPath);$output=$null
    try{
        $reader=[IO.BinaryReader]::new($input)
        if([Text.Encoding]::ASCII.GetString($reader.ReadBytes(8)) -cne 'CUDBK001'){throw 'Invalid backup format'}
        $salt=$reader.ReadBytes(16);$total=$reader.ReadInt64()
        if($salt.Length -ne 16 -or $total -lt 0 -or $total -gt 1099511627776){throw 'Invalid backup length'}
        $output=[IO.File]::Open($OutputPath,[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None);[long]$index=0
        while($output.Length -lt $total){
            $length=$reader.ReadInt32();if($length -lt 1 -or $length -gt 2097152){throw 'Invalid encrypted chunk'}
            $sealed=$reader.ReadBytes($length);if($sealed.Length -ne $length){throw 'Truncated backup'}
            [byte[]]$entropy=$salt+[BitConverter]::GetBytes($total)+[BitConverter]::GetBytes($index)
            $plain=[Security.Cryptography.ProtectedData]::Unprotect($sealed,$entropy,[Security.Cryptography.DataProtectionScope]::CurrentUser)
            $expected=[int][Math]::Min(1048576,$total-$output.Length)
            if($plain.Length -ne $expected){throw 'Invalid plaintext chunk'}
            $output.Write($plain,0,$plain.Length);[Array]::Clear($plain,0,$plain.Length);$index++
        }
        if($input.Position -ne $input.Length){throw 'Unexpected backup trailer'}
    }finally{if($output){$output.Dispose()};$input.Dispose()}
}
