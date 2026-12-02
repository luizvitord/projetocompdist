#!/bin/bash
# Executado como root por Azure Managed Run Command; segredos chegam protegidos.
set -eu

fail() {
  printf '%s\n' "$1" >&2
  exit 1
}

persist_join_token() {
  local destination="$1" encoded="$2" pending
  pending=$(mktemp "${destination}.pending.XXXXXX")
  chmod 600 "$pending"
  if ! printf '%s' "$encoded" | base64 --decode > "$pending" 2>/dev/null || [ ! -s "$pending" ]; then
    rm -f "$pending"
    fail 'Token K3s protegido ausente ou invalido.'
  fi
  if [ -e "$destination" ]; then
    if ! cmp -s "$pending" "$destination"; then
      rm -f "$pending"
      fail 'Token K3s existente diverge; nenhum segredo foi substituido.'
    fi
    rm -f "$pending"
    chmod 600 "$destination"
  else
    mv "$pending" "$destination"
  fi
}

# Inicio do bootstrap
join_token_b64=${K3S_TOKEN_B64:?K3S_TOKEN_B64 obrigatorio}
unset K3S_TOKEN_B64
case "${NODE_ROLE:-}" in
  server|worker) ;;
  *) fail 'NODE_ROLE deve ser server ou worker.' ;;
esac
if [ "$NODE_ROLE" = server ]; then
  case "${PUBLIC_HOST:-}" in
    ''|*[!a-zA-Z0-9.-]*) fail 'PUBLIC_HOST deve conter somente o FQDN publico.' ;;
  esac
fi
[ "$(id -u)" = 0 ] || fail 'Execute o bootstrap como root.'
[ "$(uname -m)" = x86_64 ] || fail 'O bootstrap exige uma VM Linux x64.'
umask 077
# Ubuntu 24.04 inclui flock (util-linux); protege retomadas do comando remoto.
exec 9>/run/distrischool-bootstrap.lock
flock -n 9 || fail 'Outro bootstrap deste no ainda esta executando.'
install -d -m 700 /etc/rancher/k3s
persist_join_token /etc/rancher/k3s/join-token "$join_token_b64"
unset join_token_b64

export DEBIAN_FRONTEND=noninteractive
apt-get -o DPkg::Lock::Timeout=120 update -qq
apt-get -o DPkg::Lock::Timeout=120 install -y -qq ca-certificates curl python3 tar gzip
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
k3s_version='v1.35.10+k3s1'
curl -fsSL --retry 5 "https://raw.githubusercontent.com/k3s-io/k3s/$k3s_version/install.sh" -o "$work/install-k3s.sh"
if [ "$NODE_ROLE" = server ]; then
  # Chart Traefik v40: service.spec.type; service.type e ignorado nesta versao.
  install -d -m 755 /var/lib/rancher/k3s/server/manifests
  cat > /var/lib/rancher/k3s/server/manifests/traefik-config.yaml <<'YAML'
apiVersion: helm.cattle.io/v1
kind: HelmChartConfig
metadata:
  name: traefik
  namespace: kube-system
spec:
  valuesContent: |-
    service:
      spec:
        type: NodePort
    ports:
      web:
        nodePort: 30880
      websecure:
        expose:
          default: false
