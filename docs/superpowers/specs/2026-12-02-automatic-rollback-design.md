# Recuperação automática do deploy

Solicitação: se a atualização falhar, recuperar automaticamente a versão anterior,
sem depender de uma pessoa executando rollback. Manter o CI que já bloqueia imagens
e releases quando os testes falham. Trabalhar na `feat/aws-cicd`, sem merge.

## Abordagem

Estender o reconciliador existente. `rollout undo` isolado não restaura ConfigMaps,
Services e a combinação de seis imagens; blue/green exigiria outra arquitetura e
capacidade. Reaplicar um checkpoint privado e completo da última release confirmada
preserva o modelo atual de duas VMs, sem novos recursos de nuvem.

## Contrato

- Antes do apply: validar release, bundle, segredos, renderização e recuperabilidade.
- Guardar atomicamente manifests renderizados e identidade da última release boa,
  URL e configuração dos painéis, com modo 0600. Esse arquivo contém Secrets.
- Se o estado for legado, reconstruir e verificar a release anterior antes de tentar
  uma atualização; se isso falhar, não alterar o cluster.
- Registrar a tentativa antes do apply. Falha no apply, rollout ou smoke reaplica o
  checkpoint e repete rollout + smoke. Só declarar `rolled_back` se ambos passarem.
- Persistir rejeição do commit para o timer não repetir o deploy defeituoso. Nova
  release pode avançar; repetição da rejeitada exige tag e `--retry-failed` explícitos.
- Interrupção deixa tentativa pendente: recuperar antes de consultar outra release.
  Rollback falho permanece pendente e impede instalar novas versões.
- Primeiro deploy não tem versão anterior: registrar falha sem inventar recuperação.
- Não excluir recursos nem dados. Rejeitar mudanças de StatefulSets, PVCs e Secrets
  ou alteração do inventário (exceto ConfigMaps gerados) antes do apply.
- Rollback restaura imagens/manifests; não desfaz SQL, eventos ou escritas. Migrações
  devem ser compatíveis com a versão anterior. Falha do próprio cluster ou migration
  incompatível pode impedir recuperação e deve aparecer como `rollback_failed`.
- Usar um prazo compartilhado para as esperas de rollout, reservando tempo de serviço
  para a recuperação. Sem novos serviços, permissões Kubernetes ou dependências Python.

## Verificação

Testes de falha parcial do apply, rollout, smoke, recuperação falha, interrupção,
quarentena, atualização posterior, estado legado e primeira implantação; comparação
da configuração efetiva antes/depois; suítes existentes de deploy, Azure e release.
Validação em cluster descartável quando disponível. Instalação na Azure exige renovar
a autenticação pessoal; não simular falhas no ambiente público para testar.
