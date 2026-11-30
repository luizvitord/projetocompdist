# Teste isolado da barreira E2E: nenhuma chamada HTTP, SQL ou Docker e executada.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '../e2e/Nucleo.ps1')
. (Join-Path $PSScriptRoot '../e2e/Dados.ps1')

function Assert-Simulado([bool]$Condicao, [string]$Mensagem) {
    if (-not $Condicao) { throw $Mensagem }
}
function Assert-Condicao([string]$Descricao, [bool]$Condicao, [string]$Detalhe) {
    Assert-Simulado $Condicao ($Descricao + ': ' + $Detalhe)
}
function Assert-Preparacao($Resposta, [int]$Status, [string]$Descricao) {
    Assert-Simulado ($Resposta.Status -eq $Status) $Descricao
}
function Start-Sleep { param([int]$Milliseconds) }
function Invoke-PsqlAdministrativa([string]$Sql) {
    $script:SqlOrigem = $Sql
    return '2026-11-28T21:52:49.123456789Z'
}
function Invoke-PsqlEscolar([string]$Sql) {
    $script:SqlReplica = $Sql
    $script:ConsultasReplica++
    return $script:Marcos[[math]::Min($script:ConsultasReplica - 1, $script:Marcos.Count - 1)]
}
function Invoke-Api([string]$Metodo, [string]$Caminho) {
    # Antes da primeira consulta de replica, a oferta veio de um fallback HTTP recente.
    $presente = $true
    if ($script:ConsultasReplica -gt 0) {
        $presente = $script:Ofertas[[math]::Min($script:ConsultasReplica - 1, $script:Ofertas.Count - 1)]
    }
    $disciplinas = @()
    if ($presente) { $disciplinas = @([pscustomobject]@{ disciplinaId = 10 }) }
    return [pscustomobject]@{
        Status = 200
        Json = [pscustomobject]@{
            matriculas = @([pscustomobject]@{ turmaId = 7 }, [pscustomobject]@{ turmaId = 15 })
            disciplinas = $disciplinas
        }
    }
}
function Test-Cenario([string]$Nome, $Marcos, $Ofertas, [int]$ConsultasEsperadas) {
    $script:Marcos = $Marcos
    $script:Ofertas = $Ofertas
    $script:ConsultasReplica = 0
    $script:SqlOrigem = ''
    $script:SqlReplica = ''
    Wait-OfertaNoEscolar 23 10 $Nome
    Assert-Simulado ($script:ConsultasReplica -eq $ConsultasEsperadas) ($Nome + ': aceitou o snapshot antes da convergencia esperada')
    Assert-Simulado ($script:SqlOrigem -match "payload\s*->>\s*'occurredAt'") 'O marco deve vir do occurredAt do payload'
    Assert-Simulado ($script:SqlOrigem -match "topico\s*=\s*'schedule.updated'") 'O marco deve filtrar schedule.updated'
    Assert-Simulado ($script:SqlOrigem -match "chave\s*=\s*'15'") 'O marco deve filtrar a turma atual do aluno'
    Assert-Simulado ($script:SqlReplica -match 'id\s*=\s*15') 'A consulta deve verificar a turma correta na replica'
    Assert-Simulado ($script:SqlReplica -match '2026-11-28T21:52:49\.123456Z') 'O marco deve truncar nanos para micros mantendo UTC'
    Assert-Simulado ($script:SqlReplica -match 'ultimo_evento_em\s*>=') 'A replica deve alcancar o evento esperado'
    Write-Host ('OK: ' + $Nome)
}

# Fallback possui oferta, mas ainda nao existe evento aplicado; o CRIADA antigo a remove;
# somente o evento da oferta satisfaz o marco e devolve a disciplina esperada.
Test-Cenario 'fallback seguido de evento antigo nao libera preparo' @('0', '0', '1') @($true, $false, $true) 3
# Ter alcancado o marco sem a disciplina esperada tambem nao satisfaz a prontidao.
Test-Cenario 'marco sem disciplina ainda nao libera preparo' @('1', '1') @($false, $true) 2
Test-Cenario 'replica atual e oferta presentes liberam imediatamente' @('1') @($true) 1
