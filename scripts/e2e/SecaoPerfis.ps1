# Secao "perfis": CRUD de /api/usuarios (so ADMIN) e a tabela de permissoes do
# docs/AUTENTICACAO.md, conferida com um usuario de cada perfil. ALUNO e RESPONSAVEL so leem o
# aluno ligado a conta (referenciaId); o usuarios-service nao cria conta ALUNO/RESPONSAVEL/PROFESSOR
# sem vinculo, nem ADMIN com vinculo.

function Invoke-SecaoPerfis {
    Initialize-Admin
    $base = Initialize-Base
    $u = Initialize-Usuarios
    Test-ListagemUsuarios $u.Professor
    Test-CrudUsuarios $base
    Test-PermissoesProfessor $base $u.Professor
    foreach ($usuario in @($u.Aluno, $u.Responsavel)) {
        Test-PermissoesLeitura $base $usuario
    }
    Test-VinculoObrigatorio
}

# GET /api/usuarios como a tela Usuarios chama (ativo, page, size), com e sem busca e perfil.
# Regressao: com busca/perfil vazios a query antiga falhava com 500 (lower(bytea) no PostgreSQL).
function Test-ListagemUsuarios($Professor) {
    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios?ativo=true&page=0&size=20'
    Test-Status $r 200 'GET /api/usuarios?ativo=true&page=0&size=20 (ADMIN)'
    $lista = @(Get-Conteudo $r)
    Test-Condicao 'Listagem padrao de usuarios traz pelo menos 1 item' ($lista.Count -ge 1) ('itens: ' + $lista.Count)

    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios?ativo=true&busca=coord&page=0&size=20'
    Test-Status $r 200 'GET /api/usuarios?busca=coord'
    $lista = @(Get-Conteudo $r)
    Test-Condicao 'Busca "coord" traz a coordenacao' (@($lista | Where-Object { $_.email -eq $EmailCoordenacao }).Count -eq 1) `
        ('emails: ' + (Format-Valor @($lista | ForEach-Object { $_.email })))
    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios?ativo=true&busca=COORD&page=0&size=20'
    Test-Condicao 'Busca "COORD" nao diferencia maiusculas' (@((Get-Conteudo $r) | Where-Object { $_.email -eq $EmailCoordenacao }).Count -eq 1) (Get-Resumo $r)

    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios?ativo=true&perfil=ADMIN&page=0&size=20'
    Test-Status $r 200 'GET /api/usuarios?perfil=ADMIN'
    $lista = @(Get-Conteudo $r)
    Test-Condicao 'Filtro perfil=ADMIN traz a coordenacao' (@($lista | Where-Object { $_.email -eq $EmailCoordenacao }).Count -eq 1) ('itens: ' + $lista.Count)
    Test-Condicao 'Filtro perfil=ADMIN so traz ADMIN' (@($lista | Where-Object { $_.perfil -ne 'ADMIN' }).Count -eq 0) ('itens: ' + $lista.Count)

    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios?ativo=true&page=0&size=20' -Token $Professor.Token
    Test-Erro $r 403 'PROFESSOR: GET /api/usuarios?ativo=true&page=0&size=20'
}

function Test-CrudUsuarios($Base) {
    $id = New-IdUnico
    $email = 'crud.' + $id + '@e2e.distrischool.com'
    $r = Invoke-Api -Metodo POST -Caminho '/api/usuarios' -Corpo @{
        nome = 'Usuario CRUD ' + $id; email = $email; senha = 'senha-crud-' + $id; perfil = 'PROFESSOR'; referenciaId = $Base.Professor.id
    }
    Assert-Status $r 201 'POST /api/usuarios'
    $usuario = $r.Json
    $Ctx.UsuariosCriados.Add($usuario.id)
    Test-Condicao 'Location aponta para o usuario criado' ([string]$r.Headers['Location'] -like ('*/api/usuarios/' + $usuario.id)) `
        ('Location: ' + (Format-Valor $r.Headers['Location']))
    Test-Valor 'Usuario criado com o perfil pedido' 'PROFESSOR' $usuario.perfil
    Test-Valor 'Usuario criado com o referenciaId' $Base.Professor.id $usuario.referenciaId
    Test-Valor 'Usuario criado ativo' $true $usuario.ativo
    Test-Condicao 'Resposta nao expoe a senha nem o hash' ($r.Texto -notmatch '(?i)senha') $r.Texto

    $r = Invoke-Api -Metodo POST -Caminho '/api/usuarios' -Corpo @{
        nome = 'Duplicado ' + $id; email = $email.ToUpper(); senha = 'outra-senha'; perfil = 'ALUNO'; referenciaId = 1
    }
    Test-Erro $r 409 'POST /api/usuarios com email ja usado (maiusculas)'

    $r = Invoke-Api -Metodo POST -Caminho '/api/usuarios' -Corpo @{ nome = ''; email = 'nao-e-email'; senha = '123' }
    Test-ErroValidacao $r @('nome', 'email', 'senha', 'perfil') 'POST /api/usuarios com nome vazio, email invalido, senha curta e sem perfil'

    $r = Invoke-Api -Metodo GET -Caminho ('/api/usuarios/' + $usuario.id)
    Test-Status $r 200 'GET /api/usuarios/{id}'
    Test-Valor 'GET /api/usuarios/{id} devolve o email (em minusculas)' $email.ToLower() $r.Json.email

    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios/999999999'
    Test-Erro $r 404 'GET /api/usuarios/{id} inexistente'

    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios?perfil=PROFESSOR&size=200&sort=id,desc'
    Test-Status $r 200 'GET /api/usuarios?perfil=PROFESSOR'
    $lista = @(Get-Conteudo $r)
    Test-Condicao 'Listagem por perfil traz o usuario criado' (@($lista | Where-Object { $_.id -eq $usuario.id }).Count -eq 1) ('itens: ' + $lista.Count)
    Test-Condicao 'Listagem por perfil so traz PROFESSOR' (@($lista | Where-Object { $_.perfil -ne 'PROFESSOR' }).Count -eq 0) ('itens: ' + $lista.Count)

    $novoEmail = 'crud.editado.' + $id + '@e2e.distrischool.com'
    $r = Invoke-Api -Metodo PUT -Caminho ('/api/usuarios/' + $usuario.id) -Corpo @{
        nome = 'Usuario Editado ' + $id; email = $novoEmail; perfil = 'RESPONSAVEL'; referenciaId = $Base.Alunos[0].Aluno.id
    }
    Test-Status $r 200 'PUT /api/usuarios/{id}'
    Test-Valor 'Usuario editado: nome' ('Usuario Editado ' + $id) $r.Json.nome
    Test-Valor 'Usuario editado: perfil' 'RESPONSAVEL' $r.Json.perfil
    Test-Valor 'Usuario editado: email' $novoEmail $r.Json.email

    $r = Invoke-Api -Metodo PUT -Caminho ('/api/usuarios/' + $usuario.id) -Corpo @{
        nome = 'Usuario Editado ' + $id; email = $EmailCoordenacao; perfil = 'RESPONSAVEL'; referenciaId = 1
    }
    Test-Erro $r 409 'PUT /api/usuarios/{id} com o email de outro usuario'

    $r = Invoke-Api -Metodo PUT -Caminho ('/api/usuarios/' + $usuario.id) -Corpo @{ nome = 'x'; email = 'invalido' }
    Test-ErroValidacao $r @('email', 'perfil') 'PUT /api/usuarios/{id} com email invalido e sem perfil'

    $r = Invoke-Api -Metodo DELETE -Caminho ('/api/usuarios/' + $usuario.id)
    Test-Status $r 204 'DELETE /api/usuarios/{id}'
    $r = Invoke-Api -Metodo GET -Caminho ('/api/usuarios/' + $usuario.id)
    Test-Valor 'Usuario excluido continua consultavel, inativo (exclusao logica)' $false $r.Json.ativo
    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios?size=200&sort=id,desc'
    Test-Condicao 'Listagem padrao (ativos) nao traz o usuario excluido' (@((Get-Conteudo $r) | Where-Object { $_.id -eq $usuario.id }).Count -eq 0)
    $r = Invoke-Api -Metodo GET -Caminho '/api/usuarios?ativo=false&size=200&sort=id,desc'
    Test-Condicao 'Listagem com ativo=false traz o usuario excluido' (@((Get-Conteudo $r) | Where-Object { $_.id -eq $usuario.id }).Count -eq 1)
    $r = Invoke-Login $novoEmail ('senha-crud-' + $id)
    Test-Erro $r 401 'POST /api/auth/login de um usuario excluido'
}

