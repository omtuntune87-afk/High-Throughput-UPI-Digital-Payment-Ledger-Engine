# Payment & Ledger Engine: Architecture and Implementation Plan

Status of everything below: **PLANNED**. The existing repository has not been assessed yet (see Phase 1). All payment rails are **SIMULATED**.

## 1. Architecture
A modular monolith with one PostgreSQL database. A payment must be atomic, and one local ACID transaction gives that without sagas. Modules talk through Java interfaces (enforced with ArchUnit or Spring Modulith) and through outbox events.

```mermaid
flowchart LR
  C[Client] --> API[REST /api/v1 + Security + Rate limit]
  API --> PAY[Payment]
  PAY --> FR[Fraud rules]
  PAY --> ACC[Account / VPA]
  PAY --> LED[Ledger]
  PAY --> SIM[Simulated network]
  LED --> DB[(PostgreSQL)]
  PAY --> DB
  DB --> OUT[Outbox publisher]
  OUT --> K[[Kafka]]
  K --> N[Notification]
  K --> R[Reporting]
  K --> A[Audit delivery]
```

| Module | Responsibility | Called by / talks to |
|---|---|---|
| auth, user | Register, login, JWT, refresh rotation, roles, lockout | API |
| account, vpa | Account status, VPA to account mapping | payment |
| payment | Validation, state machine, idempotency, orchestration | account, fraud, ledger |
| ledger | The only writer of journals, entries and balances | payment, refund |
| refund | Refunds and reversals | ledger |
| fraud | Rules, score, ALLOW / REVIEW / BLOCK, reasons | payment |
| reconciliation | Integrity checks, daily simulated settlement | reads ledger |
| audit | Append-only record of security and money actions | all |
| notification, reporting, admin | Async consumers and admin dashboard | events |

## 2. Database design
UUID keys, BIGINT paise, TIMESTAMPTZ, NOT NULL unless marked `?`. Full DDL is written as Flyway migrations, phase by phase.

| Table | Main columns | Constraints and indexes |
|---|---|---|
| users | id, email, password_hash, status, failed_logins, locked_until? | unique lower(email) |
| roles, user_roles | role name; user_id, role_id | composite PK, FKs |
| refresh_tokens | id, user_id, token_hash, family_id, expires_at, revoked_at? | unique token_hash |
| accounts | id, user_id?, type, status, currency | FK users, index user_id |
| vpas | id, account_id, address, active | unique lower(address) |
| ledger_accounts | id, account_id?, code, normal_side | unique code, unique account_id |
| account_balances | ledger_account_id, balance, allow_negative, version | PK/FK, CHECK (allow_negative OR balance >= 0) |
| transactions | id, type, status, from_account, to_account, amount, currency, reference_id?, idempotency_record_id?, refunded_amount, failure_code?, metadata?, created_at, updated_at | CHECK amount > 0, CHECK refunded_amount BETWEEN 0 AND amount, index (from_account, created_at), (to_account, created_at) |
| transaction_status_history | id, transaction_id, from_status?, to_status, at | index transaction_id |
| ledger_transactions | id, transaction_id, purpose, entry_count, posted_at | unique (transaction_id, purpose) |
| ledger_entries | id, journal_id, ledger_account_id, direction, amount | CHECK amount > 0, index journal_id, (ledger_account_id, id) |
| idempotency_records | id, user_id, idem_key, request_hash, http_status?, response?, created_at | unique (user_id, idem_key) |
| payment_requests | id, payer, payee, amount, status, expires_at | index (payer, status) |
| refunds | id, original_txn_id, refund_txn_id, amount | unique refund_txn_id |
| fraud_alerts | id, transaction_id, score, category, reasons, review_status | index review_status |
| notifications | id, user_id, event_id, status | unique (user_id, event_id) |
| audit_logs | id, actor?, action, target, correlation_id, at | append-only |
| outbox_events | id, aggregate_id, type, payload, created_at, published_at? | partial index where published_at is null |
| processed_events | consumer, event_id | composite PK |
| settlement_batches, reconciliation_records | date, totals, status, mismatch details | unique (business_date, type) |

```mermaid
erDiagram
  users ||--o{ accounts : owns
  accounts ||--o{ vpas : has
  accounts ||--|| ledger_accounts : maps
  ledger_accounts ||--|| account_balances : projects
  transactions ||--o{ ledger_transactions : posts
  ledger_transactions ||--|{ ledger_entries : contains
  ledger_accounts ||--o{ ledger_entries : receives
  idempotency_records ||--o| transactions : guards
  transactions ||--o{ refunds : refunded_by
```

Normalization: tables are in 3NF. `account_balances` and `refunded_amount` are deliberate derived values, updated in the same transaction and verified by reconciliation.

## 3. Ledger guarantees
| Invariant | Enforced by |
|---|---|
| Debits equal credits | Ledger service, plus a deferred constraint trigger at commit that also checks entry_count (at least 2) |
| Entries immutable | No UPDATE/DELETE grant for the app role, plus a blocking trigger |
| No overdraft | Row lock plus CHECK constraint |
| No duplicate posting | Unique (user_id, idem_key) and (transaction_id, purpose) |
| Money not created | Funding is a journal against a SYSTEM account (DEBIT system cash, CREDIT user) |
| Balance matches ledger | Scheduled check: projection equals sum of entries |

