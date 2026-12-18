# ADR 009: Hardening Decisions

- Status: Accepted (local)
- Date: 2026-12-19

## Roles
- Spec names: CUSTOMER, MERCHANT, ADMIN, SYSTEM.
- Implementation: `ROLE_USER` and `ROLE_ADMIN` application roles; CUSTOMER/MERCHANT are modeled as account types (`ledger.accounts.account_type`), not security roles. SYSTEM is represented by seeded system ledger accounts, not a login principal.
- Rationale: keeps auth simple and avoids privilege confusion; payment behavior is account-type driven. Admin endpoints require `ROLE_ADMIN` (tested).
- Deviation recorded; can be expanded to explicit CUSTOMER/MERCHANT roles if product requires role-based UI/API differences.

## Refund race hardening
- Concurrent refund cap is enforced by service pre-check under `FOR UPDATE` on original transaction row plus DB check constraint (`ck_tx_refunded_range`) and conditional atomic increment.
- A concurrent test was strengthened to ensure balance alone cannot mask an over-refund.

## CI gates
- JaCoCo report + minimum line coverage threshold for ledger/payment packages (enforced in verify).
- Trivy filesystem scan workflow present; configured as report/non-blocking due to prior CI registry/rate-limit flakiness (documented). Container image build/scan not made blocking in this pass.

## Kafka/chaos
- Kafka idempotent consumer/DLQ logic tested with mock KafkaTemplate + real Postgres (idempotency/dedupe). Real Testcontainers Kafka broker test: PLANNED (not implemented in this pass).
- DB mid-transaction kill test added (`FailureChaosIT`) proving no partial journal commit. Stop/restart Postgres during ongoing payment load: PLANNED.
