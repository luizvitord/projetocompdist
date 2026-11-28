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
    Test-RelatoriosGerais
}

# Os 5 relatorios gerais em JSON, CSV e PDF, com uma turma propria (2 alunos, uma prova, uma chamada)
function Test-RelatoriosGerais {
    $ano = Get-AnoLetivo
    $disciplina = New-Disciplina
    $professor = New-Professor
    $turma = New-Turma -Capacidade 40
    Set-Oferta $turma.id $disciplina.id $professor.id | Out-Null
    $alunos = @()
    foreach ($n in 1..2) {
        $aluno = New-Aluno
        New-Matricula $aluno $turma.id | Out-Null
        $alunos += $aluno
    }
    Wait-OfertaNoEscolar $alunos[0].id $disciplina.id 'Relatorios: oferta replicada no gestao-escolar-service'
    $prova = New-Avaliacao $turma.id $disciplina.id 1 'PROVA'
    Add-Notas $prova.id @(@{ Aluno = $alunos[0]; Valor = 9 }, @{ Aluno = $alunos[1]; Valor = 4 }) | Out-Null
    New-Chamada $turma.id $disciplina.id (Get-Hoje) @(@{ Aluno = $alunos[0]; Status = 'PRESENTE' }, @{ Aluno = $alunos[1]; Status = 'FALTA' }) | Out-Null

    # 1. Frequencia por turma (relatorio existente, agora com exportacao)
    $caminho = '/api/frequencias/relatorio?turmaId=' + $turma.id
    $r = Invoke-Api -Metodo GET -Caminho $caminho
    Test-Status $r 200 'Frequencia por turma em JSON'
    $segundo = @($r.Json.alunos | Where-Object { $_.alunoId -eq $alunos[1].id }) | Select-Object -First 1
    Test-Condicao 'Frequencia: o aluno com falta esta abaixo do minimo' ($null -ne $segundo -and $segundo.abaixoDoMinimo) (Format-Valor $segundo)
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=csv')) 'Frequencia por turma em CSV' ('frequencia-turma-' + $turma.id) 'csv'
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=pdf')) 'Frequencia por turma em PDF' ('frequencia-turma-' + $turma.id) 'pdf'

    # 2. Desempenho por turma e disciplina
    $caminho = '/api/relatorios/desempenho?turmaId=' + $turma.id
    $r = Invoke-Api -Metodo GET -Caminho $caminho
    Test-Status $r 200 'Desempenho em JSON'
    $linha = @($r.Json.disciplinas | Where-Object { $_.disciplinaId -eq $disciplina.id }) | Select-Object -First 1
    Test-Condicao 'Desempenho: media 6,5, maior 9, menor 4, um aprovado e um em recuperacao' `
        ($null -ne $linha -and [decimal]$linha.mediaTurma -eq 6.5 -and [decimal]$linha.maiorMedia -eq 9 -and [decimal]$linha.menorMedia -eq 4 `
            -and $linha.aprovados -eq 1 -and $linha.emRecuperacao -eq 1 -and $linha.reprovados -eq 0) (Format-Valor $linha)
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=csv')) 'Desempenho em CSV' ('desempenho-' + $turma.codigo) 'csv'
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=pdf')) 'Desempenho em PDF' ('desempenho-' + $turma.codigo) 'pdf'

    # 3. Ocupacao das turmas
    $caminho = '/api/relatorios/ocupacao?anoLetivo=' + $ano
    $r = Invoke-Api -Metodo GET -Caminho $caminho
    Test-Status $r 200 'Ocupacao em JSON'
    $linha = @($r.Json.turmas | Where-Object { $_.turmaId -eq $turma.id }) | Select-Object -First 1
    Test-Condicao 'Ocupacao: 2 matriculados de 40, 38 vagas' ($null -ne $linha -and $linha.matriculados -eq 2 -and $linha.vagas -eq 38) (Format-Valor $linha)
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=csv')) 'Ocupacao em CSV' ('ocupacao-turmas-' + $ano) 'csv'
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=pdf')) 'Ocupacao em PDF' ('ocupacao-turmas-' + $ano) 'pdf'

    # 4. Carga horaria dos professores (gestao-administrativa-service)
    $caminho = '/api/relatorios/carga-horaria?anoLetivo=' + $ano
    $r = Invoke-Api -Metodo GET -Caminho $caminho
    Test-Status $r 200 'Carga horaria dos professores em JSON'
    $linha = @($r.Json.professores | Where-Object { $_.professorId -eq $professor.id }) | Select-Object -First 1
    Test-Condicao 'Carga horaria: o professor da turma aparece com 1 turma e sem aulas na grade' ($null -ne $linha -and $linha.turmas -eq 1 -and $linha.aulasPorSemana -eq 0) (Format-Valor $linha)
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=csv')) 'Carga horaria em CSV' ('carga-horaria-' + $ano) 'csv'
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=pdf')) 'Carga horaria em PDF' ('carga-horaria-' + $ano) 'pdf'

    # 5. Visao geral (escolar + totais da administrativa)
    $caminho = '/api/relatorios/visao-geral?anoLetivo=' + $ano
    $r = Invoke-Api -Metodo GET -Caminho $caminho
    Test-Status $r 200 'Visao geral em JSON'
    Test-Condicao 'Visao geral traz os totais da administrativa' ($r.Json.dadosAdministrativosDisponiveis -and [int]$r.Json.professores -ge 1 -and [int]$r.Json.disciplinas -ge 1) (Get-Resumo $r)
    Test-Condicao 'Visao geral conta os alunos e as matriculas ativas' ([int]$r.Json.alunos -ge 2 -and [int]$r.Json.matriculasAtivas -ge 2) (Get-Resumo $r)
    Test-Condicao 'Visao geral traz frequencia media e media geral' ($null -ne $r.Json.frequenciaMedia -and $null -ne $r.Json.mediaGeral) (Get-Resumo $r)
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=csv')) 'Visao geral em CSV' ('visao-geral-' + $ano) 'csv'
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '&formato=pdf')) 'Visao geral em PDF' ('visao-geral-' + $ano) 'pdf'

    # 6. Permissoes: os relatorios gerais sao so da coordenacao; a frequencia da turma continua do professor
    $u = Initialize-Usuarios
    foreach ($rel in @('visao-geral', 'ocupacao', 'carga-horaria', ('desempenho?turmaId=' + $turma.id))) {
        $r = Invoke-Api -Metodo GET -Caminho ('/api/relatorios/' + $rel) -Token $u.Professor.Token
        Test-Erro $r 403 ('PROFESSOR: GET /api/relatorios/' + $rel)
    }
    $r = Invoke-Api -Metodo GET -Caminho ('/api/frequencias/relatorio?turmaId=' + $turma.id + '&formato=csv') -Token $u.Professor.Token
    Test-Status $r 200 'PROFESSOR: frequencia da turma em CSV'
    $r = Invoke-Api -Metodo GET -Caminho '/api/relatorios/ocupacao?formato=doc'
    Test-ErroValidacao $r @('formato') 'GET /api/relatorios/ocupacao com formato desconhecido'
}
