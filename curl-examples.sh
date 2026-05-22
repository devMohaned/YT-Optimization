#!/usr/bin/env bash
set -euo pipefail

curl -X POST "http://localhost:8080/api/v1/seed/run?orders=500000&force=true"
curl "http://localhost:8080/api/v1/seed/counts"
curl "http://localhost:8080/api/v1/dashboard/bad"
curl "http://localhost:8080/api/v1/dashboard/bad?from=2026-01-01T00:00:00Z&to=2026-05-22T00:00:00Z"
curl "http://localhost:8080/api/v1/dashboard/bad/sql-samples"
