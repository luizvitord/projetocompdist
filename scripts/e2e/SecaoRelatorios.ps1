# Secao "relatorios": exportacao de alunos em CSV e PDF (so ADMIN) e os relatorios gerais em JSON,
# CSV e PDF. Os textos com acento sao montados com [char] (arquivo so ASCII).

$CabecalhoCsvAlunos = [char]0xFEFF + 'Matr' + [char]0x00ED + 'cula;Nome;Data de nascimento;Turma;Situa' + [char]0x00E7 + [char]0x00E3 + 'o da matr' + [char]0x00ED + 'cula'

# Confere status, Content-Type e o nome do arquivo de um download
function Test-Download($Resposta, [string]$Descricao, [string]$Prefixo, [string]$Formato) {
    Test-Status $Resposta 200 $Descricao
    $tipo = 'text/csv*'
    if ($Formato -eq 'pdf') { $tipo = 'application/pdf*' }
    Test-Condicao ($Descricao + ': Content-Type') ($Resposta.ContentType -like $tipo) ('Content-Type: ' + $Resposta.ContentType)
    Test-Condicao ($Descricao + ': anexo com o nome do arquivo') `
        ([string]$Resposta.Headers['Content-Disposition'] -match ('^attachment; filename="' + $Prefixo + '-\d{8}\.' + $Formato + '"')) `
        ('Content-Disposition: ' + (Format-Valor $Resposta.Headers['Content-Disposition']))
    if ($Formato -eq 'pdf') {
        Test-Condicao ($Descricao + ': comeca com %PDF') ($Resposta.Texto.StartsWith('%PDF')) ''
    }
}

function Test-ExportacaoAlunos {
    $base = Initialize-Base
    $aluno = $base.Alunos[0].Aluno

    $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/exportar?formato=csv&busca=' + $aluno.matricula)
    Test-Download $r 'GET /api/alunos/exportar?formato=csv (com a busca da listagem)' 'alunos' 'csv'
    $linhas = @($r.Texto -split "`r`n" | Where-Object { $_ })
    Test-Condicao 'CSV com BOM e o cabecalho das colunas' ($linhas.Count -gt 0 -and $linhas[0] -eq $CabecalhoCsvAlunos) ('primeira linha: ' + $linhas[0])
    Test-Valor 'CSV traz so o aluno da busca' 2 $linhas.Count
    Test-Condicao 'Linha do aluno: matricula, nome, turma e situacao' `
        ($linhas.Count -ge 2 -and $linhas[1] -like ($aluno.matricula + ';' + $aluno.nome + ';*;' + $base.Turma.codigo + ';Ativa')) ('linha: ' + $linhas[1])
    Test-Condicao 'CSV sem e-mail nem telefone (LGPD)' `
        (-not ($r.Texto.Contains([string]$aluno.email)) -and -not ($r.Texto.Contains([string]$aluno.telefone))) ''

    $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/exportar?formato=pdf&turmaId=' + $base.Turma.id)
    Test-Download $r 'GET /api/alunos/exportar?formato=pdf (filtro de turma)' 'alunos' 'pdf'

    $r = Invoke-Api -Metodo GET -Caminho '/api/alunos/exportar?formato=xlsx'
    Test-ErroValidacao $r @('formato') 'GET /api/alunos/exportar com formato desconhecido'

    $u = Initialize-Usuarios
    $r = Invoke-Api -Metodo GET -Caminho '/api/alunos/exportar?formato=csv' -Token $u.Professor.Token
    Test-Erro $r 403 'PROFESSOR: GET /api/alunos/exportar'
    $r = Invoke-Api -Metodo GET -Caminho '/api/alunos/exportar?formato=csv' -Token $u.Aluno.Token
    Test-Erro $r 403 'ALUNO: GET /api/alunos/exportar'
}

function Invoke-SecaoRelatorios {
    Initialize-Admin
    Test-ExportacaoAlunos
}