function Test-PermissoesProfessor($Base, $Professor) {
    $t = $Professor.Token
    $turmaId = $Base.Turma.id
    $alunos = $Base.Alunos

    $r = Invoke-Api -Metodo GET -Caminho '/api/turmas?size=1' -Token $t
    Test-Status $r 200 'PROFESSOR: GET /api/turmas'

    # Lanca notas e frequencia
    $r = Invoke-Api -Metodo POST -Caminho '/api/avaliacoes' -Token $t -Corpo @{
        turmaId = $turmaId; disciplinaId = $Base.Disciplina.id; bimestre = 3; tipo = 'PROVA'
        descricao = 'Prova do professor ' + (New-IdUnico); peso = 1; notaMaxima = 10; data = (Format-Iso (Get-Hoje))
    }
    Test-Status $r 201 'PROFESSOR: POST /api/avaliacoes'
    $avaliacaoId = $r.Json.id
    $r = Invoke-Api -Metodo POST -Caminho ('/api/avaliacoes/' + $avaliacaoId + '/notas') -Token $t -Corpo @(
        @{ matriculaAluno = [string]$alunos[0].Aluno.matricula; valor = 7 },
        @{ matriculaAluno = [string]$alunos[1].Aluno.matricula; valor = 8 })
    Test-Status $r 201 'PROFESSOR: POST /api/avaliacoes/{id}/notas'
    $notaId = (@($r.Json) | Select-Object -First 1).id
    $r = Invoke-Api -Metodo PUT -Caminho ('/api/notas/' + $notaId) -Token $t -Corpo @{ valor = 7.5; motivo = 'Revisao da prova' }
    Test-Status $r 200 'PROFESSOR: PUT /api/notas/{id} (correcao)'
    $r = Invoke-Api -Metodo POST -Caminho '/api/frequencias/chamadas' -Token $t -Corpo @{
        turmaId = $turmaId; disciplinaId = $Base.Disciplina.id; data = (Format-Iso (Get-Hoje)); professorId = $Base.Professor.id
        registros = @($alunos | ForEach-Object { @{ matriculaAluno = [string]$_.Aluno.matricula; status = 'PRESENTE' } })
    }
    Test-Status $r 201 'PROFESSOR: POST /api/frequencias/chamadas'

    # Nao cria aluno, turma, matricula nem disciplina, e nao administra usuarios
    $proibidas = @(
        @{ M = 'POST'; C = '/api/alunos'; B = @{ nome = 'Proibido'; dataNascimento = '2012-01-01' } },
        @{ M = 'POST'; C = '/api/turmas'; B = @{ codigo = 'T-P-' + (New-IdUnico); nome = 'Proibida'; anoLetivo = (Get-AnoLetivo); turno = 'MANHA' } },
        @{ M = 'PUT'; C = '/api/turmas/' + $turmaId; B = @{ codigo = $Base.Turma.codigo; nome = 'Proibida'; anoLetivo = (Get-AnoLetivo); turno = 'MANHA' } },
        @{ M = 'POST'; C = '/api/matriculas'; B = @{ matriculaAluno = [string]$alunos[0].Aluno.matricula; turmaId = $turmaId } },
        @{ M = 'POST'; C = '/api/disciplinas'; B = @{ codigo = 'DP' + (New-IdUnico); nome = 'Proibida' } },
        @{ M = 'GET'; C = '/api/usuarios'; B = $null },
        @{ M = 'POST'; C = '/api/usuarios'; B = @{ nome = 'x'; email = 'x@x.com'; senha = '123456'; perfil = 'ADMIN' } }
    )
    foreach ($p in $proibidas) {
        $r = Invoke-Api -Metodo $p.M -Caminho $p.C -Corpo $p.B -Token $t
        Test-Status $r 403 ('PROFESSOR: ' + $p.M + ' ' + $p.C)
    }

    $r = Invoke-Api -Metodo GET -Caminho '/api/notificacoes' -Token $t
    Test-Status $r 200 'PROFESSOR: GET /api/notificacoes (as proprias)'
}

