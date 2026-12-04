#!/usr/bin/env bash
# Run only for a trusted, checked-out branch commit on the deployment server.
set -euo pipefail
umask 077

target=${1:-}
sha=${2:-}
if [[ ! "$target" =~ ^(live|test)$ || ! "$sha" =~ ^[0-9a-f]{40}$ ]]; then
  echo "Usage: bash deploy/deploy.sh live|test <full-commit-sha>" >&2
  exit 1
fi

repo=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)
project="ctf-$target"
directory="/opt/$project"
env_file="$directory/deploy.env"
if [[ "$(git -C "$repo" rev-parse HEAD)" != "$sha" ]]; then
  echo "Refusing to deploy a SHA different from the checkout." >&2
  exit 1
fi
if [[ ! -r "$env_file" || "$(stat -c %a "$env_file")" != 600 ]]; then
  echo "Provision $env_file for the deploy user with mode 600 first." >&2
  exit 1
fi
if [[ "$target" == live && ! -f "$directory/bootstrap-complete" ]]; then
  echo "Live Compose bootstrap is incomplete; follow docs/14-compose-deployment.md." >&2
  exit 1
fi
if [[ "$target" == test ]] && { [[ ! -f "$directory/on-demand-ready" ]] ||
    ! systemctl is-active --quiet ctf-staging-control; }; then
  echo "Provision the curated staging baseline and start ctf-staging-control before deploying." >&2
  exit 1
fi

mkdir -p "$HOME/.local/state/ctf"
exec 9>"$HOME/.local/state/ctf/deploy.lock"
if ! flock -n 9; then
  echo "Another deployment is running on this server." >&2
  exit 1
fi

export RELEASE_SHA="$sha"
compose=(docker compose --project-name "$project" --env-file "$env_file" -f "$repo/deploy/compose.yml")
config_file=$(mktemp)
trap 'rm -f -- "$config_file"' EXIT
"${compose[@]}" config --format json >"$config_file"
python3 "$repo/deploy/check_config.py" "$target" "$config_file"
# The resolved configuration contains credentials. Never print or retain it.
rm -f -- "$config_file"

if [[ "$target" == live ]] && ! docker volume inspect ctf-live_pgdata >/dev/null 2>&1; then
  echo "Live database volume is missing; refusing to create an empty replacement." >&2
  exit 1
fi

network="$project-challenges"
if docker network inspect "$network" >/dev/null 2>&1; then
  owner=$(docker network inspect "$network" --format '{{index .Labels "ctf.environment"}}')
  if [[ "$owner" != "$target" ]]; then
    echo "Existing $network lacks the expected ownership label; inspect it manually." >&2
    exit 1
  fi
else
  docker network create --label "ctf.environment=$target" "$network" >/dev/null
fi

# Build sequentially to avoid live/test and frontend/backend build memory spikes.
for service in app terminal frontend; do
  "${compose[@]}" -f "$repo/deploy/compose.build.yml" build "$service"
done

release="$directory/releases/$sha"
mkdir -p "$release"
cp "$repo/deploy/compose.yml" "$release/compose.yml"
if [[ "$target" == test ]]; then
  cp "$repo/deploy/compose.session.yml" "$release/compose.session.yml"
  systemctl is-active --quiet ctf-staging-control
  python3 "$directory/control/staging.py" deploy "$sha"
  echo "$project deployed commit $sha for a one-hour test session."
  exit 0
fi
printf '%s\n' "$sha" >"$directory/candidate-release"
"${compose[@]}" up -d --no-build --wait --wait-timeout 240

port=80
# Test Nginx locally; upstream university firewall reachability is a separate check.
curl --fail --silent --show-error --max-time 15 \
  "http://127.0.0.1:$port/api/health" >/dev/null
curl --fail --silent --show-error --max-time 15 \
  "http://127.0.0.1:$port/terminal/health" >/dev/null
curl --fail --silent --show-error --max-time 15 \
  "http://127.0.0.1:$port/en/login" >/dev/null

if [[ -f "$directory/current-release" ]]; then
  cp "$directory/current-release" "$directory/previous-release"
fi
printf '%s\n' "$sha" >"$directory/current-release.next"
mv "$directory/current-release.next" "$directory/current-release"
echo "$project deployed commit $sha; local stack and Nginx health checks passed."
