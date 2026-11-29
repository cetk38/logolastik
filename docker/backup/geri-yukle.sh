#!/bin/bash
# Sunucuda yedekten geri yükleme. Proje kökünden çalıştırın:
#
#   ./docker/backup/geri-yukle.sh yedekler/shop-2026-11-29-0300.dump
#
# Adımlar: uygulama ve yedek servisi durur; şu anki veritabanının yedeği
# yedekler/geri-yukleme-oncesi-*.dump olarak alınır (yanlış dosya seçildiyse dönülebilsin);
# veritabanı silinip seçilen yedekten kurulur; uygulama yeniden açılır.
set -euo pipefail

dosya="${1:?Kullanım: ./docker/backup/geri-yukle.sh yedekler/<dosya>.dump}"
[ -f "$dosya" ] || { echo "Dosya bulunamadı: $dosya" >&2; exit 1; }
[ -f .env ] || { echo "Proje kökünden çalıştırın (.env bulunamadı)." >&2; exit 1; }

compose=(docker compose -f compose.yaml -f compose.prod.yaml)

echo "DİKKAT: veritabanı silinip '$dosya' yedeğinden kurulacak."
echo "Bu yedekten sonra girilen bütün kayıtlar kaybolur."
read -r -p "Devam etmek için EVET yazın: " onay
[ "$onay" = "EVET" ] || { echo "Vazgeçildi."; exit 1; }

"${compose[@]}" stop app backup

once="yedekler/geri-yukleme-oncesi-$(date +%Y-%m-%d-%H%M).dump"
mkdir -p yedekler
# Kullanıcı ve veritabanı adı kapsayıcının kendi ortamından okunur (.env kabuğa yüklenmez).
"${compose[@]}" exec -T db sh -c 'pg_dump --username "$DB_OWNER_USER" --dbname "$POSTGRES_DB" --format=custom' > "$once"
[ -s "$once" ] || { echo "Şu anki durumun yedeği alınamadı; geri yükleme yapılmadı." >&2; exit 1; }
echo "Şu anki durumun yedeği alındı: $once"

"${compose[@]}" cp "$dosya" db:/tmp/geri-yukle.dump
"${compose[@]}" exec -T db /geri-yukle/veritabanini-geri-yukle.sh /tmp/geri-yukle.dump
"${compose[@]}" exec -T db rm -f /tmp/geri-yukle.dump

"${compose[@]}" up -d app backup
echo "Tamam. Uygulama açılıyor; birkaç dakika içinde siteye girip kayıtları denetleyin."
