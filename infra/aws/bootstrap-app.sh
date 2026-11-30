#!/bin/bash
# Executado por SSM no server, depois da stack estar pronta.
set -eu
: "${PUBLIC_URL:?PUBLIC_URL obrigatoria}"
: "${RELEASE_TAG:?RELEASE_TAG obrigatoria}"
cluster_ready=false
for attempt in $(seq 1 120); do
  if /usr/local/bin/kubectl get nodes --no-headers 2>/dev/null | awk '$2 == "Ready" {n++} END {exit n < 2}'; then
    cluster_ready=true
    break
  fi
  sleep 5
done
if [ "$cluster_ready" != true ]; then
  printf 'Os dois nos K3s nao ficaram Ready dentro do prazo; bootstrap interrompido.\n' >&2
  exit 1
fi
/usr/local/bin/kubectl wait --for=condition=Ready nodes --all --timeout=300s
id distrischool >/dev/null 2>&1 || useradd --system --home-dir /var/lib/distrischool --shell /sbin/nologin distrischool
install -d -m 750 -o root -g distrischool /etc/distrischool
install -d -m 700 -o distrischool -g distrischool /var/lib/distrischool
chown distrischool:distrischool /etc/distrischool/app.env
chmod 600 /etc/distrischool/app.env
chown root:root /opt/distrischool/*.py /opt/distrischool/*.sh
chmod 755 /opt/distrischool/*.py
export REPOSITORY=luizvitord/projetocompdist
export ENV_FILE=/etc/distrischool/app.env
export KUBECONFIG=/etc/rancher/k3s/k3s.yaml
export STATE_DIR=/var/lib/distrischool
export ADMIN_INTERFACES=false
if [ -f /etc/distrischool/deploy.env ] && grep -qx 'ADMIN_INTERFACES=true' /etc/distrischool/deploy.env; then
  export ADMIN_INTERFACES=true
fi
python3 /opt/distrischool/deploy.py --bootstrap --release-tag "$RELEASE_TAG"
kubectl apply -f - <<'YAML'
apiVersion: v1
kind: ServiceAccount
metadata:
  name: distrischool-deployer
  namespace: distrischool
---
apiVersion: rbac.authorization.k8s.io/v1
kind: Role
metadata:
  name: distrischool-deployer
  namespace: distrischool
rules:
  - apiGroups: [""]
    resources: [secrets, configmaps, services, serviceaccounts, persistentvolumeclaims]
    verbs: [get, list, watch, create, patch, update]
  - apiGroups: [""]
    resources: [pods, endpoints, events]
    verbs: [get, list, watch]
  - apiGroups: [apps]
    resources: [deployments, statefulsets, replicasets]
    verbs: [get, list, watch, create, patch, update]
  - apiGroups: [autoscaling]
    resources: [horizontalpodautoscalers]
    verbs: [get, list, watch, create, patch, update]
  - apiGroups: [policy]
    resources: [poddisruptionbudgets]
    verbs: [get, list, watch, create, patch, update]
  - apiGroups: [networking.k8s.io]
    resources: [ingresses]
    verbs: [get, list, watch, create, patch, update]
  - apiGroups: [rbac.authorization.k8s.io]
    resources: [roles, rolebindings]
    verbs: [get, list, watch, create, patch, update]
---
apiVersion: rbac.authorization.k8s.io/v1
kind: RoleBinding
metadata:
  name: distrischool-deployer
  namespace: distrischool
subjects:
  - kind: ServiceAccount
    name: distrischool-deployer
    namespace: distrischool
roleRef:
  kind: Role
  name: distrischool-deployer
  apiGroup: rbac.authorization.k8s.io
---
apiVersion: v1
kind: Secret
metadata:
  name: distrischool-deployer-token
  namespace: distrischool
  annotations:
    kubernetes.io/service-account.name: distrischool-deployer
type: kubernetes.io/service-account-token
YAML
python3 - <<'PY'
import base64,json,os,pathlib,subprocess,time
for attempt in range(30):
    data=json.loads(subprocess.check_output(['kubectl','-n','distrischool','get','secret','distrischool-deployer-token','-o','json']))
    if data.get('data',{}).get('token'):break
    time.sleep(2)
else:raise SystemExit('Token do reconciliador nao ficou pronto.')
config={'apiVersion':'v1','kind':'Config','current-context':'demo','clusters':[{'name':'demo','cluster':{'server':'https://127.0.0.1:6443','certificate-authority-data':data['data']['ca.crt']}}], 'contexts':[{'name':'demo','context':{'cluster':'demo','user':'deployer','namespace':'distrischool'}}], 'users':[{'name':'deployer','user':{'token':base64.b64decode(data['data']['token']).decode()}}]}
path=pathlib.Path('/etc/distrischool/kubeconfig')
descriptor=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_TRUNC,0o600)
with os.fdopen(descriptor,'w') as stream:json.dump(config,stream)
PY
cat > /etc/distrischool/deploy.env <<EOF
REPOSITORY=luizvitord/projetocompdist
PUBLIC_URL=$PUBLIC_URL
ENV_FILE=/etc/distrischool/app.env
KUBECONFIG=/etc/distrischool/kubeconfig
STATE_DIR=/var/lib/distrischool
ADMIN_INTERFACES=$ADMIN_INTERFACES
PATH=/usr/local/bin:/usr/bin:/bin
EOF
chmod 600 /etc/distrischool/deploy.env /etc/distrischool/kubeconfig
chown distrischool:distrischool /etc/distrischool/deploy.env /etc/distrischool/kubeconfig
chown -R distrischool:distrischool /var/lib/distrischool
install -m 644 /opt/distrischool/distrischool-deploy.service /etc/systemd/system/
install -m 644 /opt/distrischool/distrischool-deploy.timer /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now distrischool-deploy.timer
kubectl -n distrischool get pods
printf 'Aplicacao implantada em %s\n' "$PUBLIC_URL"
