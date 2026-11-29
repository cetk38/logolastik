#!/bin/bash
# Veritabanını bir yedekten geri yükler. Veritabanı kapsayıcısının İÇİNDE çalışır (yerel
# soket, süper kullanıcı); sunucuda bunu doğrudan değil, proje kökündeki
# docker/backup/geri-yukle.sh betiğiyle çağırın. Testler de bu betiği kullanır.
#
#   veritabanini-geri-yukle.sh <yedek dosyası> [hedef veritabanı]
#
# Hedef veritabanı (varsayılan POSTGRES_DB) SİLİNİR ve yedekten yeniden kurulur. Kullanıcılar
# (şema sahibi ve uygulama kullanıcısı) kümede zaten vardır (01-roles.sh); tablolar, satır düzeyi
# güvenlik kuralları ve yetkiler yedekten gelir.
set -euo pipefail

dosya="${1:?Yedek dosyası verilmeli}"
db="${2:-$POSTGRES_DB}"
: "${DB_OWNER_USER:?DB_OWNER_USER tanımlı olmalı}"
: "${DB_APP_USER:?DB_APP_USER tanımlı olmalı}"
superuser="${POSTGRES_USER:-postgres}"

psql -v ON_ERROR_STOP=1 --username "$superuser" --dbname postgres \
	-v db="$db" -v owner="$DB_OWNER_USER" -v app="$DB_APP_USER" <<'SQL'
SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = :'db' AND pid <> pg_backend_pid();
DROP DATABASE IF EXISTS :"db";
CREATE DATABASE :"db" OWNER :"owner";
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db" TO :"app";
SQL

psql -v ON_ERROR_STOP=1 --username "$superuser" --dbname "$db" \
	-v owner="$DB_OWNER_USER" -v app="$DB_APP_USER" <<'SQL'
ALTER SCHEMA public OWNER TO :"owner";
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO :"app";
SQL

pg_restore --exit-on-error --username "$DB_OWNER_USER" --dbname "$db" "$dosya"
echo "Geri yüklendi: $dosya -> $db"
