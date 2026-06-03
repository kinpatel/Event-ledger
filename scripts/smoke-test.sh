#!/usr/bin/env bash
set -euo pipefail

GATEWAY_URL="http://localhost:8080"
ACCOUNT_URL="http://localhost:8081"

while [[ $# -gt 0 ]]; do
  case $1 in
    --gateway-url) GATEWAY_URL="$2"; shift 2 ;;
    --account-url) ACCOUNT_URL="$2"; shift 2 ;;
    *) echo "Unknown arg: $1"; exit 1 ;;
  esac
done

PASS=0
FAIL=0

# Unique suffix so the script is safe to run multiple times against the same in-memory DB
RUN_ID=$(date +%s)
ACCT="smoke-acct-$RUN_ID"
EVT1="smoke-evt-${RUN_ID}-1"
EVT2="smoke-evt-${RUN_ID}-2"

json_field() {
  # Extract a top-level JSON field value without requiring jq
  python3 -c "import sys, json; print(json.load(sys.stdin)['$1'])"
}

json_length() {
  python3 -c "import sys, json; print(len(json.load(sys.stdin)))"
}

assert_status() {
  local label="$1" expected="$2" actual="$3"
  if [[ "$actual" == "$expected" ]]; then
    echo "  PASS  $label (HTTP $actual)"
    PASS=$((PASS + 1))
  else
    echo "  FAIL  $label — expected HTTP $expected, got HTTP $actual"
    FAIL=$((FAIL + 1))
  fi
}

assert_value() {
  local label="$1" expected="$2" actual="$3"
  if [[ "$actual" == "$expected" ]]; then
    echo "  PASS  $label ($actual)"
    PASS=$((PASS + 1))
  else
    echo "  FAIL  $label — expected '$expected', got '$actual'"
    FAIL=$((FAIL + 1))
  fi
}

echo "Event Ledger smoke test  (run-id: $RUN_ID)"
echo "  Gateway:         $GATEWAY_URL"
echo "  Account Service: $ACCOUNT_URL"
echo ""

# 1. Submit CREDIT
STATUS=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY_URL/events" \
  -H "Content-Type: application/json" \
  -d "{\"eventId\":\"$EVT1\",\"accountId\":\"$ACCT\",\"type\":\"CREDIT\",\"amount\":150.00,\"currency\":\"USD\",\"eventTimestamp\":\"2026-05-15T14:00:00Z\"}")
assert_status "POST /events (CREDIT, new)" 201 "$STATUS"

# 2. Submit DEBIT
STATUS=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY_URL/events" \
  -H "Content-Type: application/json" \
  -d "{\"eventId\":\"$EVT2\",\"accountId\":\"$ACCT\",\"type\":\"DEBIT\",\"amount\":50.00,\"currency\":\"USD\",\"eventTimestamp\":\"2026-05-15T14:01:00Z\"}")
assert_status "POST /events (DEBIT, new)" 201 "$STATUS"

# 3. Idempotency — resubmit CREDIT
STATUS=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY_URL/events" \
  -H "Content-Type: application/json" \
  -d "{\"eventId\":\"$EVT1\",\"accountId\":\"$ACCT\",\"type\":\"CREDIT\",\"amount\":150.00,\"currency\":\"USD\",\"eventTimestamp\":\"2026-05-15T14:00:00Z\"}")
assert_status "POST /events (duplicate → idempotent)" 200 "$STATUS"

# 4. Balance = 100.00 (150 CREDIT - 50 DEBIT)
BALANCE_RAW=$(curl -s "$ACCOUNT_URL/accounts/$ACCT/balance" | json_field balance)
BALANCE_INT="${BALANCE_RAW%%.*}"
assert_value "GET /accounts/balance equals 100" "100" "$BALANCE_INT"

# 5. Event list returns exactly 2 events
COUNT=$(curl -s "$GATEWAY_URL/events?account=$ACCT" | json_length)
assert_value "GET /events?account= returns 2 events" "2" "$COUNT"

# 6. GET single event by ID
STATUS=$(curl -s -o /dev/null -w "%{http_code}" "$GATEWAY_URL/events/$EVT1")
assert_status "GET /events/:id (found)" 200 "$STATUS"

# 7. Unknown event → 404
STATUS=$(curl -s -o /dev/null -w "%{http_code}" "$GATEWAY_URL/events/does-not-exist-$RUN_ID")
assert_status "GET /events/:id (not found → 404)" 404 "$STATUS"

# 8. Validation — missing eventId → 400
STATUS=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$GATEWAY_URL/events" \
  -H "Content-Type: application/json" \
  -d "{\"accountId\":\"$ACCT\",\"type\":\"CREDIT\",\"amount\":10.00,\"currency\":\"USD\",\"eventTimestamp\":\"2026-05-15T14:00:00Z\"}")
assert_status "POST /events (missing eventId → 400)" 400 "$STATUS"

# 9. Gateway health
GW_STATUS=$(curl -s "$GATEWAY_URL/actuator/health" | json_field status)
assert_value "GET /actuator/health (gateway)" "UP" "$GW_STATUS"

# 10. Account Service health
AS_STATUS=$(curl -s "$ACCOUNT_URL/actuator/health" | json_field status)
assert_value "GET /actuator/health (account-service)" "UP" "$AS_STATUS"

echo ""
echo "Results: $PASS passed, $FAIL failed"
[[ $FAIL -eq 0 ]]
