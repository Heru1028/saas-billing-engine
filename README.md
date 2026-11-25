# Multi-Tenant SaaS Billing & Usage Metering Engine

A production-grade B2B SaaS billing, RBAC, usage metering, and idempotent Stripe webhook engine built with **Java 21 + Spring Boot 3**, **PostgreSQL 16 (Row-Level Security)**, and **Angular + TypeScript + Tailwind CSS**.

## Architecture

```mermaid
flowchart LR
    UI["Angular Dashboard (:4200)"] -->|JWT + X-Tenant-Id| API["Spring Boot 3 API (:8080)"]
    Stripe["Stripe Checkout / Webhooks"] -->|Signed Webhook| API
    API -->|SET LOCAL app.current_tenant_id| PG[("PostgreSQL 16 + RLS")]
    API -->|Idempotent Webhook Log| PG
    Worker["Retry & Grace-Period Scheduler"] -->|Exponential Backoff / DLQ| PG
```

## Key Engineering Highlights
- **Database-Enforced Multi-Tenancy:** PostgreSQL Row-Level Security (`V2__enable_rls.sql`) isolates `memberships`, `subscriptions`, and `usage_events` per organization (`app.current_tenant_id`).
- **Role-Based Access Control (RBAC):** `OWNER`, `ADMIN`, `MEMBER`, and `BILLING_VIEWER` roles enforced on team and billing endpoints.
- **Metered Usage Tracking:** Idempotent event ingestion (`event_id` deduplication) with per-plan monthly quota enforcement.
- **Idempotent Webhook State Machine:** Handles `invoice.paid`, `customer.subscription.updated`, and `invoice.payment_failed` with signature verification, deduplication, exponential-backoff retries, a **Dead-Letter Queue (DLQ)**, manual replay, and **automatic grace-period downgrades** to `FREE`.
- **Built-in Dev Simulator + Real Stripe CLI Support:** Works out-of-the-box without Stripe keys for local demos, or with real Stripe Test Mode keys via `.env`.

## Quick Start (Docker Compose)

```bash
cp .env.example .env
docker compose up --build
```

- **Angular Dashboard:** http://localhost:4200
- **Swagger / OpenAPI:** http://localhost:8080/swagger-ui.html

## Testing Stripe Webhooks Locally (Optional)

```bash
stripe listen --forward-to localhost:8080/api/webhooks/stripe
stripe trigger invoice.payment_failed
```

## Running Tests

```bash
# Backend (Spring Boot + Testcontainers PostgreSQL)
cd backend && mvn test

# Frontend
cd frontend && npm ci && npm run build
```
