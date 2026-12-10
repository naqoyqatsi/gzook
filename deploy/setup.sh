#!/usr/bin/env bash
# Prepares the machine for gzook. `./live setup` runs it there as root. It can
# run again to apply changes to the files in this directory.
set -euo pipefail

domain=$1 ip=$2 deployer=$3
here=$(cd "$(dirname "$0")" && pwd)
[[ $EUID == 0 ]] || { echo "Run this with sudo." >&2; exit 1; }
id "$deployer" >/dev/null

fill() { sed "s/@DOMAIN@/$domain/g; s/@IP@/$ip/g; s/@DEPLOYER@/$deployer/g" "$here/$1"; }

echo "User and directories"
id gzook >/dev/null 2>&1 || useradd --system --home-dir /var/lib/gzook --shell /usr/sbin/nologin gzook
install -d -o gzook -g gzook -m 0700 /var/lib/gzook
install -d -o "$deployer" -g "$deployer" -m 0755 /opt/gzook /opt/gzook/releases

echo "Permissions for $deployer"
fill sudoers > "$here/sudoers.filled"
visudo -cqf "$here/sudoers.filled"
install -m 0440 "$here/sudoers.filled" /etc/sudoers.d/gzook

echo "Service"
fill gzook.service > /etc/systemd/system/gzook.service
systemctl daemon-reload
systemctl enable gzook.service
if [[ -x /opt/gzook/server/gzook-server ]]; then systemctl restart gzook.service; fi

echo "Firewall"
ufw allow 3478 comment "gzook audio relay"
ufw allow 49160:49999/udp comment "gzook audio relay"

echo "nginx"
site=/etc/nginx/sites-available/$domain
backup=/root/nginx-$domain.$(date +%Y%m%d-%H%M%S)
if [[ -e $site ]]; then cp "$site" "$backup"; fi
fill nginx.conf > "$site"
ln -sfn "$site" "/etc/nginx/sites-enabled/$domain"
if ! nginx -t; then
  if [[ -e $backup ]]; then cp "$backup" "$site"; else rm "/etc/nginx/sites-enabled/$domain" "$site"; fi
  echo "nginx rejected the new configuration, so the old one is back." >&2
  exit 1
fi
systemctl reload nginx
if [[ -e $backup ]]; then echo "The old nginx configuration is in $backup"; fi
echo "Setup is done."
