# Secao "horarios": grade de horarios das turmas (gestao-administrativa-service), conflitos de turma,
# professor e sala (409 com quem conflita), agenda e relatorio de carga horaria do professor (JSON,
# CSV e PDF) e calendario escolar. Os textos com acento sao montados com [char] (arquivo so ASCII).

$TextoJaTemAula = 'j' + [char]0x00E1 + ' tem aula de'
$TextoJaOcupada = 'j' + [char]0x00E1 + ' est' + [char]0x00E1 + ' ocupada'

function New-Horario($TurmaId, $DisciplinaId, [string]$Dia, [string]$Inicio, [string]$Fim, $Sala = $null) {
    $corpo = @{ disciplinaId = $DisciplinaId; diaSemana = $Dia; horaInicio = $Inicio; horaFim = $Fim }
    if ($null -ne $Sala) { $corpo['sala'] = $Sala }
    return Invoke-Api -Metodo POST -Caminho ('/api/turmas/' + $TurmaId + '/horarios') -Corpo $corpo
}

function Invoke-SecaoHorarios {
    Initialize-Admin
    $ano = Get-AnoLetivo
    $professor = New-Professor
    $outroProfessor = New-Professor
    $matematica = New-Disciplina
    $fisica = New-Disciplina
    $quimica = New-Disciplina
    $turmaA = New-Turma
    $turmaB = New-Turma
    $turmaC = New-Turma
    Set-Oferta $turmaA.id $matematica.id $professor.id | Out-Null
    Set-Oferta $turmaB.id $fisica.id $professor.id | Out-Null
    Set-Oferta $turmaC.id $quimica.id $outroProfessor.id | Out-Null
    $sala = 'Sala E2E ' + (New-IdUnico)

    # 1. Cadastro e grade da turma
    $r = New-Horario $turmaA.id $matematica.id 'SEGUNDA' '07:00' '07:50' $sala
    Assert-Status $r 201 'POST /api/turmas/{id}/horarios (segunda 07:00-07:50)'
    Test-Condicao 'Location aponta para o horario criado' ([string]$r.Headers['Location'] -like ('*/api/turmas/' + $turmaA.id + '/horarios/' + $r.Json.id)) `
        ('Location: ' + (Format-Valor $r.Headers['Location']))
    Test-Valor 'Professor da aula e o da oferta' $professor.id $r.Json.professorId
    Test-Valor 'Hora de inicio no formato HH:mm' '07:00' ([string]$r.Json.horaInicio)
    $r = New-Horario $turmaA.id $matematica.id 'SEGUNDA' '07:50' '08:40'
    Test-Status $r 201 'Aula encostada na anterior (07:50-08:40) nao e conflito'

    $r = New-Horario $turmaA.id $matematica.id 'SEGUNDA' '08:00' '08:00'
    Test-ErroValidacao $r @('intervaloValido') 'POST /api/turmas/{id}/horarios com fim igual ao inicio'
    $r = New-Horario $turmaA.id $fisica.id 'TERCA' '07:00' '07:50'
    Test-Erro $r 404 'POST /api/turmas/{id}/horarios com disciplina nao ofertada na turma'

    # 2. Conflitos
    $r = New-Horario $turmaA.id $matematica.id 'SEGUNDA' '07:30' '08:00'
    Test-Erro $r 409 'Conflito de turma (mesma turma, 07:30-08:00)'
    Test-Condicao 'Mensagem do conflito de turma diz com quem conflita' `
        (([string]$r.Json.detail -like ('A turma ' + $turmaA.codigo + ' ' + $TextoJaTemAula + '*')) -and ([string]$r.Json.detail -like '*07:00*')) `
        ('detail: ' + $r.Json.detail)
    $r = New-Horario $turmaB.id $fisica.id 'SEGUNDA' '07:10' '07:40'
    Test-Erro $r 409 'Conflito de professor em outra turma (mesmo professor, 07:10-07:40)'
    Test-Condicao 'Mensagem do conflito de professor traz o professor e a turma' `
        (([string]$r.Json.detail -like ('O professor ' + $professor.nome + ' ' + $TextoJaTemAula + '*')) -and ([string]$r.Json.detail -like ('*turma ' + $turmaA.codigo + '*'))) `
        ('detail: ' + $r.Json.detail)
    $r = New-Horario $turmaC.id $quimica.id 'SEGUNDA' '07:20' '08:10' $sala.ToUpper()
    Test-Erro $r 409 'Conflito de sala (outra turma e outro professor, sala em maiusculas)'
    Test-Condicao 'Mensagem do conflito de sala' ([string]$r.Json.detail -like ('A sala ' + $sala + ' ' + $TextoJaOcupada + '*')) ('detail: ' + $r.Json.detail)
    $r = New-Horario $turmaB.id $fisica.id 'TERCA' '07:00' '07:50'
    Test-Status $r 201 'Mesmo professor em outro dia: aceito'

    $r = Invoke-Api -Metodo PUT -Caminho ('/api/turmas/' + $turmaA.id + '/disciplinas/' + $matematica.id) -Corpo @{ professorId = $outroProfessor.id }
    Test-Status $r 200 'Troca de professor sem conflito na grade do novo professor'
    $r = Invoke-Api -Metodo PUT -Caminho ('/api/turmas/' + $turmaC.id + '/disciplinas/' + $quimica.id) -Corpo @{ professorId = $professor.id }
    Test-Status $r 200 'Troca de professor de oferta sem horarios'
    $horarioQuimica = New-Horario $turmaC.id $quimica.id 'TERCA' '09:00' '09:50'
    Assert-Status $horarioQuimica 201 'Quimica da turma C na terca 09:00 (agora do professor original)'
    # O outro professor (agora da Matematica da A) ganha uma aula na terca que cruza com a Fisica da B
    $r = New-Horario $turmaA.id $matematica.id 'TERCA' '07:20' '08:10'
    Assert-Status $r 201 'Matematica da turma A na terca 07:20-08:10'
    $r = Invoke-Api -Metodo PUT -Caminho ('/api/turmas/' + $turmaB.id + '/disciplinas/' + $fisica.id) -Corpo @{ professorId = $outroProfessor.id }
    Test-Erro $r 409 'Troca de professor cuja grade conflita (Fisica da B na terca 07:00 x Matematica da A na terca 07:20)'
    Test-Condicao 'Mensagem da troca recusada traz o novo professor' ([string]$r.Json.detail -like ('O professor ' + $outroProfessor.nome + ' ' + $TextoJaTemAula + '*')) ('detail: ' + $r.Json.detail)

    $r = Invoke-Api -Metodo GET -Caminho ('/api/turmas/' + $turmaA.id + '/horarios')
    Test-Status $r 200 'GET /api/turmas/{id}/horarios'
    $grade = @($r.Json)
    Test-Valor 'Grade da turma A na ordem da semana' 'SEGUNDA 07:00,SEGUNDA 07:50,TERCA 07:20' `
        ((@($grade | ForEach-Object { $_.diaSemana + ' ' + $_.horaInicio })) -join ',')

    # 3. Agenda e relatorio do professor (o original ficou com Fisica na B e Quimica na C)
    $r = Invoke-Api -Metodo GET -Caminho ('/api/professores/' + $professor.id + '/horarios?anoLetivo=' + $ano)
    Test-Status $r 200 'GET /api/professores/{id}/horarios'
    Test-Valor 'Agenda do professor: turmas na ordem da semana' (($turmaB.codigo, $turmaC.codigo) -join ',') ((@($r.Json | ForEach-Object { $_.turmaCodigo })) -join ',')

    $r = Invoke-Api -Metodo GET -Caminho ('/api/professores/' + $outroProfessor.id + '/relatorio?anoLetivo=' + $ano)
    Test-Status $r 200 'GET /api/professores/{id}/relatorio (JSON)'
    Test-Valor 'Relatorio: aulas por semana' 3 ([int]$r.Json.aulasPorSemana)
    Test-Valor 'Relatorio: carga horaria semanal (3 aulas de 50 min)' '2h30' ([string]$r.Json.cargaHorariaSemanal)
    foreach ($formato in @(@{ F = 'csv'; Tipo = 'text/csv*' }, @{ F = 'pdf'; Tipo = 'application/pdf*' })) {
        $r = Invoke-Api -Metodo GET -Caminho ('/api/professores/' + $outroProfessor.id + '/relatorio?anoLetivo=' + $ano + '&formato=' + $formato.F)
        Test-Status $r 200 ('Relatorio do professor em ' + $formato.F.ToUpper())
        Test-Condicao ('Content-Type do ' + $formato.F.ToUpper()) ($r.ContentType -like $formato.Tipo) ('Content-Type: ' + $r.ContentType)
        Test-Condicao ('Content-Disposition do ' + $formato.F.ToUpper() + ' e anexo com o nome do arquivo') `
            ([string]$r.Headers['Content-Disposition'] -match ('^attachment; filename="carga-horaria-professor-' + $outroProfessor.id + '-\d{8}\.' + $formato.F + '"')) `
            ('Content-Disposition: ' + (Format-Valor $r.Headers['Content-Disposition']))
    }
    Test-Condicao 'PDF comeca com %PDF' ($r.Texto.StartsWith('%PDF')) ('inicio: ' + $r.Texto.Substring(0, [math]::Min(8, $r.Texto.Length)))

    # 4. Exclusao de horario
    $r = Invoke-Api -Metodo DELETE -Caminho ('/api/turmas/' + $turmaC.id + '/horarios/' + $horarioQuimica.Json.id)
    Test-Status $r 204 'DELETE /api/turmas/{id}/horarios/{horarioId}'

    # 5. Calendario escolar
    $hoje = Get-Hoje
    $inicioMes = New-Object DateTime $hoje.Year, $hoje.Month, 1
    $fimMes = $inicioMes.AddMonths(1).AddDays(-1)
    $titulo = 'Reuniao E2E ' + (New-IdUnico)
    $r = Invoke-Api -Metodo POST -Caminho '/api/calendario/eventos' -Corpo @{
        titulo = $titulo; tipo = 'REUNIAO'; dataInicio = (Format-Iso $inicioMes); dataFim = (Format-Iso $inicioMes.AddDays(1)); turmaId = $turmaA.id
    }
    Assert-Status $r 201 'POST /api/calendario/eventos (evento da turma A)'
    $evento = $r.Json
    $r = Invoke-Api -Metodo POST -Caminho '/api/calendario/eventos' -Corpo @{
        titulo = 'Invalido'; tipo = 'FERIADO'; dataInicio = (Format-Iso $fimMes); dataFim = (Format-Iso $inicioMes)
    }
    Test-ErroValidacao $r @('periodoValido') 'POST /api/calendario/eventos com fim antes do inicio'

    $periodo = '?inicio=' + (Format-Iso $inicioMes) + '&fim=' + (Format-Iso $fimMes)
    $r = Invoke-Api -Metodo GET -Caminho ('/api/calendario/eventos' + $periodo + '&turmaId=' + $turmaA.id)
    Test-Status $r 200 'GET /api/calendario/eventos do mes, turma A'
    Test-Condicao 'Evento da turma A aparece no filtro da turma A' (@($r.Json | Where-Object { $_.id -eq $evento.id }).Count -eq 1) ''
    $r = Invoke-Api -Metodo GET -Caminho ('/api/calendario/eventos' + $periodo + '&turmaId=' + $turmaB.id)
    Test-Condicao 'Evento da turma A nao aparece no filtro da turma B' (@($r.Json | Where-Object { $_.id -eq $evento.id }).Count -eq 0) ''
    $r = Invoke-Api -Metodo GET -Caminho '/api/calendario/eventos?inicio=2026-01-01'
    Test-Erro $r 400 'GET /api/calendario/eventos sem o fim do periodo'

    # 6. Permissoes: PROFESSOR le e nao altera; ALUNO le a grade de qualquer turma e o calendario
    $u = Initialize-Usuarios
    $r = Invoke-Api -Metodo GET -Caminho ('/api/turmas/' + $turmaA.id + '/horarios') -Token $u.Professor.Token
    Test-Status $r 200 'PROFESSOR: GET da grade'
    $r = Invoke-Api -Metodo POST -Caminho ('/api/turmas/' + $turmaA.id + '/horarios') -Token $u.Professor.Token `
        -Corpo @{ disciplinaId = $matematica.id; diaSemana = 'SEXTA'; horaInicio = '07:00'; horaFim = '07:50' }
    Test-Erro $r 403 'PROFESSOR: POST de horario'
    $r = Invoke-Api -Metodo POST -Caminho '/api/calendario/eventos' -Token $u.Professor.Token `
        -Corpo @{ titulo = 'X'; tipo = 'EVENTO'; dataInicio = (Format-Iso $inicioMes); dataFim = (Format-Iso $inicioMes) }
    Test-Erro $r 403 'PROFESSOR: POST de evento do calendario'
    $r = Invoke-Api -Metodo GET -Caminho ('/api/turmas/' + $turmaA.id + '/horarios') -Token $u.Aluno.Token
    Test-Status $r 200 'ALUNO: GET da grade de uma turma'
    $r = Invoke-Api -Metodo GET -Caminho ('/api/calendario/eventos' + $periodo + '&turmaId=' + $turmaA.id) -Token $u.Responsavel.Token
    Test-Status $r 200 'RESPONSAVEL: GET do calendario'
    $r = Invoke-Api -Metodo GET -Caminho ('/api/professores/' + $professor.id + '/horarios') -Token $u.Aluno.Token
    Test-Erro $r 403 'ALUNO: GET da agenda de um professor'

    $r = Invoke-Api -Metodo DELETE -Caminho ('/api/calendario/eventos/' + $evento.id)
    Test-Status $r 204 'DELETE /api/calendario/eventos/{id}'
}
