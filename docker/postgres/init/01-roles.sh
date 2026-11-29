#!/bin/bash
# İki veritabanı kullanıcısını açar. PostgreSQL kapsayıcısı bu betiği yalnızca
# veri klasörü ilk kez kurulurken çalıştırır.
#
#   sahip (DB_OWNER_USER)  : şemanın ve tabloların sahibi; yalnızca Flyway göçleri kullanır.
#   uygulama (DB_APP_USER) : kısıtlı kullanıcı; tablo sahibi değildir, RLS'yi atlayamaz.
#
# Testler de (Testcontainers) aynı betiği kullanır.
set -euo pipefail

: "${DB_OWNER_USER:?DB_OWNER_USER tanımlı olmalı}"
: "${DB_OWNER_PASSWORD:?DB_OWNER_PASSWORD tanımlı olmalı}"
: "${DB_APP_USER:?DB_APP_USER tanımlı olmalı}"
: "${DB_APP_PASSWORD:?DB_APP_PASSWORD tanımlı olmalı}"

psql -v ON_ERROR_STOP=1 \
     --username "${POSTGRES_USER:-postgres}" \
     --dbname "$POSTGRES_DB" \
     -v db="$POSTGRES_DB" \
     -v owner="$DB_OWNER_USER" -v owner_password="$DB_OWNER_PASSWORD" \
     -v app="$DB_APP_USER" -v app_password="$DB_APP_PASSWORD" <<'SQL'
CREATE ROLE :"owner" LOGIN PASSWORD :'owner_password'
    NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;
CREATE ROLE :"app" LOGIN PASSWORD :'app_password'
    NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS;

ALTER DATABASE :"db" OWNER TO :"owner";
ALTER SCHEMA public OWNER TO :"owner";

-- Varsayılan herkese açık yetkileri kaldır; uygulama kullanıcısına yalnızca gerekeni ver.
-- Tablo yetkileri Flyway göçlerinde tek tek verilir.
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db" TO :"app";
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO :"app";
SQL
