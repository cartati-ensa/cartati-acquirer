
#!/bin/bash
set -e

echo "Initializing CARTATI databases..."

psql -v ON_ERROR_STOP=1 \
    --username "$POSTGRES_USER" \
    --dbname "$POSTGRES_DB" \
    --set=cartati_password="$DB_PASSWORD_CARTATI" \
    --set=cardflow_password="$DB_PASSWORD_CARDFLOW" <<'SQL'

-- Create merchant user
SELECT format(
    'CREATE ROLE cartati LOGIN PASSWORD %L',
    :'cartati_password'
)
\gexec

-- Create merchant database
CREATE DATABASE cartati_merchant OWNER cartati;

-- Create user-service user
SELECT format(
    'CREATE ROLE cardflow LOGIN PASSWORD %L',
    :'cardflow_password'
)
\gexec

-- Create user-service database
CREATE DATABASE bankati_users OWNER cardflow;

SQL

echo "PostgreSQL initialization completed."
