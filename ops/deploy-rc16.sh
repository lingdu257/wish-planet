#!/usr/bin/env bash
# Fresh, isolated RC16 install. No existing application data is overwritten.
set -Eeuo pipefail
umask 077
MODE=${1:---check}
SOURCE_DIR=${2:-}
verify_source() {
    (cd "$1" && sha256sum -c <<'SUM'
e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855  backend/__init__.py
b393873e3b80b72ba2da65863caf8982c3dfab72101a869ea3b28d80d819548e  backend/accounts.py
d6df892e31839b51ab2a93febdb51d393ebc7b3807fbb71c80066ec5a3899684  backend/app.py
dab419400feb2222b81828dee96fa8fa9d6af384647eaf71daa921aab5c28995  backend/fees.py
975bdf5f2de8e70e0824b7525fbc7060d1ce854ac1f4cf1f853f4da3e371ff5f  backend/game.py
932c642a6e53eac3e7f0006c281366981a0777657021fe0b09f994e42a53bc0d  backend/growth.py
458dd1f250568a092b088f6646b1b5e6b57631f8ce3a14da506ef66fffb718ac  backend/messages.py
2bb5f2432a7dec7840d0193e9241c0fcfec970ba9c516d31c61190c4415500f7  backend/progress.py
b9a65ea9911ad7869a85966c849df9027eacd12d1416d7dca390bbc7670d81e5  backend/sessions.py
19b0645276d17cc6438d7879adcc3bd3c73724651d140ec7276df5deec0ad6da  backend/spin.py
7b1dc9392d4c60b47f123480f86555af55d89ab6d2a5f99b8b1b52bf2863a971  backend/wheel_choices.py
2c314f8b189006c85b6609d6ce2c6805752d02793236f1443204a083b86de24e  backend/rules.json
575b8df636e2aa2dbff630b193703a41d5147b79f4f23496e4104bed04ceada2  requirements.txt
SUM
)

}
if [[ "$MODE" == --verify-source && $# == 2 ]]; then
    verify_source "$SOURCE_DIR"
    exit
fi
[[ $# -le 2 && ( "$MODE" == --check || "$MODE" == --install ) ]] || {
    echo 'Usage: deploy-rc16.sh --verify-source SOURCE_DIR | --check [SOURCE_DIR] | --install [SOURCE_DIR]'
    exit 2
}
if [[ -n "$SOURCE_DIR" ]]; then
    SOURCE_DIR=$(cd "$SOURCE_DIR" && pwd -P)
    verify_source "$SOURCE_DIR"
fi
[[ $EUID == 0 ]] || { echo 'Please run with sudo.'; exit 2; }
DOMAIN=jianpushibie.top
PORT=18765
REV=26f8515bafc8cb97b5e79bed2177d8e315dc3dc1
SITE=/etc/nginx/sites-available/hymn-studio-public-https.conf
UNIT=/etc/systemd/system/wish-planet.service
ZONE=/etc/nginx/conf.d/wish-planet-rate.conf
SNIPPET=/etc/nginx/snippets/wish-planet-api.conf
ROOT=/opt/wish-planet
CONF=/etc/wish-planet
DATA=/var/lib/wish-planet
for cmd in python3 curl nginx systemctl ss flock install useradd getent; do command -v "$cmd" >/dev/null || { echo "Missing prerequisite: $cmd"; exit 1; }; done
exec 9>/run/lock/wish-planet-install.lock
flock -n 9 || { echo 'Another installation is running.'; exit 1; }
work=$(mktemp -d /tmp/wish-planet.XXXXXXXX)
trap 'rm -rf -- "$work"' EXIT
for p in "$ROOT" "$CONF" "$DATA" "$UNIT" "$ZONE" "$SNIPPET"; do [[ ! -e "$p" && ! -L "$p" ]] || { echo "Existing project path; stop without overwriting: $p"; exit 1; }; done
[[ -f "$SITE" ]] || { echo 'Expected existing HTTPS site not found; no change made.'; exit 1; }
nginx -t
nginx -T > "$work/nginx.txt" 2>&1
# Confirm the expected file is an active nginx input, including symlink paths.
python3 - "$work/nginx.txt" "$SITE" <<'PY'
import os,re,sys
text=open(sys.argv[1]).read(); path=os.path.realpath(sys.argv[2])
files=re.findall(r'^# configuration file (.*):$',text,re.M)
assert any(os.path.realpath(f)==path for f in files),'Existing site is not active'
assert '/wish/api' not in text,'Wish API route already present; no overwrite'
assert 'wishplanet_api' not in text and 'wishplanet_auth' not in text,'Rate zone already exists'
PY
if ss -H -lnt "sport = :$PORT" | grep -q .; then echo 'Loopback port already used; stop.'; exit 1; fi
if getent passwd wishsvc >/dev/null; then echo 'wishsvc already exists; stop for review.'; exit 1; fi
curl -sS --connect-timeout 6 --max-time 12 --resolve "$DOMAIN:443:127.0.0.1" "https://$DOMAIN/" -o /dev/null
# Generate a candidate site without editing nginx. Recognize one unambiguous
# top-level HTTPS server block in the historical site configuration.
python3 - "$SITE" "$work/site.new" "$DOMAIN" "$SNIPPET" <<'PY'
import re,sys
src=open(sys.argv[1]).read(); dst=sys.argv[2]; domain=sys.argv[3]; snippet=sys.argv[4]
# Mask quoted strings and comments while preserving offsets and newlines.
mask=re.sub(r'"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|#[^\n]*',lambda m: ''.join('\n' if c=='\n' else ' ' for c in m.group()),src)
stack=[]; blocks=[]
for m in re.finditer(r'[{}]',mask):
    if m.group()=='{':
        start=m.start(); prefix=mask[:start].rstrip(); stack.append((start, not stack and bool(re.search(r'\bserver\s*$',prefix))))
    else:
        if not stack: raise SystemExit('Unbalanced nginx site; no change')
        start,is_server=stack.pop()
        if is_server: blocks.append((start,m.start()))
if stack: raise SystemExit('Unbalanced nginx site; no change')
found=[]
for a,b in blocks:
    body=mask[a+1:b]; level=0; outer=[]
    for ch in body:
        if ch=='{': level+=1
        outer.append(ch if level==0 else ' ')
        if ch=='}': level-=1
    top=''.join(outer)
    names=re.findall(r'\bserver_name\s+([^;]+);',top)
    listen=re.findall(r'\blisten\s+([^;]+);',top)
    if any(domain in n.split() for n in names) and any(re.search(r'(?:^|:|\s)443(?:\s|$)',l) and 'ssl' in l.split() for l in listen): found.append(b)
if len(found)!=1: raise SystemExit('Expected exactly one matching HTTPS server; no change')
pos=found[0]; open(dst,'w').write(src[:pos]+'\n    include '+snippet+';\n'+src[pos:])
PY
# Preserve the original configuration fingerprint between preflight and publish.
site_hash=$(sha256sum "$SITE" | cut -d' ' -f1)
if [[ "$MODE" == --check ]]; then
  echo 'PRECHECK_OK: existing HTTPS, isolated port and route are ready. No server configuration changed.'
  exit 0
fi
mkdir "$work/source" "$work/source/backend"
base="https://raw.githubusercontent.com/lingdu257/wish-planet/$REV"
for f in backend/{__init__,accounts,app,fees,game,growth,messages,progress,sessions,spin,wheel_choices}.py backend/rules.json requirements.txt; do
  if [[ -n "$SOURCE_DIR" ]]; then
    install -m 0644 -- "$SOURCE_DIR/$f" "$work/source/$f"
  else
    curl -fsSL --retry 2 --connect-timeout 10 --max-time 60 "$base/$f" -o "$work/source/$f"
  fi
done
verify_source "$work/source"
# Fail on missing Python venv support before changing services or nginx.
python3 -m venv "$work/venv-probe"
rm -rf "$work/venv-probe"
# From here on, any partial project files are retained for diagnosis; no old
# project is touched. A failed public route is rolled back separately.
useradd --system --user-group --home-dir "$DATA" --shell /usr/sbin/nologin wishsvc
install -d -m 0755 "$ROOT" "$ROOT/backend"
install -m 0644 "$work/source/backend/"* "$ROOT/backend/"
install -m 0644 "$work/source/requirements.txt" "$ROOT/requirements.txt"
install -d -m 0700 "$CONF"
install -d -m 0700 -o wishsvc -g wishsvc "$DATA"
python3 - "$CONF/credentials.env" "$DATA/wish.db" <<'PY'
import secrets,sys,os
with open(sys.argv[1],'x') as f:
    f.write('WISH_DB='+sys.argv[2]+'\nWISH_ADMIN_TOKEN='+secrets.token_urlsafe(48)+'\nWISH_PLAYER_TOKEN='+secrets.token_urlsafe(48)+'\n')
os.chmod(sys.argv[1],0o600)
PY
# venv files need to be readable by the service account, not writable by it.
(umask 022; python3 -m venv "$ROOT/venv"; "$ROOT/venv/bin/python" -m pip install --disable-pip-version-check -r "$ROOT/requirements.txt")
cat > "$UNIT" <<'UNITFILE'
[Unit]
Description=Wish Planet private backend
After=network.target
[Service]
Type=simple
User=wishsvc
Group=wishsvc
WorkingDirectory=/opt/wish-planet
EnvironmentFile=/etc/wish-planet/credentials.env
ExecStart=/opt/wish-planet/venv/bin/uvicorn backend.app:from_env --factory --host 127.0.0.1 --port 18765 --no-access-log
Restart=on-failure
RestartSec=3
NoNewPrivileges=true
PrivateTmp=true
ProtectSystem=strict
ProtectHome=true
ReadWritePaths=/var/lib/wish-planet
UMask=0077
[Install]
WantedBy=multi-user.target
UNITFILE
chmod 0644 "$UNIT"
systemctl daemon-reload
systemctl start wish-planet.service
healthy=0
for i in {1..12}; do
  if curl -fsS --max-time 2 "http://127.0.0.1:$PORT/health" -o "$work/health.json" && python3 -c 'import json,sys; x=json.load(open(sys.argv[1])); assert x=={"status":"ok","version":"0.16.0"}' "$work/health.json"; then healthy=1; break; fi
  sleep 1
done
[[ "$healthy" == 1 ]] || { systemctl stop wish-planet.service; echo 'Backend health failed; existing nginx unchanged.'; exit 1; }
if [[ $(sha256sum "$SITE" | cut -d' ' -f1) != "$site_hash" ]]; then systemctl stop wish-planet.service; echo 'Existing site changed during install; stop for review.'; exit 1; fi
install -m 0600 "$SITE" "$CONF/nginx-original.conf"
route_changed=0
rollback() {
  if [[ "$route_changed" == 1 ]]; then
    cat "$CONF/nginx-original.conf" > "$SITE"
    rm -f -- "$ZONE" "$SNIPPET"
    nginx -t && systemctl reload nginx || true
  fi
  systemctl stop wish-planet.service || true
  echo 'Publish failed. Existing nginx restored where possible; new project files retained for diagnosis.'
}
trap 'rollback; exit 1' ERR
route_changed=1
cat > "$ZONE" <<'ZONEFILE'
limit_req_zone $binary_remote_addr zone=wishplanet_api:5m rate=12r/s;
limit_req_zone $binary_remote_addr zone=wishplanet_auth:5m rate=12r/m;
ZONEFILE
cat > "$SNIPPET" <<'SNIP'
location ^~ /wish/api/auth/ {
    limit_req zone=wishplanet_auth burst=8 nodelay;
    limit_req_status 429;
    client_max_body_size 64k;
    access_log off;
    proxy_pass http://127.0.0.1:18765/auth/;
    proxy_set_header Authorization $http_authorization;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto https;
    proxy_connect_timeout 5s;
    proxy_read_timeout 25s;
}
location ^~ /wish/api/ {
    limit_req zone=wishplanet_api burst=60 nodelay;
    limit_req_status 429;
    client_max_body_size 64k;
    access_log off;
    proxy_pass http://127.0.0.1:18765/;
    proxy_set_header Authorization $http_authorization;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-Proto https;
    proxy_connect_timeout 5s;
    proxy_read_timeout 25s;
}
SNIP
chmod 0644 "$ZONE" "$SNIPPET"
cat "$work/site.new" > "$SITE"
nginx -t
systemctl reload nginx
curl -fsS --max-time 12 --resolve "$DOMAIN:443:127.0.0.1" "https://$DOMAIN/wish/api/health" -o "$work/public.json"
python3 -c 'import json,sys; assert json.load(open(sys.argv[1]))=={"status":"ok","version":"0.16.0"}' "$work/public.json"
# Production mode must reject anonymous access.
status=$(curl -sS -o /dev/null -w '%{http_code}' --max-time 12 --resolve "$DOMAIN:443:127.0.0.1" "https://$DOMAIN/wish/api/wallet")
[[ "$status" == 401 ]]
systemctl enable wish-planet.service
trap - ERR
route_changed=0
echo 'DEPLOYED_RC16: HTTPS health and anonymous-access checks passed.'
echo 'Admin credential is stored in /etc/wish-planet/credentials.env (root-only). Do not post it in chat or commit it.'
