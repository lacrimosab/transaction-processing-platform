#!/usr/bin/env bash
set -euo pipefail

psql \
    --username "$POSTGRES_USER" \
    --dbname "$POSTGRES_DB" \
    --set=ON_ERROR_STOP=1 \
    --set=banking_password="$BANKING_DB_PASSWORD" \
    --set=ai_password="$AI_DB_PASSWORD" <<'SQL'

CREATE ROLE banking_app LOGIN
    PASSWORD :'banking_password';

CREATE ROLE ai_app LOGIN
    PASSWORD :'ai_password';

REVOKE ALL ON DATABASE transaction_platform FROM PUBLIC;

GRANT CONNECT ON DATABASE transaction_platform
    TO banking_app, ai_app;

REVOKE ALL ON SCHEMA public FROM PUBLIC;

CREATE SCHEMA banking AUTHORIZATION banking_app;
CREATE SCHEMA ai AUTHORIZATION ai_app;

ALTER ROLE banking_app SET search_path TO banking;
ALTER ROLE ai_app SET search_path TO ai;

CREATE EXTENSION IF NOT EXISTS vector WITH SCHEMA ai;

SQL