#!/usr/bin/env bash
# Start Celestia locally with the dev chat console.
#
# Everything this needs is a parameter with a default, except two things that are
# yours and are never committed: the inference API key and your test phone
# numbers. Both are read from an env file (see "Configuration" below).
#
#   Usage:  ./start.sh [extra --spring.boot args...]
#
#   ./start.sh                                  # dev console, Anthropic, your allow-list
#   ./start.sh --server.port=9090               # anything extra is passed straight through
#   CELESTIA_LLM_PROVIDER=ollama ./start.sh     # a local model instead
#
# Stop it with Ctrl-C. The app runs in the foreground on purpose: a start script
# that daemonises is a start script you later cannot find to kill.
set -euo pipefail

cd "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# ---------------------------------------------------------------------------
# Configuration
#
# WHY THE PHONE NUMBERS ARE NOT IN THIS FILE. A verified phone number is personal
# data under Constitution VII, and a number committed to the repository is in git
# history permanently and visible to anyone who can read the remote. So the
# allow-list is read from an env file that lives outside the repo, alongside the
# API key that is already kept there. Put both in ~/.celestia-eval.env:
#
#   ANTHROPIC_API_KEY=sk-ant-...
#   CELESTIA_ENTITLEMENT_ALLOW_LIST=+91...,+91...
#
# and keep it at mode 600 (chmod 600 ~/.celestia-eval.env).
# ---------------------------------------------------------------------------
ENV_FILE="${CELESTIA_ENV_FILE:-$HOME/.celestia-eval.env}"

if [[ -f "$ENV_FILE" ]]; then
    # shellcheck disable=SC1090
    set -a; . "$ENV_FILE"; set +a
    echo "config: sourced $ENV_FILE"
else
    echo "config: no $ENV_FILE — relying on the current environment" >&2
fi

PROVIDER="${CELESTIA_LLM_PROVIDER:-anthropic}"

# The model names default to OLLAMA's in application.yml and are used for BOTH
# providers, so selecting `anthropic` without setting these sends an Ollama model
# name to the Claude API and gets `404 model: qwen2.5:1.5b`. Setting them here is
# the whole reason this script exists rather than a one-line mvnw command.
if [[ "$PROVIDER" == "anthropic" ]]; then
    export CELESTIA_LLM_MODEL="${CELESTIA_LLM_MODEL:-claude-sonnet-5}"
    export CELESTIA_LLM_FALLBACK_MODEL="${CELESTIA_LLM_FALLBACK_MODEL:-claude-haiku-4-5-20251001}"
fi
export CELESTIA_LLM_PROVIDER="$PROVIDER"

ALLOW_LIST="${CELESTIA_ENTITLEMENT_ALLOW_LIST:-}"
DEV_CONSOLE="${CELESTIA_DEV_CONSOLE_ENABLED:-true}"

# Loopback is not cosmetic. More than one allow-listed number is permitted only
# on a run that is NOT a deployment, and constitution v2.3.0 defines a deployment
# by reachability — so OwnerOnlyAllowListGuard requires the dev console on AND a
# loopback bind before it will allow a second number (ADR-0026, "the
# local-developer exemption"). It also keeps the unauthenticated console off your
# LAN, which is worth having either way.
SERVER_ADDRESS="${CELESTIA_SERVER_ADDRESS:-127.0.0.1}"

LOG_DIR="logs"          # gitignored
LOG_FILE="$LOG_DIR/app.log"

# ---------------------------------------------------------------------------
# Pre-flight. Each check is here because it has actually cost a confusing
# ten minutes at least once.
# ---------------------------------------------------------------------------
fail() { echo "ERROR: $*" >&2; exit 1; }

if [[ "$PROVIDER" == "anthropic" && -z "${ANTHROPIC_API_KEY:-}" ]]; then
    fail "ANTHROPIC_API_KEY is not set. Put it in $ENV_FILE, or run with
       CELESTIA_LLM_PROVIDER=ollama to use a local model instead.
       Onboarding needs no model at all and works either way."
fi

if [[ -z "$ALLOW_LIST" ]]; then
    cat >&2 <<'NOTE'
WARNING: CELESTIA_ENTITLEMENT_ALLOW_LIST is empty, so NOBODY can be answered.
         An empty list denies everyone by design — the safe default for a key
         somebody forgets to set (SPEC-012 FR-003).
         Onboarding still works and is fully testable; questions will return
         the honest "not open yet" reply.
         To answer questions, add this line to your env file:
             CELESTIA_ENTITLEMENT_ALLOW_LIST=+919xxxxxxxxx
NOTE
fi

# MySQL. Flyway runs 9 migrations at startup and the app will not boot without it.
DB_HOST="${DB_HOST:-localhost}"
DB_PORT="${DB_PORT:-3306}"
if ! nc -z -w2 "$DB_HOST" "$DB_PORT" 2>/dev/null; then
    fail "no MySQL on $DB_HOST:$DB_PORT. Start it, then run this again.
       The app needs it: Flyway applies the schema at boot.
       Credentials default to celestia/celestia — override with DB_USER / DB_PASSWORD."
fi

mkdir -p "$LOG_DIR"

# ---------------------------------------------------------------------------
# Go
# ---------------------------------------------------------------------------
ARGS=(
    "--celestia.dev-console.enabled=$DEV_CONSOLE"
    "--server.address=$SERVER_ADDRESS"
)
[[ -n "$ALLOW_LIST" ]] && ARGS+=("--celestia.entitlement.allow-list=$ALLOW_LIST")
ARGS+=("$@")

cat <<SUMMARY

  provider     $PROVIDER${CELESTIA_LLM_MODEL:+ ($CELESTIA_LLM_MODEL)}
  dev console  $DEV_CONSOLE
  bound to     $SERVER_ADDRESS
  allow-list   ${ALLOW_LIST:-(empty — nobody is answered)}
  database     $DB_HOST:$DB_PORT
  log          $LOG_FILE

  console      http://localhost:8080/dev-console.html
  logs         tail -f $LOG_FILE

SUMMARY

# tee so the console shows progress and the log survives the session. The
# pipeline would otherwise hide a non-zero exit, so fail on the mvnw status.
set -o pipefail
exec ./mvnw -pl agent spring-boot:run \
    -Dspring-boot.run.arguments="$(printf '%s ' "${ARGS[@]}")" \
    2>&1 | tee "$LOG_FILE"
