# Compatibilidade: Windows PowerShell 5.1 e PowerShell 7.
[CmdletBinding()]
param(
    [string]$OutputPath = (Join-Path $PSScriptRoot "../.env"),
    [string]$KubernetesDir
)
$ErrorActionPreference = "Stop"
$scriptPath = Join-Path $PSScriptRoot "configurar-env.py"
$pythonArgs = @($scriptPath, "--output", $OutputPath)
if ($KubernetesDir) { $pythonArgs += @("--kubernetes-dir", $KubernetesDir) }
if (Get-Command py -ErrorAction SilentlyContinue) {
    & py -3 @pythonArgs
} elseif (Get-Command python3 -ErrorAction SilentlyContinue) {
    & python3 @pythonArgs
} elseif (Get-Command python -ErrorAction SilentlyContinue) {
    & python @pythonArgs
} else {
    throw "Instale Python 3 para configurar o ambiente."
}
if ($LASTEXITCODE -ne 0) { throw "Falha ao configurar o ambiente; consulte a mensagem acima." }
