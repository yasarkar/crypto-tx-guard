#!/usr/bin/env bash
# Crypto Tx Guard API - demo traffic generator (ESOF401).
#
# Sends three transaction types to POST /api/tx/evaluate:
#   normal      clean transfer                       -> ALLOW  (INFO log, score 100)
#   suspicious  unlimited ERC20 approval             -> REVIEW (WARN log, score 60)
#   blocked     blacklisted destination + approval   -> BLOCK  (ERROR log, score 0)
#
# Each request uses a new sender address, so VELOCITY_ANOMALY does not trigger.
# The script talks to BASE_URL over HTTP; it works for Docker Compose and for a
# local app (mvn spring-boot:run or java -jar).
#
# Usage:
#   scripts/traffic.sh                        # run until Ctrl+C
#   ROUNDS=5 INTERVAL=1 scripts/traffic.sh    # five rounds, one second apart
#   BASE_URL=http://localhost:8080 scripts/traffic.sh
#
# Environment:
#   BASE_URL  API address (default: http://localhost:8080)
#   ROUNDS    Round count; 0 runs until Ctrl+C (default: 0)
#   INTERVAL  Seconds between rounds (default: 2)

set -eu

BASE_URL="${BASE_URL:-http://localhost:8080}"
ROUNDS="${ROUNDS:-0}"
INTERVAL="${INTERVAL:-2}"

for value in "$ROUNDS" "$INTERVAL"; do
  case "$value" in
    ''|*[!0-9]*)
      printf 'ERROR: ROUNDS and INTERVAL must be non-negative integers.\n' >&2
      exit 1
      ;;
  esac
done

TARGET="0x3333333333333333333333333333333333333333"
TOKEN="0x4444444444444444444444444444444444444444"
BLACKLISTED="0xdead00000000000000000000000000000000beef"
# approve(spender, MAX_UINT256): unlimited ERC20 approval (same as README example).
UNLIMITED_APPROVE="0x095ea7b3000000000000000000000000deadbeef00000000000000000000000000000000ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"

# Unique sender per request: timestamp + PID seed, plus a running counter.
seed=$(( $(date +%s) * 1000000 + ($$ % 1000) * 1000 ))
round=0
request_count=0
failures=0

next_sender() {
  request_count=$((request_count + 1))
  sender=$(printf '0x%040x' $((seed + request_count)))
}

send_tx() {
  label="$1"
  expected="$2"
  body="$3"

  response=$(curl -sS --max-time 5 -X POST "$BASE_URL/api/tx/evaluate" \
    -H "Content-Type: application/json" -d "$body" 2>/dev/null) || response=""

  if [ -z "$response" ]; then
    printf '  %-12s request failed (expected %s)\n' "$label" "$expected"
    failures=$((failures + 1))
    return
  fi

  decision=$(printf '%s' "$response" | sed -n 's/.*"decision":"\([A-Z]*\)".*/\1/p')
  score=$(printf '%s' "$response" | sed -n 's/.*"trustScore":\([0-9]*\).*/\1/p')

  if [ "$decision" = "$expected" ]; then
    printf '  %-12s %-6s score=%s ok\n' "$label" "$decision" "$score"
  else
    printf '  %-12s %-6s score=%s UNEXPECTED (expected %s)\n' \
      "$label" "${decision:-?}" "${score:-?}" "$expected"
    failures=$((failures + 1))
  fi
}

run_round() {
  next_sender
  send_tx "normal" ALLOW \
    "{\"fromAddress\":\"$sender\",\"toAddress\":\"$TARGET\",\"chain\":\"ethereum\",\"token\":\"USDC\",\"amountUsd\":100}"
  next_sender
  send_tx "suspicious" REVIEW \
    "{\"fromAddress\":\"$sender\",\"toAddress\":\"$TOKEN\",\"chain\":\"ethereum\",\"token\":\"USDC\",\"amountUsd\":250,\"calldata\":\"$UNLIMITED_APPROVE\"}"
  next_sender
  send_tx "blocked" BLOCK \
    "{\"fromAddress\":\"$sender\",\"toAddress\":\"$BLACKLISTED\",\"chain\":\"ethereum\",\"token\":\"USDC\",\"amountUsd\":25000,\"calldata\":\"$UNLIMITED_APPROVE\"}"
}

stopped() {
  printf '\nStopped. Rounds started: %d, requests: %d, unexpected: %d\n' \
    "$round" "$request_count" "$failures"
  exit 0
}

if ! curl -fsS --max-time 5 "$BASE_URL/health" >/dev/null 2>&1; then
  printf 'ERROR: %s/health is not reachable. Start the app first.\n' "$BASE_URL" >&2
  exit 1
fi

printf 'Crypto Tx Guard demo traffic -> %s (rounds: %s, interval: %ss)\n' \
  "$BASE_URL" "$ROUNDS" "$INTERVAL"

trap stopped INT TERM

while [ "$ROUNDS" -eq 0 ] || [ "$round" -lt "$ROUNDS" ]; do
  round=$((round + 1))
  printf 'Round %d\n' "$round"
  run_round
  if [ "$ROUNDS" -eq 0 ] || [ "$round" -lt "$ROUNDS" ]; then
    sleep "$INTERVAL"
  fi
done

printf 'Done. Rounds: %d, requests: %d, unexpected: %d\n' \
  "$round" "$request_count" "$failures"
[ "$failures" -eq 0 ] || exit 1
