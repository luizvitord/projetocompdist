# Acesso administrativo no domínio Azure

Escopo aprovado: publicar `/grafana/`, `/prometheus/` e `/mailpit/` com senha no
HTTPS existente, na branch `feat/aws-cicd`, sem merge automático.

O Caddy autentica antes de encaminhar aos Services ClusterIP. Não há novos
Ingresses, portas ou recursos Azure. A senha é a `GRAFANA_ADMIN_PASSWORD` privada;
somente seu hash fica na configuração remota. A aplicação continua na mesma URL.

O reconciliador gera os três ajustes de subpath quando `ADMIN_INTERFACES=true`
no ambiente privado da VM. Isso preserva os acessos quando o timer aplicar uma
release estável, inclusive bundles anteriores. Compose e Minikube não mudam.

- [x] Testar autenticação e roteamento com Caddy real; testar wrapper Kubernetes.
- [x] Implementar comando `admin-access`, preservar configuração nos bootstraps.
- [ ] Validar localmente e revisar o diff; publicar branch e PR sem merge.
- [ ] Aplicar configuração na Azure, conferir interfaces, APIs e métricas.
- [ ] Entregar links e indicar arquivo privado com a credencial.

Critérios: anônimo/senha errada recebem 401; URLs com e sem barra e recursos
internos exigem autenticação; assets/APIs/WebSocket usam o subpath correto;
portal/login/WebSocket escolar continuam operando; timer permanece ativo.
Se um Service for excluído/recriado, repetir `admin-access` para resolver seu IP.