YAML
  INSTALL_K3S_VERSION="$k3s_version" K3S_TOKEN_FILE=/etc/rancher/k3s/join-token \
    sh "$work/install-k3s.sh" server --node-name distrischool-server \
    --node-label distrischool.io/node=server --node-ip 10.70.1.4 \
    --disable servicelb --write-kubeconfig-mode 600
  api_ready=false
  for attempt in $(seq 1 120); do
    if /usr/local/bin/kubectl get --raw=/readyz >/dev/null 2>&1; then
      api_ready=true
      break
    fi
    sleep 5
  done
  [ "$api_ready" = true ] || fail 'API K3s nao ficou pronta dentro do prazo.'
  traefik_ready=false
  for attempt in $(seq 1 120); do
    service=$(/usr/local/bin/kubectl -n kube-system get service traefik \
      -o 'jsonpath={.spec.type}{" "}{.spec.ports[?(@.name=="web")].nodePort}' 2>/dev/null || true)
    if [ "$service" = 'NodePort 30880' ]; then
      traefik_ready=true
      break
    fi
    sleep 5
  done
  [ "$traefik_ready" = true ] || fail 'Traefik nao publicou o NodePort 30880 dentro do prazo.'
  /usr/local/bin/kubectl -n kube-system wait --for=create deployment/traefik --timeout=300s
  /usr/local/bin/kubectl -n kube-system rollout status deployment/traefik --timeout=300s

  caddy_version='2.11.9'
  caddy_archive="caddy_${caddy_version}_linux_amd64.tar.gz"
  # SHA-512 publicado em caddy_2.11.9_checksums.txt na release oficial.
  caddy_sha512='0e85544340290a16ce4bfb76fe7d65e9de1bf3a6e67f5ccfff30b30d27ea4c73e078077b7bf3e58ae60b6b12e44327705287059c775bca5782e8ee85ea7edd75'
  curl -fsSL --retry 5 "https://github.com/caddyserver/caddy/releases/download/v${caddy_version}/${caddy_archive}" -o "$work/$caddy_archive"
  (cd "$work" && printf '%s  %s\n' "$caddy_sha512" "$caddy_archive" | sha512sum --check --status) \
    || fail 'Checksum do Caddy nao confere.'
  tar xzf "$work/$caddy_archive" -C "$work" caddy
  install -m 755 "$work/caddy" /usr/local/bin/caddy
  getent group caddy >/dev/null || groupadd --system caddy
  id caddy >/dev/null 2>&1 || useradd --system --gid caddy --home-dir /var/lib/caddy --shell /usr/sbin/nologin caddy
  install -d -m 750 -o caddy -g caddy /var/lib/caddy
  install -d -m 755 /etc/caddy
  cat > /etc/caddy/Caddyfile <<EOF
$PUBLIC_HOST {
	import /etc/caddy/admin-routes/*.caddy
	handle {
		reverse_proxy 10.70.1.4:30880
	}
}
EOF
  chmod 644 /etc/caddy/Caddyfile
  /usr/local/bin/caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
  cat > /etc/systemd/system/caddy.service <<'UNIT'
[Unit]
Description=Caddy HTTPS para DistriSchool
Wants=network-online.target
After=network-online.target k3s.service

[Service]
Type=notify
User=caddy
Group=caddy
Environment=XDG_DATA_HOME=/var/lib/caddy/data
Environment=XDG_CONFIG_HOME=/var/lib/caddy/config
ExecStart=/usr/local/bin/caddy run --config /etc/caddy/Caddyfile --adapter caddyfile
ExecReload=/usr/local/bin/caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile --force
TimeoutStopSec=5s
LimitNOFILE=1048576
AmbientCapabilities=CAP_NET_BIND_SERVICE
CapabilityBoundingSet=CAP_NET_BIND_SERVICE
Restart=on-failure
RestartSec=5s

[Install]
WantedBy=multi-user.target
UNIT
  systemctl daemon-reload
  systemctl enable caddy
  systemctl restart caddy
  systemctl is-active --quiet caddy || fail 'Caddy nao iniciou.'
else
  INSTALL_K3S_VERSION="$k3s_version" K3S_TOKEN_FILE=/etc/rancher/k3s/join-token \
    K3S_URL=https://10.70.1.4:6443 sh "$work/install-k3s.sh" agent \
    --node-name distrischool-worker --node-label distrischool.io/node=worker --node-ip 10.70.1.5
  systemctl is-active --quiet k3s-agent || fail 'Agente K3s nao iniciou.'
fi
printf 'Bootstrap do no distrischool-%s concluido.\n' "$NODE_ROLE"
