param(
    [Parameter(Mandatory=$true)]
    [ValidateSet('check','provision','status','install','start','stop','delete')]
    [string]$Acao,
    [Parameter(Mandatory=$true)][string]$Perfil,
    [Parameter(Mandatory=$true)][string]$Conta,
    [string]$EnvFile = '.env.aws',
    [string]$ReleaseTag,
    [switch]$ConfirmarExclusao
)
$ErrorActionPreference = 'Stop'
$arguments = @((Join-Path $PSScriptRoot 'manage.py'), $Acao, '--profile', $Perfil, '--account-id', $Conta, '--env-file', $EnvFile)
if ($ReleaseTag) { $arguments += @('--release-tag', $ReleaseTag) }
if ($ConfirmarExclusao) { $arguments += '--confirm-delete' }
& python @arguments
if ($LASTEXITCODE -ne 0) { throw 'Operacao AWS falhou. Consulte a mensagem acima.' }