function Test-PermissoesLeitura($Base, $Usuario) {
    $t = $Usuario.Token
    $perfil = $Usuario.Perfil
    $turmaId = $Base.Turma.id
    $alunos = $Base.Alunos
    $outroAluno = $alunos[1].Aluno

    # Nao escreve nada
    $proibidas = @(
        @{ M = 'POST'; C = '/api/avaliacoes'; B = @{ turmaId = $turmaId; disciplinaId = $Base.Disciplina.id; bimestre = 1; tipo = 'PROVA'; data = (Format-Iso (Get-Hoje)) } },
        @{ M = 'POST'; C = '/api/frequencias/chamadas'; B = @{ turmaId = $turmaId; disciplinaId = $Base.Disciplina.id; data = (Format-Iso (Get-Hoje)); registros = @() } },
        @{ M = 'PUT'; C = '/api/notas/1'; B = @{ valor = 10; motivo = 'tentativa' } },
        @{ M = 'POST'; C = '/api/alunos'; B = @{ nome = 'Proibido'; dataNascimento = '2012-01-01' } },
        @{ M = 'DELETE'; C = '/api/alunos/' + $outroAluno.id; B = $null },
        @{ M = 'PATCH'; C = '/api/matriculas/' + $alunos[1].Matricula.id + '/status'; B = @{ status = 'CANCELADA'; motivo = 'tentativa' } },
        @{ M = 'PUT'; C = '/api/turmas/' + $turmaId; B = @{ codigo = $Base.Turma.codigo; nome = 'Proibida'; anoLetivo = (Get-AnoLetivo); turno = 'MANHA' } },
        @{ M = 'GET'; C = '/api/usuarios'; B = $null }
    )
    foreach ($p in $proibidas) {
        $r = Invoke-Api -Metodo $p.M -Caminho $p.C -Corpo $p.B -Token $t
        Test-Status $r 403 ($perfil + ': ' + $p.M + ' ' + $p.C)
    }

    # Notificacoes do proprio usuario: todos os metodos
    $r = Invoke-Api -Metodo GET -Caminho '/api/notificacoes' -Token $t
    Test-Status $r 200 ($perfil + ': GET /api/notificacoes (as proprias)')
    $r = Invoke-Api -Metodo POST -Caminho '/api/notificacoes/lidas' -Token $t
    Test-Status $r 200 ($perfil + ': POST /api/notificacoes/lidas')

    Test-DadosDoProprioAluno $perfil $t $alunos[0] $outroAluno
}

