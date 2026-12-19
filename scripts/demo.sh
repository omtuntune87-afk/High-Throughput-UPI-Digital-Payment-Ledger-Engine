#!/usr/bin/env bash
set -euo pipefail
# SIMULATED demo. No real UPI/NPCI/bank integration.
BASE_URL=${BASE_URL:-http://localhost:8080}
COMPOSE_FILE=${COMPOSE_FILE:-docker-compose.full.yml}

json() { python3 -m json.tool; }
field() { python3 -c "import sys,json; d=json.load(sys.stdin); print(d$1)"; }

echo "== health =="
curl -sf "$BASE_URL/actuator/health" | json

SUFFIX=$(date +%s)
EMAIL_A="demo-a-${SUFFIX}@example.com"
EMAIL_B="demo-b-${SUFFIX}@example.com"

echo "== register users =="
A=$(curl -sf -X POST "$BASE_URL/api/v1/auth/register" -H 'Content-Type: application/json' -d "{\"email\":\"$EMAIL_A\",\"password\":\"password-123\"}")
B=$(curl -sf -X POST "$BASE_URL/api/v1/auth/register" -H 'Content-Type: application/json' -d "{\"email\":\"$EMAIL_B\",\"password\":\"password-123\"}")
echo "$A" | json
AT=$(echo "$A" | python3 -c 'import sys,json; print(json.load(sys.stdin)["accessToken"])')
BT=$(echo "$B" | python3 -c 'import sys,json; print(json.load(sys.stdin)["accessToken"])')
ADMIN_USER_ID=$(echo "$A" | python3 -c 'import sys,json; print(json.load(sys.stdin)["user"]["id"])')

echo "== create accounts/vpas =="
AA=$(curl -sf -X POST "$BASE_URL/api/v1/accounts" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -d '{"accountType":"CUSTOMER","currency":"INR"}' | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')
BA=$(curl -sf -X POST "$BASE_URL/api/v1/accounts" -H "Authorization: Bearer $BT" -H 'Content-Type: application/json' -d '{"accountType":"CUSTOMER","currency":"INR"}' | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')
curl -sf -X POST "$BASE_URL/api/v1/accounts/$AA/vpas" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -d "{\"handle\":\"demo-a-${SUFFIX}@sim\"}" | json
curl -sf -X POST "$BASE_URL/api/v1/accounts/$BA/vpas" -H "Authorization: Bearer $BT" -H 'Content-Type: application/json' -d "{\"handle\":\"demo-b-${SUFFIX}@sim\"}" | json

echo "== fund (idempotent) =="
curl -sf -X POST "$BASE_URL/api/v1/payments/fund" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H "Idempotency-Key: demo-fund-${SUFFIX}" -d "{\"accountId\":\"$AA\",\"amountPaise\":100000}" | json

echo "== successful transfer =="
TXN_RESP=$(curl -sf -X POST "$BASE_URL/api/v1/payments/transfer" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H "Idempotency-Key: demo-tx-${SUFFIX}" -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b-${SUFFIX}@sim\",\"amountPaise\":1000}")
echo "$TXN_RESP" | json
TXN_ID=$(echo "$TXN_RESP" | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')

echo "== failed transfer (insufficient funds) =="
curl -s -X POST "$BASE_URL/api/v1/payments/transfer" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H "Idempotency-Key: demo-tx-fail-${SUFFIX}" -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b-${SUFFIX}@sim\",\"amountPaise\":999999999}" | json

echo "== concurrent transfers (same source) =="
TMP=$(mktemp -d)
for i in 1 2; do
  curl -s -o "$TMP/r$i.json" -w "%{http_code}" -X POST "$BASE_URL/api/v1/payments/transfer" \
    -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H "Idempotency-Key: demo-conc-${SUFFIX}-$i" \
    -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b-${SUFFIX}@sim\",\"amountPaise\":80000}" > "$TMP/code$i.txt" &
done
wait
echo "result 1 code=$(cat $TMP/code1.txt) body=$(cat $TMP/r1.json)"
echo "result 2 code=$(cat $TMP/code2.txt) body=$(cat $TMP/r2.json)"

echo "== duplicate transfer (same idempotency key) =="
curl -sf -X POST "$BASE_URL/api/v1/payments/transfer" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H "Idempotency-Key: demo-tx-${SUFFIX}" -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b-${SUFFIX}@sim\",\"amountPaise\":1000}" | json

echo "== refund (receiver refunds sender; partial) =="
curl -s -X POST "$BASE_URL/api/v1/payments/refunds" -H "Authorization: Bearer $BT" -H 'Content-Type: application/json' -H "Idempotency-Key: demo-refund-${SUFFIX}" -d "{\"originalTransactionId\":\"$TXN_ID\",\"amountPaise\":500}" | json

echo "== balances after refund =="
curl -sf "$BASE_URL/api/v1/accounts/$AA/balance" -H "Authorization: Bearer $AT" | json
curl -sf "$BASE_URL/api/v1/accounts/$BA/balance" -H "Authorization: Bearer $BT" | json

echo "== reconciliation (admin) =="
docker compose -f "$COMPOSE_FILE" exec -T db psql -U "${POSTGRES_ADMIN_USER:-postgres}" -d "${POSTGRES_DB:-ledger}" -c "INSERT INTO ledger.user_roles (user_id, role_id, granted_at) VALUES ('${ADMIN_USER_ID}', 2, NOW()) ON CONFLICT DO NOTHING;" >/dev/null
# re-login to pick up ADMIN role in JWT? JWT contains roles at issuance time; easier to login again.
ADMIN_LOGIN=$(curl -sf -X POST "$BASE_URL/api/v1/auth/login" -H 'Content-Type: application/json' -d "{\"email\":\"$EMAIL_A\",\"password\":\"password-123\"}")
ADMIN_TOKEN=$(echo "$ADMIN_LOGIN" | python3 -c 'import sys,json; print(json.load(sys.stdin)["accessToken"])')
curl -s "$BASE_URL/api/v1/admin/integrity/mismatches" -H "Authorization: Bearer $ADMIN_TOKEN" | json

echo "== demo complete =="
