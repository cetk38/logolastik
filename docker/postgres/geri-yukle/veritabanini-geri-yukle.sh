#!/bin/bash
# Veritabanını bir yedekten geri yükler. Veritabanı kapsayıcısının İÇİNDE çalışır (yerel
# soket, süper kullanıcı); sunucuda bunu doğrudan değil, proje kökündeki
# docker/backup/geri-yukle.sh betiğiyle çağırın. Testler de bu betiği kullanır.
#
#   veritabanini-geri-yukle.sh <yedek dosyası> [hedef veritabanı]
#
# Yedek önce ayrı, geçici bir veritabanına kurulur. Ancak bu tam başarılı olursa hedef
# veritabanı (varsayılan POSTGRES_DB) silinir ve geçici olan onun adını alır. Yedek bozuksa ya
# da kurulum yarıda kalırsa hedef veritabanına dokunulmaz.
set -euo pipefail

dosya="${1:?Yedek dosyası verilmeli}"
db="${2:-$POSTGRES_DB}"
gecici="${db}_geri_yukleniyor"
: "${DB_OWNER_USER:?DB_OWNER_USER tanımlı olmalı}"
: "${DB_APP_USER:?DB_APP_USER tanımlı olmalı}"
superuser="${POSTGRES_USER:-postgres}"
# "... does not exist, skipping" gibi bilgi iletileri hata sanılmasın.
export PGOPTIONS="${PGOPTIONS:-} -c client_min_messages=warning"

# 1. Dosya okunabilir bir yedek mi?
if ! pg_restore --list "$dosya" >/dev/null 2>&1; then
	echo "Yedek dosyası okunamadı (bozuk ya da yedek değil): $dosya. Veritabanına dokunulmadı." >&2
	exit 1
fi

# 2. Geçici veritabanını kur (kullanıcılar kümede vardır: 01-roles.sh).
psql -v ON_ERROR_STOP=1 --quiet --username "$superuser" --dbname postgres \
	-v db="$gecici" -v owner="$DB_OWNER_USER" -v app="$DB_APP_USER" <<'SQL'
DROP DATABASE IF EXISTS :"db" WITH (FORCE);
CREATE DATABASE :"db" OWNER :"owner";
REVOKE ALL ON DATABASE :"db" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db" TO :"app";
SQL
psql -v ON_ERROR_STOP=1 --quiet --username "$superuser" --dbname "$gecici" \
	-v owner="$DB_OWNER_USER" -v app="$DB_APP_USER" <<'SQL'
ALTER SCHEMA public OWNER TO :"owner";
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO :"app";
SQL

# 3. Yedeği geçici veritabanına yükle; olmazsa geçiciyi sil, hedefe dokunma.
if ! pg_restore --exit-on-error --username "$DB_OWNER_USER" --dbname "$gecici" "$dosya"; then
	psql --quiet --username "$superuser" --dbname postgres \
		-c "DROP DATABASE IF EXISTS \"$gecici\" WITH (FORCE)" || true
	echo "Yedek yüklenemedi; veritabanına dokunulmadı: $db" >&2
	exit 1
fi

# 4. Yer değiştir: eski veritabanı silinir, geçici olan onun adını alır.
psql -v ON_ERROR_STOP=1 --quiet --username "$superuser" --dbname postgres \
	-v db="$db" -v gecici="$gecici" <<'SQL'
DROP DATABASE IF EXISTS :"db" WITH (FORCE);
ALTER DATABASE :"gecici" RENAME TO :"db";
SQL
echo "Geri yüklendi: $dosya -> $db"
