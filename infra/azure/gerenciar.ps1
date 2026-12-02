param(
    [Parameter(Mandatory=$true)]
    [ValidateSet('check','provision','status','install','admin-access','start','stop','delete')]
    [string]$Acao,
    [Parameter(Mandatory=$true)][string]$Subscription,
    [Parameter(Mandatory=$true)][string]$Tenant,
    [string]$ConfigDir = (Join-Path $PSScriptRoot '../../.azure-state/cli'),
    [string]$AzCli = 'az',
    [string]$Regiao = 'eastus2',
    [string]$VmSize = 'Standard_D2s_v5',
    [string]$Grupo = 'distrischool-demo',
    [string]$EnvFile = '.env.azure',
    [string]$ReleaseTag,
    [switch]$ConfirmarExclusao
)
$ErrorActionPreference = 'Stop'
$arguments = @((Join-Path $PSScriptRoot 'manage.py'), $Acao,
    '--subscription', $Subscription, '--tenant', $Tenant, '--config-dir', $ConfigDir,
    '--az-cli', $AzCli, '--location', $Regiao, '--vm-size', $VmSize,
    '--group', $Grupo, '--env-file', $EnvFile)
if ($ReleaseTag) { $arguments += @('--release-tag', $ReleaseTag) }
if ($ConfirmarExclusao) { $arguments += '--confirm-delete' }
& python @arguments
if ($LASTEXITCODE -ne 0) { throw 'Operacao Azure falhou. Consulte a mensagem acima.' }
