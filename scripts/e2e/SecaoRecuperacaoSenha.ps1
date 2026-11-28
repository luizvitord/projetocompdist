# Secao "recuperacao-senha": o proprio usuario pede o link por e-mail (usuarios-service ->
# outbox -> Kafka -> notificacao-service -> SMTP do Mailpit), troca a senha com o token do link,
# o token nao serve de novo e as sessoes abertas com a senha antiga caem. No fim a senha original
# e restaurada pela coordenacao.
#
# Os textos com acento (assunto do e-mail, mensagem de erro) sao montados com [char]: o arquivo
# continua so com ASCII, como os outros.

$TextoLinkInvalido = 'Link inv' + [char]0x00E1 + 'lido ou expirado'
$AssuntoRedefinicao = 'DistriSchool ' + [char]0x2013 + ' redefini' + [char]0x00E7 + [char]0x00E3 + 'o de senha'
$TextoPedidoEnviado = 'Se o e-mail estiver cadastrado, voc' + [char]0x00EA + ' receber' + [char]0x00E1 + `
    ' um link para redefinir a senha.'

# POST nas rotas publicas de recuperacao (sem token). O gateway limita cada uma por IP (10 a cada
# 15 min); um 429 (ex.: varias execucoes seguidas) espera o Retry-After e tenta de novo.
function Invoke-Publico([string]$Caminho, $Corpo) {
    $r = Invoke-Api -Metodo POST -Caminho $Caminho -SemToken -Corpo $Corpo
    $tentativas = 0
    while ($r.Status -eq 429 -and $tentativas -lt 3) {
        $tentativas++
        $retry = 30
        try { $retry = [int]$r.Headers['Retry-After'] + 1 } catch { $retry = 30 }
        Write-Info ($Caminho + ' recebeu 429; aguardando ' + $retry + ' s (Retry-After)...')
        Start-Sleep -Seconds $retry
        $r = Invoke-Api -Metodo POST -Caminho $Caminho -SemToken -Corpo $Corpo
    }
    return $r
}

# Mensagens do Mailpit para um destinatario, das mais novas para as mais antigas ($null = erro)
function Get-EmailsMailpit([string]$Para) {
    $consulta = [uri]::EscapeDataString('to:"' + $Para + '"')
    $r = Invoke-Api -Metodo GET -Url ($MailpitUrl + '/api/v1/search?query=' + $consulta)
    if ($r.Status -ne 200 -or $null -eq $r.Json) { return $null }
    return ,@($r.Json.messages)
}

function Invoke-SecaoRecuperacaoSenha {
    $saude = Invoke-Api -Metodo GET -Url ($MailpitUrl + '/api/v1/messages?limit=1')
    if ($saude.Status -ne 200) {
        Skip-Secao ('Mailpit acessivel em ' + $MailpitUrl) (Get-Resumo $saude)
    }
    Initialize-Admin

    # Usuario proprio da secao: a troca de senha derruba as sessoes dele, nao as da coordenacao
    $usuario = Connect-Usuario (New-Usuario 'ADMIN' $null)
    $antes = Invoke-Api -Metodo GET -Caminho '/api/usuarios?size=1' -Token $usuario.Token
    Assert-Status $antes 200 'Sessao do usuario de teste funciona antes da redefinicao'

    # 1. Pedido: 202 com a mesma resposta, exista o e-mail ou nao
    $pedido = Invoke-Publico '/api/auth/esqueci-senha' @{ email = $usuario.Email }
    Assert-Status $pedido 202 'POST /api/auth/esqueci-senha sem token (e-mail cadastrado)'
    Test-Valor 'Mensagem do pedido' $TextoPedidoEnviado ([string]$pedido.Json.mensagem)
    $inexistente = 'ninguem.' + (New-IdUnico) + '@e2e.distrischool.com'
    $pedidoInexistente = Invoke-Publico '/api/auth/esqueci-senha' @{ email = $inexistente }
    Test-Status $pedidoInexistente 202 'POST /api/auth/esqueci-senha com e-mail nao cadastrado'
    Test-Condicao 'Resposta identica para e-mail cadastrado e nao cadastrado (nao revela quem existe)' `
        ($pedidoInexistente.Texto -eq $pedido.Texto) ('cadastrado: ' + $pedido.Texto + '; nao cadastrado: ' + $pedidoInexistente.Texto)
    $r = Invoke-Publico '/api/auth/esqueci-senha' @{ email = 'nao-e-email' }
    Test-ErroValidacao $r @('email') 'POST /api/auth/esqueci-senha com e-mail mal formado'

    # 2. O e-mail chega ao Mailpit (outbox + Kafka + notificacao-service)
    $espera = Wait-Ate -PrazoSeg 30 -Condicao {
        $lista = Get-EmailsMailpit $usuario.Email
        if ($null -eq $lista -or $lista.Count -eq 0) { return $null }
        return $lista[0]
    }
    Assert-Condicao 'E-mail de redefinicao chegou ao Mailpit' $espera.Ok $espera.Detalhe
    $resumo = $espera.Valor
    Test-Valor 'Assunto do e-mail' $AssuntoRedefinicao ([string]$resumo.Subject)
    $mensagem = Invoke-Api -Metodo GET -Url ($MailpitUrl + '/api/v1/message/' + $resumo.ID)
    Assert-Status $mensagem 200 'GET /api/v1/message/{id} no Mailpit'
    $texto = [string]$mensagem.Json.Text
    $html = [string]$mensagem.Json.HTML
    $casamento = [regex]::Match($texto, 'redefinir-senha\?token=([A-Za-z0-9_-]{43})')
    Assert-Condicao 'Texto do e-mail traz o link /redefinir-senha?token=... (43 caracteres base64url)' $casamento.Success `
        ('texto com ' + $texto.Length + ' caracteres')
    $token = $casamento.Groups[1].Value
    Test-Condicao 'Link aponta para o portal (FRONTEND_URL)' ($texto -like '*http://localhost:5173/redefinir-senha?token=*') ''
    Test-Condicao 'Versao HTML do e-mail traz o mesmo link' ($html -like ('*token=' + $token + '*')) ''
    Test-Condicao 'E-mail informa a validade do link' ($texto -like '*s* pode ser usado uma vez*') ''
    $paraInexistente = Get-EmailsMailpit $inexistente
    Test-Condicao 'Nenhum e-mail para o endereco nao cadastrado' ($null -ne $paraInexistente -and $paraInexistente.Count -eq 0) `
        ('mensagens: ' + (Format-Valor $paraInexistente.Count))

    # 3. Token invalido e senha fora das regras
    $r = Invoke-Publico '/api/auth/redefinir-senha' @{ token = 'token-que-nao-existe'; senha = 'senha-nova-e2e' }
    Test-Erro $r 400 'POST /api/auth/redefinir-senha com token inexistente'
    Test-Valor 'Mensagem do token inexistente' $TextoLinkInvalido ([string]$r.Json.detail)
    $r = Invoke-Publico '/api/auth/redefinir-senha' @{ token = $token; senha = '12345' }
    Test-ErroValidacao $r @('senha') 'POST /api/auth/redefinir-senha com senha de 5 caracteres'

    # 4. Redefinicao com o token do e-mail
    $novaSenha = 'nova-' + $usuario.Senha
    $r = Invoke-Publico '/api/auth/redefinir-senha' @{ token = $token; senha = $novaSenha }
    Assert-Status $r 204 'POST /api/auth/redefinir-senha com o token do e-mail'

    $login = Invoke-Login $usuario.Email $novaSenha
    Test-Status $login 200 'Login com a senha nova'
    $login = Invoke-Login $usuario.Email $usuario.Senha
    Test-Erro $login 401 'Login com a senha antiga'

    # 5. Uso unico
    $r = Invoke-Publico '/api/auth/redefinir-senha' @{ token = $token; senha = 'outra-senha-e2e' }
    Test-Erro $r 400 'POST /api/auth/redefinir-senha com o token ja usado'
    Test-Valor 'Mensagem do token reutilizado' $TextoLinkInvalido ([string]$r.Json.detail)

    # 6. Sessao aberta antes da troca cai (versao da sessao incrementada; o gateway pode guardar o
    # estado da sessao por alguns segundos)
    $queda = Wait-Ate -PrazoSeg 15 -Condicao {
        $s = Invoke-Api -Metodo GET -Caminho '/api/usuarios?size=1' -Token $usuario.Token
        if ($s.Status -eq 401) { return $s }
        return $null
    }
    if ($queda.Ok) {
        Test-NaoAutenticado $queda.Valor 'Token emitido antes da redefinicao'
    } else {
        Test-Condicao 'Token emitido antes da redefinicao -> 401' $false $queda.Detalhe
    }

    # 7. Restaura a senha original (pela coordenacao) e confere o login com ela
    $r = Invoke-Api -Metodo PATCH -Caminho ('/api/usuarios/' + $usuario.Id + '/senha') -Corpo @{ senha = $usuario.Senha }
    Test-Status $r 204 'Senha original restaurada pela coordenacao (PATCH /api/usuarios/{id}/senha)'
    $login = Invoke-Login $usuario.Email $usuario.Senha
    Test-Status $login 200 'Login com a senha original restaurada'
}
