#!/usr/bin/env bash
# Запуск только на отдельной учебной базе с PORT_DEMO=true.
set -euo pipefail
[[ "${PORT_DEMO:-}" == true && "${PORT_HTTP_PORT:-8080}" == 8080 ]]
tmp=$(mktemp -d)
url=http://127.0.0.1:8080
java -jar target/port-desk-1.0.0.jar >"$tmp/server.log" 2>&1 &
server=$!
cleanup() {
  if [[ $? != 0 ]]; then
    echo "Last server messages"
    tail -90 "$tmp/server.log"
  fi
  kill "$server" 2>/dev/null || true
  wait "$server" || true
  rm -rf "$tmp"
}
trap cleanup EXIT
trap 'echo "Failed at line $LINENO"' ERR
for i in {1..60}; do
  if curl -fs -c "$tmp/cookies" "$url/login" -o "$tmp/form"; then break; fi
  if ! kill -0 "$server" || [[ $i == 60 ]]; then cat "$tmp/server.log"; exit 1; fi
  sleep 1
done
echo "Login page ready"
token=$(grep -o 'name="_csrf"[^>]*' "$tmp/form" | sed -E 's/.*value="([^"]+)".*/\1/')
[[ -n "$token" ]]
curl -fs -w 'Login HTTP %{http_code} %{redirect_url}\n' -b "$tmp/cookies" -c "$tmp/cookies" --data-urlencode "_csrf=$token" \
  -d 'username=reader&password=PortReader-2026' "$url/login" -o /dev/null
get() { curl -fs -b "$tmp/cookies" "$url/$1"; }
echo "Checking reader view"
curl -fs -b "$tmp/cookies" -w 'Journal HTTP %{http_code} %{redirect_url}\n' "$url/calls" -o "$tmp/calls"
grep -o '<title>[^<]*' "$tmp/calls" || true
grep -q '09.12.2026 08:35' "$tmp/calls"
! grep -q '/calls/new' "$tmp/calls" || exit 1
echo "Checking API"
get api/stats >"$tmp/stats"
cat "$tmp/stats"
grep -Eq '"averageWait" *: *36' "$tmp/stats"
grep -Eq '"maxWait" *: *58' "$tmp/stats"
for route in calls/new admin/users; do
  status=$(curl -s -b "$tmp/cookies" -o /dev/null -w '%{http_code}' "$url/$route")
  echo "$route HTTP $status"
  [[ $status == 403 ]]
done
status=$(curl -s -b "$tmp/cookies" -o /dev/null -w '%{http_code}' -X POST "$url/calls/new")
echo "POST without CSRF HTTP $status"
[[ $status == 403 ]]
echo 'PostgreSQL and HTTP checks passed'
if [[ "${PORT_BROWSER_TESTS:-false}" == true ]]; then
  python3 scripts/screens.py
  kill "$server"
  wait "$server" || true
  java -jar target/port-desk-1.0.0.jar >"$tmp/server.log" 2>&1 &
  server=$!
  for i in {1..60}; do
    if curl -fs "$url/login" -o /dev/null; then break; fi
    if ! kill -0 "$server" || [[ $i == 60 ]]; then exit 1; fi
    sleep 1
  done
  python3 scripts/screens.py --after-restart
fi