# ALUNO e RESPONSAVEL so leem o aluno ligado a conta (referenciaId, aqui $Proprio): os dados dele,
# o boletim, a frequencia e as matriculas. Todo o resto e 403 em ProblemDetail (docs/AUTENTICACAO.md).
function Test-DadosDoProprioAluno([string]$Perfil, [string]$Token, $Proprio, $OutroAluno) {
    $id = $Proprio.Aluno.id
    $outro = $OutroAluno.id
    $ano = Get-AnoLetivo

    foreach ($c in @('/api/alunos?size=5', '/api/turmas', '/api/professores', '/api/tecnicos', '/api/matriculas?size=5')) {
        Test-Erro (Invoke-Api -Metodo GET -Caminho $c -Token $Token) 403 ($Perfil + ': GET ' + $c)
    }

    $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/' + $id) -Token $Token
    Test-Status $r 200 ($Perfil + ': GET /api/alunos/{proprio id}')
    Test-Valor ($Perfil + ': GET /api/alunos/{proprio id} traz o proprio aluno') $id $r.Json.id
    $r = Invoke-Api -Metodo GET -Caminho ('/api/alunos/' + $id + '/boletim?anoLetivo=' + $ano) -Token $Token
    Test-Status $r 200 ($Perfil + ': GET /api/alunos/{proprio id}/boletim?anoLetivo=')
    Test-Valor ($Perfil + ': boletim do proprio aluno') $id $r.Json.alunoId
    $r = Invoke-Api -Metodo GET -Caminho ('/api/frequencias/alunos/' + $id + '?anoLetivo=' + $ano) -Token $Token
    Test-Status $r 200 ($Perfil + ': GET /api/frequencias/alunos/{proprio id}?anoLetivo=')
    Test-Valor ($Perfil + ': frequencia do proprio aluno') $id $r.Json.alunoId
    $r = Invoke-Api -Metodo GET -Caminho ('/api/matriculas?alunoId=' + $id) -Token $Token
    Test-Status $r 200 ($Perfil + ': GET /api/matriculas?alunoId={proprio id}')
    $lista = @(Get-Conteudo $r)
    $deOutros = @($lista | Where-Object { $_.alunoId -ne $id })
    Test-Condicao ($Perfil + ': GET /api/matriculas?alunoId={proprio id} so traz as matriculas dele, inclusive a da turma base') `
        (($deOutros.Count -eq 0) -and (@($lista | Where-Object { $_.id -eq $Proprio.Matricula.id }).Count -eq 1)) `
        ('esperado: alunoId ' + $id + ' e a matricula ' + $Proprio.Matricula.id + '; obtido: ' + (Format-Valor @($lista | ForEach-Object { [string]$_.id + '/aluno ' + $_.alunoId })))

    # Os mesmos dados de outro aluno, e variacoes que nao podem passar por "o proprio id"
    $negadas = @(
        @{ C = '/api/alunos/' + $outro; D = '/api/alunos/{outro id}' },
        @{ C = '/api/alunos/' + $outro + '/boletim?anoLetivo=' + $ano; D = '/api/alunos/{outro id}/boletim?anoLetivo=' },
        @{ C = '/api/frequencias/alunos/' + $outro + '?anoLetivo=' + $ano; D = '/api/frequencias/alunos/{outro id}?anoLetivo=' },
        @{ C = '/api/matriculas?alunoId=' + $outro; D = '/api/matriculas?alunoId={outro id}' },
        @{ C = '/api/matriculas?alunoId=' + $id + '&alunoId=' + $outro; D = '/api/matriculas?alunoId={proprio id}&alunoId={outro id}' },
        @{ C = '/api/alunos/' + $id + 'abc'; D = '/api/alunos/{proprio id}abc' }
    )
    foreach ($n in $negadas) {
        Test-Erro (Invoke-Api -Metodo GET -Caminho $n.C -Token $Token) 403 ($Perfil + ': GET ' + $n.D)
    }
}

