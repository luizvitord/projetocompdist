# Secao "notas-avaliacao": notas de uma avaliacao na tela (lancar, ver, corrigir, historico),
# exportacao em CSV e PDF e o boletim detalhado do aluno, com as permissoes do portal.
# Os textos com acento sao montados com [char] (arquivo so ASCII).

$CabecalhoCsvNotas = 'Aluno;Matr' + [char]0x00ED + 'cula;Nota;Nota m' + [char]0x00E1 + 'xima;Situa' + [char]0x00E7 + [char]0x00E3 + 'o'
$SituacaoLancada = 'Lan' + [char]0x00E7 + 'ada'

function Get-NotasAvaliacao($AvaliacaoId, [string]$Descricao) {
    $r = Invoke-Api -Metodo GET -Caminho ('/api/avaliacoes/' + $AvaliacaoId + '/notas/relatorio')
    Test-Status $r 200 $Descricao
    return $r.Json
}

function Get-LinhaDoAluno($Relatorio, $Aluno) {
    return (@($Relatorio.alunos) | Where-Object { [string]$_.alunoId -eq [string]$Aluno.id } | Select-Object -First 1)
}

function Invoke-SecaoNotasAvaliacao {
    Initialize-Admin
    $disciplina = New-Disciplina
    $professor = New-Professor
    $turma = New-Turma -Capacidade 40
    Set-Oferta $turma.id $disciplina.id $professor.id | Out-Null
    $ana = New-Aluno
    $matAna = New-Matricula $ana $turma.id
    $bruno = New-Aluno
    New-Matricula $bruno $turma.id | Out-Null
    Wait-OfertaNoEscolar $ana.id $disciplina.id 'Notas: oferta replicada no gestao-escolar-service'
    $prova = New-Avaliacao $turma.id $disciplina.id 1 'PROVA'

    # 1. Antes de lancar: todos pendentes, sem media
    $rel = Get-NotasAvaliacao $prova.id 'Ver notas antes do lancamento'
    Test-Condicao 'Ver notas: 2 alunos pendentes, sem media, nota maxima 10' `
        ($rel.totalAlunos -eq 2 -and $rel.pendentes -eq 2 -and $null -eq $rel.media -and [decimal]$rel.notaMaxima -eq 10) (Format-Valor $rel)

    # 2. Lanca so a Ana; o Bruno continua pendente
    Add-Notas $prova.id @(@{ Aluno = $ana; Valor = 7 }) | Out-Null
    $r = Invoke-Api -Metodo GET -Caminho ('/api/avaliacoes/' + $prova.id + '/notas')
    Test-Status $r 200 'GET /api/avaliacoes/{id}/notas (notas ja lancadas)'
    $notaAna = @($r.Json) | Where-Object { [string]$_.matriculaId -eq [string]$matAna.id } | Select-Object -First 1
    Test-Condicao 'A nota lancada aparece pelo matriculaId da matricula da Ana' ($null -ne $notaAna -and [decimal]$notaAna.valor -eq 7) (Format-Valor $r.Json)

    $rel = Get-NotasAvaliacao $prova.id 'Ver notas depois do primeiro lancamento'
    $linhaAna = Get-LinhaDoAluno $rel $ana
    $linhaBruno = Get-LinhaDoAluno $rel $bruno
    Test-Condicao 'Ver notas: Ana LANCADA com 7 e o id da nota' `
        ($null -ne $linhaAna -and $linhaAna.situacao -eq 'LANCADA' -and [decimal]$linhaAna.nota -eq 7 -and [string]$linhaAna.notaId -eq [string]$notaAna.id `
            -and $linhaAna.matriculaAluno -eq $ana.matricula) (Format-Valor $linhaAna)
    Test-Condicao 'Ver notas: Bruno PENDENTE, sem nota' ($null -ne $linhaBruno -and $linhaBruno.situacao -eq 'PENDENTE' -and $null -eq $linhaBruno.nota) (Format-Valor $linhaBruno)

    # 3. Nota nova vai no POST em lote; a da Ana de novo no POST e 409 (correcao e pelo PUT)
    Add-Notas $prova.id @(@{ Aluno = $bruno; Valor = 5 }) | Out-Null
    $r = Invoke-Api -Metodo POST -Caminho ('/api/avaliacoes/' + $prova.id + '/notas') -Corpo @(@{ matriculaAluno = [string]$ana.matricula; valor = 9 })
    Test-Erro $r 409 'POST de nota ja lancada (correcao e pelo PUT)'
    $rel = Get-NotasAvaliacao $prova.id 'Ver notas com as duas notas'
    Test-Condicao 'Ver notas: media 6, maior 7, menor 5, 2 lancadas' `
        ([decimal]$rel.media -eq 6 -and [decimal]$rel.maiorNota -eq 7 -and [decimal]$rel.menorNota -eq 5 -and $rel.lancadas -eq 2 -and $rel.pendentes -eq 0) (Format-Valor $rel)

    # 4. Corrige a nota da Ana e confere o historico
    $r = Invoke-Api -Metodo PUT -Caminho ('/api/notas/' + $notaAna.id) -Corpo @{ valor = 8; motivo = 'Revisao E2E' }
    Test-Status $r 200 'PUT /api/notas/{id} (corrige 7 para 8)'
    $r = Invoke-Api -Metodo GET -Caminho ('/api/notas/' + $notaAna.id + '/historico')
    Test-Status $r 200 'GET /api/notas/{id}/historico'
    $historico = @($r.Json)
    Test-Condicao 'Historico: uma correcao de 7 para 8 com o motivo' `
        ($historico.Count -eq 1 -and [decimal]$historico[0].valorAnterior -eq 7 -and [decimal]$historico[0].valorNovo -eq 8 -and $historico[0].motivo -eq 'Revisao E2E') (Format-Valor $r.Json)
    $rel = Get-NotasAvaliacao $prova.id 'Ver notas depois da correcao'
    Test-Condicao 'Ver notas: a correcao muda a media (6,5) e a maior nota (8)' ([decimal]$rel.media -eq 6.5 -and [decimal]$rel.maiorNota -eq 8) (Format-Valor $rel)

    # 5. Exportacao
    $caminho = '/api/avaliacoes/' + $prova.id + '/notas/relatorio'
    $r = Invoke-Api -Metodo GET -Caminho ($caminho + '?formato=csv')
    Test-Download $r 'Notas da avaliacao em CSV' ('notas-avaliacao-' + $prova.id) 'csv'
    $linhas = @($r.Texto -split "`r`n" | Where-Object { $_ })
    Test-Condicao 'CSV: cabecalho aluno, matricula, nota, nota maxima e situacao' ($linhas.Count -gt 0 -and $linhas[0].TrimStart([char]0xFEFF) -eq $CabecalhoCsvNotas) ('primeira linha: ' + $linhas[0])
    $linhaCsv = @($linhas | Where-Object { $_ -like ('*;' + $ana.matricula + ';*') }) | Select-Object -First 1
    Test-Condicao 'CSV: Ana com 8,00 de 10,00, lancada' ($linhaCsv -eq ($ana.nome + ';' + $ana.matricula + ';8,00;10,00;' + $SituacaoLancada)) ('linha: ' + $linhaCsv)
    Test-Condicao 'CSV sem e-mail nem telefone (LGPD)' (-not ($r.Texto.Contains([string]$ana.email)) -and -not ($r.Texto.Contains([string]$ana.telefone))) ''
    Test-Download (Invoke-Api -Metodo GET -Caminho ($caminho + '?formato=pdf')) 'Notas da avaliacao em PDF' ('notas-avaliacao-' + $prova.id) 'pdf'
    Test-ErroValidacao (Invoke-Api -Metodo GET -Caminho ($caminho + '?formato=xlsx')) @('formato') 'Notas da avaliacao com formato desconhecido'

    # 6. Boletim detalhado: a prova com a nota corrigida e um trabalho ainda pendente no 1o bimestre
    $trabalho = New-Avaliacao $turma.id $disciplina.id 1 'TRABALHO' -Peso 2 -NotaMaxima 5
    $ano = Get-AnoLetivo
    $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/' + $ana.id + '/notas?anoLetivo=' + $ano)
    Test-Status $r 200 'GET /api/alunos/{id}/notas (boletim detalhado)'
    $disc = @($r.Json.disciplinas) | Where-Object { [string]$_.disciplinaId -eq [string]$disciplina.id } | Select-Object -First 1
    $bim = @($disc.bimestres) | Where-Object { $_.bimestre -eq 1 } | Select-Object -First 1
    $avProva = @($bim.avaliacoes) | Where-Object { [string]$_.avaliacaoId -eq [string]$prova.id } | Select-Object -First 1
    $avTrabalho = @($bim.avaliacoes) | Where-Object { [string]$_.avaliacaoId -eq [string]$trabalho.id } | Select-Object -First 1
    Test-Condicao 'Boletim detalhado: a prova com a nota 8 (LANCADA), tipo, data, peso e nota maxima' `
        ($null -ne $avProva -and [decimal]$avProva.nota -eq 8 -and $avProva.situacao -eq 'LANCADA' -and $avProva.tipo -eq 'PROVA' `
            -and (Format-Data $avProva.data) -eq (Format-Iso (Get-Hoje)) -and [decimal]$avProva.peso -eq 1 -and [decimal]$avProva.notaMaxima -eq 10 -and $avProva.descricao -eq $prova.descricao) (Format-Valor $avProva)
    Test-Condicao 'Boletim detalhado: o trabalho (peso 2, de 5) pendente' `
        ($null -ne $avTrabalho -and $null -eq $avTrabalho.nota -and $avTrabalho.situacao -eq 'PENDENTE' -and [decimal]$avTrabalho.peso -eq 2 -and [decimal]$avTrabalho.notaMaxima -eq 5) (Format-Valor $avTrabalho)
    Test-Condicao 'Boletim detalhado: 2 avaliacoes no 1o bimestre, 1 lancada e 1 pendente' `
        ($null -ne $bim -and $bim.totalAvaliacoes -eq 2 -and $bim.lancadas -eq 1 -and $bim.pendentes -eq 1) (Format-Valor $bim)
    # O contrato do boletim nao mudou e as pendencias batem com as do detalhado
    $boletim = Get-DisciplinaNoBoletim $ana.id $disciplina.id
    $bimBoletim = @($boletim.bimestres) | Where-Object { $_.bimestre -eq 1 } | Select-Object -First 1
    Test-Condicao 'Boletim: mesmo numero de pendencias do detalhado e media 8 no 1o bimestre' `
        ($null -ne $bimBoletim -and $bimBoletim.avaliacoesPendentes -eq 1 -and [decimal]$bimBoletim.media -eq 8 -and $null -ne $boletim.mediaAnual) (Format-Valor $bimBoletim)
    $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/' + $ana.id + '/notas')
    Test-Erro $r 400 'Boletim detalhado sem o ano letivo'
    $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/' + $ana.id + '/notas?anoLetivo=' + ($ano - 5))
    Test-Erro $r 404 'Boletim detalhado de um ano sem matricula'

    # 7. Permissoes: o portal le so o proprio aluno; a tela Ver notas e da coordenacao
    $base = Initialize-Base
    $u = Initialize-Usuarios
    foreach ($perfil in @('Aluno', 'Responsavel')) {
        $token = $u[$perfil].Token
        $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/' + $base.Alunos[0].Aluno.id + '/notas?anoLetivo=' + $ano) -Token $token
        Test-Status $r 200 ($perfil.ToUpper() + ': boletim detalhado do proprio aluno')
        $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/' + $base.Alunos[1].Aluno.id + '/notas?anoLetivo=' + $ano) -Token $token
        Test-Erro $r 403 ($perfil.ToUpper() + ': boletim detalhado de outro aluno')
        $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/' + $ana.id + '/notas?anoLetivo=' + $ano) -Token $token
        Test-Erro $r 403 ($perfil.ToUpper() + ': boletim detalhado de um aluno de outra turma')
        $r = Invoke-Api -Metodo GET -Caminho $caminho -Token $token
        Test-Erro $r 403 ($perfil.ToUpper() + ': GET /api/avaliacoes/{id}/notas/relatorio')
    }
    $r = Invoke-Api -Metodo GET -Caminho ($caminho + '?formato=csv') -Token $u.Professor.Token
    Test-Status $r 200 'PROFESSOR: notas da avaliacao em CSV'
}
