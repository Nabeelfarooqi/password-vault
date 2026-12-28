#!/usr/bin/env bash
# Starts the real JavaFX app with a throwaway local vault and works through it like a user.
# Run from the repo root inside xvfb-run.
set -euo pipefail

export VAULT_STORE=local
VAULT_HOME="$(mktemp -d)"
export VAULT_HOME
mkdir -p screenshots

mvn --batch-mode --quiet javafx:run &
app=$!
trap 'kill "$app" 2>/dev/null || true; pkill -f com.nabeel.vault.PasswordManagerApp || true' EXIT

for _ in $(seq 60); do
  window="$(xdotool search --name '^Password Vault$' 2>/dev/null | tail -1 || true)"
  [ -n "$window" ] && break
  sleep 1
done
[ -n "${window:-}" ] || { echo 'The app window never opened'; exit 1; }
xdotool windowmove "$window" 0 0
xdotool windowfocus "$window" || true
sleep 3
import -window "$window" screenshots/create.png

xdotool type --delay 40 'correct horse battery'
xdotool key Tab
xdotool type --delay 40 'correct horse battery'
xdotool key Return

for _ in $(seq 20); do
  [ -s "$VAULT_HOME/vault.txt" ] && break
  sleep 1
done
[ -s "$VAULT_HOME/vault.txt" ] || { echo 'No vault was created'; exit 1; }
sleep 2
window="$(xdotool search --name '^Password Vault$' | tail -1)"
xdotool windowfocus "$window" || true

add() { # site and username; the app generates the password
  eval "$(xdotool getwindowgeometry --shell "$window")"
  xdotool mousemove $((X + 90)) $((Y + 95)) click 1
  xdotool type --delay 40 "$1"
  xdotool key Tab
  xdotool type --delay 40 "$2"
  xdotool mousemove $((X + WIDTH - 60)) $((Y + 95)) click 1
  sleep 2
}
add github.com nabeel
add accounts.google.com demo@example.com
add steampowered.com nabeel
import -window "$window" screenshots/vault.png

saved="$(($(wc -l < "$VAULT_HOME/vault.txt") - 1))"
echo "Saved logins: $saved"
[ "$saved" -ge 1 ] || { echo 'Saving a login failed'; exit 1; }
if grep -qE 'github|nabeel' "$VAULT_HOME/vault.txt"; then echo 'The vault file is readable'; exit 1; fi
