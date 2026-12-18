# Diagrams (SIMULATED)

## Transfer flow
```mermaid
sequenceDiagram
  participant C as Client
  participant API as Payment API
  participant DB as Postgres
  participant O as Outbox
  C->>API: POST /payments/transfer (Idempotency-Key)
  API->>DB: BEGIN
  API->>DB: INSERT idempotency_records ON CONFLICT DO NOTHING
  API->>DB: lock from/to account_balances FOR UPDATE (asc id)
  API->>DB: insert journal+lines+update balances (balanced/immutable triggers)
  API->>DB: insert transaction/status/audit/notification/outbox
  API->>DB: COMMIT
  API-->>C: 201 SUCCESS/FAILED
  O->>DB: poll unpublished outbox
  O-->>O: publish (simulated) or Kafka+DLQ when enabled
```

## Components
```mermaid
flowchart LR
  Client --> API[Spring Boot API]
  API --> PG[(PostgreSQL)]
  API --> Prom[Prometheus metrics]
  Prom --> Graf[Grafana]
  API -. optional .-> Kafka[(Kafka)]
  Kafka -.-> Consumer[Idempotent consumer/DLQ]
  API --> Admin[Admin dashboard/static]
```