Customer wallets are credit-normal: balance = credits - debits. Rahul paying Priya is DEBIT Rahul, CREDIT Priya.

## 4. Payment workflow
```mermaid
sequenceDiagram
  participant C as Client
  participant P as Payment service
  participant D as PostgreSQL
  C->>P: POST /payments/transfer + Idempotency-Key
  P->>D: BEGIN, insert idempotency record (ON CONFLICT DO NOTHING)
  alt key already used
    P->>D: read stored hash and response
    P-->>C: original response, or 409 if payload differs
  else new key
    P->>D: lock both balance rows in id order
    P->>P: validate status, funds, limits, fraud rules
    P->>D: transaction, journal, entries, balances, outbox
    P->>D: save response, COMMIT
    P-->>C: SUCCESS or FAILED
  end
```

- A business failure (for example insufficient funds) **commits** a FAILED transaction and its idempotency response, with no journal.
- An infrastructure error rolls everything back, so retrying the same key is safe.
- A concurrent duplicate waits on the unique index, then reads the first result. Set a lock timeout.

```mermaid
stateDiagram-v2
  [*] --> INITIATED
  INITIATED --> VALIDATING
  VALIDATING --> PROCESSING
  VALIDATING --> FAILED
  PROCESSING --> SUCCESS
  PROCESSING --> FAILED
  PROCESSING --> PENDING
  PENDING --> SUCCESS
  PENDING --> FAILED
  PENDING --> EXPIRED
  SUCCESS --> REFUNDED
  SUCCESS --> REVERSED
```

**Uncertain outcomes** apply only to the simulated external network. Move funds to a SUSPENSE ledger account and commit, call the simulator outside any database transaction, then settle or release with a second journal. On timeout stay PENDING while a recovery worker queries by reference. EXPIRED is allowed only once the network confirms it did not execute.

**Refund:** a new, merchant-initiated payment back to the customer; may be partial; needs merchant funds. **Reversal:** an admin correction that mirrors a whole posting, once, and not after any refund. Both lock the original transaction row first.

## 5. Concurrency choice
| Option | Verdict |
|---|---|
| Pessimistic row lock, READ COMMITTED | **Chosen**: simple, predictable on busy accounts |
| Optimistic version check | Many retries under contention |
| Atomic conditional UPDATE | Fast, worth benchmarking later against the chosen design |
| SERIALIZABLE | Correct, but needs retry on serialization failures |

Acceptance test: balance ₹1,000, parallel payments of ₹800 and ₹700. Exactly one succeeds and the ledger reconciles.

## 6. Security and threat model
| Threat | Control |
|---|---|
| Credential guessing | Argon2/BCrypt, lockout, rate limit |
| Token theft or replay | Short JWT, rotating refresh tokens with reuse detection |
| Duplicate or replayed payment | Idempotency key plus request hash |
| Privilege escalation, other users' data | Role checks and ownership checks on every resource |
| Transaction manipulation | Server-side validation, immutable ledger, audit log |
| Data or secret exposure | No secrets in git or logs, environment/secret files, safe errors, TLS at proxy |
| Vulnerable dependencies or images | CI dependency and container scans |

## 7. Deployment
```mermaid
flowchart LR
  U[Client] --> RP[TLS reverse proxy] --> APP[App container]
  APP --> PG[(PostgreSQL)]
  APP --> RD[(Redis)]
  APP --> KF[[Kafka]]
  PR[Prometheus] --> APP
  GF[Grafana] --> PR
```

## 8. Roadmap (each phase ends with green tests, a commit and a push)
| Phase | Build | Done when |
|---|---|---|
| 1 Analysis | Inspect repo, ADRs 001-004 | Stack and gaps written down |
| 2 Foundation | Project, Docker Compose Postgres, Flyway, errors, logging, CI, secret handling | App starts, CI passes |
| 3 Users and accounts | Auth, roles, accounts, VPA, API versioning, OpenAPI | Access-control tests pass |
| 4 + 5 Payment and ledger (built together) | Ledger first, then transfer, idempotency, locking, refunds, reversals | Concurrency and property tests pass |
| 6 Advanced | Pending recovery, outbox, Kafka, fraud, settlement, integrity job, admin dashboard, metrics | Retry, dead-letter and recovery tests pass |
| 7 Testing and performance | Failure and chaos tests (Toxiproxy), k6, partitioning study | Measured report with hardware and config |
| 8 Polish | Backup and restore drill, scans, docs, diagrams, README, demo script | Fresh clone runs the whole demo |

Demo scenario: success, insufficient funds, two concurrent payments, duplicate request, refund, reconciliation.

API compatibility: additive changes stay in v1, breaking changes go to v2. Partitioning note: PostgreSQL unique constraints on a partitioned table must include the partition key, so decide this before partitioning ledger or transaction tables.

## 9. Hardest problems
1. Atomic idempotency under concurrent retries.
2. Deadlock-free locking and hot accounts (merchant, system) that limit throughput.
3. Unknown outcomes after timeouts.
4. Outbox ordering and duplicate delivery (start with one publisher).
5. Proving correctness: property tests and reconciliation, not only examples.

## 10. Decisions to confirm (defaults in brackets)
1. Stack (Java 25, Spring Boot 4.1.x, unless the repo already differs).
2. Fraud action (block hard limit breaches, flag everything else for review).
3. Currency (INR only).
4. Refunds (partial allowed, up to the original amount).
