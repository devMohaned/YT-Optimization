# Bad Dashboard Demo - Orders Only

This project is intentionally designed to be badly optimized so you can demonstrate slow dashboards, bad SQL patterns, and poor backend aggregation logic.

The dataset now includes only:

1. `dashboard_order`

Default seed size:

- `500,000` orders

## Why this project is intentionally bad

The dashboard API deliberately does the following:

- Runs separate SQL for almost every JSON response field.
- Sorts whole tables before filtering using `MATERIALIZED` CTEs.
- Uses `LOWER(CAST(column AS TEXT))` around filter columns.
- Loops over known status values and runs one query per value instead of using `GROUP BY`.
- Pulls many rows into Java and sums/aggregates in memory.

## Requirements

- Java 21
- Maven
- Docker

## Run Postgres

```bash
docker compose up -d
```

## Run the app

```bash
mvn spring-boot:run
```

## Seed the database (macOS/Linux)

Default full seed:

```bash
curl -X POST "http://localhost:8080/api/v1/seed/run?force=true"
```

Custom seed:

```bash
curl -X POST "http://localhost:8080/api/v1/seed/run?orders=300000&force=true"
```

Check table counts:

```bash
curl "http://localhost:8080/api/v1/seed/counts"
```

Clear all seeded data:

```bash
curl -X DELETE "http://localhost:8080/api/v1/seed/all"
```

## Seed the database (Windows PowerShell)

Default full seed:

```powershell
curl -Method POST "http://localhost:8080/api/v1/seed/run?force=true"
```

Custom seed:

```powershell
curl -Method POST "http://localhost:8080/api/v1/seed/run?orders=300000&force=true"
```

Check table counts:

```powershell
curl -Method GET "http://localhost:8080/api/v1/seed/counts"
```

Clear all seeded data:

```powershell
curl -Method DELETE "http://localhost:8080/api/v1/seed/all"
```

## Call the bad dashboard API (macOS/Linux)

Default period is the last 30 days:

```bash
curl "http://localhost:8080/api/v1/dashboard/bad"
```

Custom period:

```bash
curl "http://localhost:8080/api/v1/dashboard/bad?from=2026-01-01T00:00:00Z&to=2026-05-22T00:00:00Z"
```

See sample intentionally bad SQL patterns:

```bash
curl "http://localhost:8080/api/v1/dashboard/bad/sql-samples"
```

Run EXPLAIN ANALYZE for dashboard queries:

```bash
curl "http://localhost:8080/api/v1/dashboard/bad/explain-analyze"
```

Run EXPLAIN ANALYZE for a custom period:

```bash
curl "http://localhost:8080/api/v1/dashboard/bad/explain-analyze?from=2026-01-01T00:00:00Z&to=2026-05-22T00:00:00Z"
```

## Call the bad dashboard API (Windows PowerShell)

Default period is the last 30 days:

```powershell
curl -Method GET "http://localhost:8080/api/v1/dashboard/bad"
```

Custom period:

```powershell
curl -Method GET "http://localhost:8080/api/v1/dashboard/bad?from=2026-01-01T00:00:00Z&to=2026-05-22T00:00:00Z"
```

See sample intentionally bad SQL patterns:

```powershell
curl -Method GET "http://localhost:8080/api/v1/dashboard/bad/sql-samples"
```

Run EXPLAIN ANALYZE for dashboard queries:

```powershell
curl -Method GET "http://localhost:8080/api/v1/dashboard/bad/explain-analyze"
```

Run EXPLAIN ANALYZE for a custom period:

```powershell
curl -Method GET "http://localhost:8080/api/v1/dashboard/bad/explain-analyze?from=2026-01-01T00:00:00Z&to=2026-05-22T00:00:00Z"
```

## Main package structure

```text
src/main/java/com/example/baddashboard
|- BadDashboardApplication.java
|- controller
|  |- DashboardController.java
|  |- SeedController.java
|- domain
|  |- DashboardOrder.java
|  |- OrderStatus.java
|- dto
|  |- DashboardResponse.java
|  |- SeedResponse.java
|  |- TableCountResponse.java
|- service
   |- BadDashboardService.java
   |- BadSqlMeter.java
   |- DataSeederService.java
```
