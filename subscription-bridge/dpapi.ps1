# Windows 로그인 사용자의 DPAPI로 인증 자료를 암호화합니다.
# 비밀 값은 명령행 인수가 아니라 표준 입력으로 받고 Node 자식 프로세스에만 반환합니다.
param([switch]$JsonLines)

$ErrorActionPreference = 'Stop'
[Console]::InputEncoding = New-Object System.Text.UTF8Encoding($false)
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)

function Invoke-CredentialProtection($taskRequest) {
    if ($taskRequest.operation -eq 'encrypt') {
        $taskBytes = [System.Text.Encoding]::UTF8.GetBytes([string]$taskRequest.data)
        try {
            $taskEncrypted = [System.Security.Cryptography.ProtectedData]::Protect(
                $taskBytes, $null, [System.Security.Cryptography.DataProtectionScope]::CurrentUser)
            return [Convert]::ToBase64String($taskEncrypted)
        } finally { [Array]::Clear($taskBytes, 0, $taskBytes.Length) }
    } elseif ($taskRequest.operation -eq 'decrypt') {
        $taskBytes = [Convert]::FromBase64String([string]$taskRequest.data)
        $taskPlain = [System.Security.Cryptography.ProtectedData]::Unprotect(
            $taskBytes, $null, [System.Security.Cryptography.DataProtectionScope]::CurrentUser)
        try {
            if ($JsonLines) { return [Convert]::ToBase64String($taskPlain) }
            return [System.Text.Encoding]::UTF8.GetString($taskPlain)
        } finally { [Array]::Clear($taskPlain, 0, $taskPlain.Length) }
    } else {
        throw 'Unsupported operation'
    }
}

try {
    Add-Type -AssemblyName System.Security
    if ($JsonLines) {
        while ($null -ne ($taskLine = [Console]::In.ReadLine())) {
            try {
                $taskRequest = ConvertFrom-Json -InputObject $taskLine
                [Console]::Out.WriteLine((Invoke-CredentialProtection $taskRequest))
                [Console]::Out.Flush()
            } finally {
                $taskLine = $null
                $taskRequest = $null
            }
        }
    } else {
        $taskRequest = [Console]::In.ReadToEnd() | ConvertFrom-Json
        [Console]::Out.Write((Invoke-CredentialProtection $taskRequest))
    }
} catch {
    # 예외 원문이나 입력을 출력하면 인증 토큰이 노출될 수 있으므로 고정 문구만 사용합니다.
    [Console]::Error.Write('Windows credential protection failed.')
    exit 1
}
