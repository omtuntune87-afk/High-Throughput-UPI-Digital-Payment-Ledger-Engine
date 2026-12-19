# Demo Output (SIMULATED)

Fresh-clone demo run (local, SIMULATED; no real NPCI/UPI/bank integration).

- Date: 2026-12-19
- Source: fresh clone of `main` (commit including demo script fix) into approved temp dir (`/private/var/folders/g6/yy5r08vs6vd5x99vp91svm2c0000gn/T/opencode/upi-demo-clone2`); same flow as requested `/tmp` clone.
- Commands:
  - `cp .env.example .env`
  - `docker compose -f docker-compose.full.yml up -d --build`
  - `bash scripts/demo.sh`

```text
== health ==
{
    "groups": [
        "liveness",
        "readiness"
    ],
    "status": "UP"
}
== register users ==
{
    "accessToken": "eyJhbGciOiJIUzI1NiJ9.eyJqdGkiOiJlYmM0MDU5YS1kN2QzLTRlNGEtYTAwOS1hZWRiMDkwZGUyYTQiLCJpc3MiOiJ1cGktbGVkZ2VyLWVuZ2luZSIsImF1ZCI6WyJ1cGktbGVkZ2VyLWFwaSJdLCJzdWIiOiIzN2NjN2NmOS1jMmIxLTQ5YmItYWYyNi1lMzVhOGNhOWQ2OWIiLCJpYXQiOjE3OTc2ODY2MDksImV4cCI6MTc5NzY4NzUwOSwiZW1haWwiOiJkZW1vLWEtMTc5NzY4NjYwOUBleGFtcGxlLmNvbSIsInJvbGVzIjpbIlJPTEVfVVNFUiJdfQ.aVHoWLf2ckdEDsXT5Kpuz9lKwGvk_znBI0O5cpBDC8w",
    "tokenType": "Bearer",
    "accessTokenExpiresAt": "2026-12-19T13:38:29.330244837Z",
    "refreshToken": "NSKxniVsZPmX3MBPRnMn7VX8HJjEM6qaOy-aC0hXOJqYCwGuny501ZH9QGsEOIDbv3XFeQ_4MBDcGgQWQSs_Og",
    "refreshTokenExpiresAt": "2026-12-26T13:23:29.330244837Z",
    "user": {
        "id": "37cc7cf9-c2b1-49bb-af26-e35a8ca9d69b",
        "email": "demo-a-1797686609@example.com",
        "status": "ACTIVE",
        "roles": [
            "ROLE_USER"
        ]
    }
}
== create accounts/vpas ==
{
    "id": "99bafef3-80d4-4f0c-82e3-460523f9b11a",
    "accountId": "a199b544-c987-4fc2-8e3c-69e8fb518525",
    "handle": "demo-a-1797686609@sim",
    "status": "ACTIVE",
    "createdAt": "2026-12-19T13:23:29.605520170Z"
}
{
    "id": "92e7babb-20c2-425d-a6ee-16a4767b4162",
    "accountId": "ff9deff2-1750-467a-9c52-a7793dcd6b64",
    "handle": "demo-b-1797686609@sim",
    "status": "ACTIVE",
    "createdAt": "2026-12-19T13:23:29.627576128Z"
}
== fund (idempotent) ==
{
    "id": "5c3eef8b-f16b-4ae7-b750-7362f99e2312",
    "type": "FUNDING",
    "status": "SUCCESS",
    "fromLedgerAccount": "00000000-0000-0000-0000-000000000001",
    "toLedgerAccount": "0e511495-831d-4f47-955a-fe3ab0b5d292",
    "amountPaise": 100000,
    "currency": "INR",
    "refundedAmountPaise": 0,
    "createdAt": "2026-12-19T13:23:29.658207Z"
}
== successful transfer ==
{
    "id": "a6cc963f-a3d6-42d7-a337-ed2cbcd83fec",
    "type": "TRANSFER",
    "status": "SUCCESS",
    "fromLedgerAccount": "0e511495-831d-4f47-955a-fe3ab0b5d292",
    "toLedgerAccount": "79f4d054-c8d4-4827-9f5b-57c4a16ad83e",
    "amountPaise": 1000,
    "currency": "INR",
    "refundedAmountPaise": 0,
    "createdAt": "2026-12-19T13:23:29.692497Z"
}
== failed transfer (insufficient funds) ==
{
    "timestamp": "2026-12-19T13:23:29.749717129Z",
    "status": 403,
    "error": "Forbidden",
    "code": "ACCESS_DENIED",
    "message": "Transaction blocked by fraud rules: AMOUNT_EXCEEDS_HARD_LIMIT",
    "path": "/api/v1/payments/transfer",
    "correlationId": "9728725f-02d0-46ad-938f-2a0179d1b0ea",
    "errors": []
}
== concurrent transfers (same source) ==
result 1 code=201 body={"id":"e36aebc2-66c6-4dd1-bba2-7bc5ad7376bc","type":"TRANSFER","status":"FAILED","fromLedgerAccount":"0e511495-831d-4f47-955a-fe3ab0b5d292","toLedgerAccount":"79f4d054-c8d4-4827-9f5b-57c4a16ad83e","amountPaise":80000,"currency":"INR","refundedAmountPaise":0,"failureCode":"INSUFFICIENT_FUNDS","failureReason":"Insufficient funds","createdAt":"2026-12-19T13:23:29.787858Z"}
result 2 code=201 body={"id":"4cd4893f-4d58-439e-907d-82035feabd06","type":"TRANSFER","status":"SUCCESS","fromLedgerAccount":"0e511495-831d-4f47-955a-fe3ab0b5d292","toLedgerAccount":"79f4d054-c8d4-4827-9f5b-57c4a16ad83e","amountPaise":80000,"currency":"INR","refundedAmountPaise":0,"createdAt":"2026-12-19T13:23:29.781415Z"}
== duplicate transfer (same idempotency key) ==
{
    "id": "a6cc963f-a3d6-42d7-a337-ed2cbcd83fec",
    "type": "TRANSFER",
    "status": "SUCCESS",
    "fromLedgerAccount": "0e511495-831d-4f47-955a-fe3ab0b5d292",
    "toLedgerAccount": "79f4d054-c8d4-4827-9f5b-57c4a16ad83e",
    "amountPaise": 1000,
    "currency": "INR",
    "refundedAmountPaise": 0,
    "createdAt": "2026-12-19T13:23:29.692497Z"
}
== refund (receiver refunds sender; partial) ==
{
    "id": "328f15bd-4e6c-4c71-a46f-7fa6dace1342",
    "type": "REFUND",
    "status": "SUCCESS",
    "fromLedgerAccount": "79f4d054-c8d4-4827-9f5b-57c4a16ad83e",
    "toLedgerAccount": "0e511495-831d-4f47-955a-fe3ab0b5d292",
    "amountPaise": 500,
    "currency": "INR",
    "refundedAmountPaise": 0,
    "createdAt": "2026-12-19T13:23:29.834928Z"
}
== balances after refund ==
{
    "accountId": "a199b544-c987-4fc2-8e3c-69e8fb518525",
    "balancePaise": 19500,
    "currency": "INR"
}
{
    "accountId": "ff9deff2-1750-467a-9c52-a7793dcd6b64",
    "balancePaise": 80500,
    "currency": "INR"
}
== reconciliation (admin) ==
{
    "items": [],
    "count": 0,
    "ok": true
}
== demo complete ==
```
