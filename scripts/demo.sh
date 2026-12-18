#!/usr/bin/env bash
set -euo pipefail
# SIMULATED demo. No real UPI/NPCI/bank integration.
BASE_URL=${BASE_URL:-http://localhost:8080}

json() { python3 -c "import sys,json; d=json.load(sys.stdin); print(json.dumps(d, indent=2))"; }
field() { python3 -c "import sys,json; d=json.load(sys.stdin); print(d$1)"; }

echo "== health =="
curl -s "$BASE_URL/actuator/health" | json

echo "== register users =="
A=$(curl -s -X POST "$BASE_URL/api/v1/auth/register" -H 'Content-Type: application/json' -d '{"email":"demo-a@example.com","password":"password-123"}')
B=$(curl -s -X POST "$BASE_URL/api/v1/auth/register" -H 'Content-Type: application/json' -d '{"email":"demo-b@example.com","password":"password-123"}')
AT=$(echo "$A" | python3 -c 'import sys,json; print(json.load(sys.stdin)["accessToken"])')
BT=$(echo "$B" | python3 -c 'import sys,json; print(json.load(sys.stdin)["accessToken"])')

echo "== create accounts/vpas =="
AA=$(curl -s -X POST "$BASE_URL/api/v1/accounts" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -d '{"accountType":"CUSTOMER","currency":"INR"}' | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')
BA=$(curl -s -X POST "$BASE_URL/api/v1/accounts" -H "Authorization: Bearer $BT" -H 'Content-Type: application/json' -d '{"accountType":"CUSTOMER","currency":"INR"}' | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')
curl -s -X POST "$BASE_URL/api/v1/accounts/$AA/vpas" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -d '{"handle":"demo-a@sim"}' | json
curl -s -X POST "$BASE_URL/api/v1/accounts/$BA/vpas" -H "Authorization: Bearer $BT" -H 'Content-Type: application/json' -d '{"handle":"demo-b@sim"}' | json

echo "== fund (idempotent) =="
curl -s -X POST "$BASE_URL/api/v1/payments/fund" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-fund-1' -d "{\"accountId\":\"$AA\",\"amountPaise\":100000}" | json

echo "== successful transfer =="
curl -s -X POST "$BASE_URL/api/v1/payments/transfer" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-tx-1' -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b@sim\",\"amountPaise\":1000}" | json

echo "== duplicate transfer (same idempotency key) =="
curl -s -X POST "$BASE_URL/api/v1/payments/transfer" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-tx-1' -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b@sim\",\"amountPaise\":1000}" | json

echo "== failed transfer (insufficient funds) =="
curl -s -X POST "$BASE_URL/api/v1/payments/transfer" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-tx-fail' -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b@sim\",\"amountPaise\":999999999}" | json

echo "== concurrent transfers (same source) =="
TMP=$(mktemp -d)
for i in 1 2; do
  curl -s -o "$TMP/r$i.json" -w "%{http_code}" -X POST "$BASE_URL/api/v1/payments/transfer" \
    -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H "Idempotency-Key: demo-conc-$i" \
    -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b@sim\",\"amountPaise\":80000}" > "$TMP/code$i.txt" &
done
wait
echo "result 1 code=$(cat $TMP/code1.txt) body=$(cat $TMP/r1.json)"
echo "result 2 code=$(cat $TMP/code2.txt) body=$(cat $TMP/r2.json)"

echo "== refund (receiver refunds sender; partial) ==""
# find a successful transfer to refund: use the first successful transfer id from demo-tx-1 by calling with same idempotency key
TXN=$(curl -s -X POST "$BASE_URL/api/v1/payments/transfer" -H "Authorization: Bearer $AT" -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-tx-1' -d "{\"fromAccountId\":\"$AA\",\"toVpa\":\"demo-b@sim\",\"amountPaise\":1000}" | python3 -c 'import sys,json; print(json.load(sys.stdin)["id"])')
curl -s -X POST "$BASE_URL/api/v1/payments/refund" -H "Authorization: Bearer $BT" -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-refund-1' -d "{\"originalTransactionId\":\"$TXN\",\"amountPaise\":500}" | json

echo "== balances after refund =="
curl -s "$BASE_URL/api/v1/accounts/$AA/balance" -H "Authorization: Bearer $AT" | json
curl -s "$BASE_URL/api/v1/accounts/$BA/balance" -H "Authorization: Bearer $BT" | json

echo "== reconciliation (requires ADMIN token; example) =="
echo "curl -s $BASE_URL/api/v1/admin/integrity/mismatches -H 'Authorization: Bearer <ADMIN_TOKEN>'"

echo "== demo complete =="