# Vinculo (referenciaId) obrigatorio para PROFESSOR, ALUNO e RESPONSAVEL e proibido para ADMIN:
# o usuarios-service recusa com 409 e nada e gravado. A regra do gateway para um token sem
# referenciaId continua como defesa (testada no AcessoDoAlunoTest do api-gateway).
function Test-VinculoObrigatorio {
    $casos = @(
        @{ Perfil = 'ALUNO'; Ref = $null; D = 'ALUNO sem referenciaId' }
        @{ Perfil = 'RESPONSAVEL'; Ref = $null; D = 'RESPONSAVEL sem referenciaId' }
        @{ Perfil = 'PROFESSOR'; Ref = 0; D = 'PROFESSOR com referenciaId 0' }
        @{ Perfil = 'ADMIN'; Ref = 7; D = 'ADMIN com referenciaId' }
    )
    foreach ($caso in $casos) {
        $id = New-IdUnico
        $email = 'vinculo.' + $id + '@e2e.distrischool.com'
        $r = Invoke-Api -Metodo POST -Caminho '/api/usuarios' -Corpo @{
            nome = 'Vinculo E2E ' + $id; email = $email; senha = 'senha-e2e-' + $id; perfil = $caso.Perfil; referenciaId = $caso.Ref
        }
        if ($r.Status -eq 201 -and $r.Json.id) { $Ctx.UsuariosCriados.Add($r.Json.id) }
        Test-Erro $r 409 ('POST /api/usuarios com ' + $caso.D)
        $busca = Invoke-Api -Metodo GET -Caminho ('/api/usuarios?busca=' + [uri]::EscapeDataString($email))
        Test-Condicao ($caso.D + ': nenhum usuario gravado') ((@(Get-Conteudo $busca)).Count -eq 0) (Get-Resumo $busca)
    }
}
