#!/bin/bash
# Sunucuda yedekten geri yükleme. Proje kökünden çalıştırın:
#
#   ./docker/backup/geri-yukle.sh yedekler/shop-2026-11-29-030000.dump
#
# Adımlar: şu anki veritabanının yedeği yedekler/geri-yukleme-oncesi-*.dump olarak alınır
# (yanlış dosya seçildiyse dönülebilsin); uygulama ve yedek servisi durur; seçilen yedek önce
# geçici bir veritabanına kurulur, tam başarılıysa asıl veritabanının yerini alır; uygulama
# yeniden açılır. Yedek bozuksa veritabanına dokunulmaz ve uygulama eski veriyle açılır.
set -euo pipefail
umask 077

dosya="${1:?Kullanım: ./docker/backup/geri-yukle.sh yedekler/<dosya>.dump}"
[ -f .env ] || { echo "Proje kökünden çalıştırın (.env bulunamadı)." >&2; exit 1; }
[ -f "$dosya" ] || { echo "Dosya bulunamadı: $dosya" >&2; exit 1; }
mkdir -p yedekler
[ -w yedekler ] || { echo "yedekler/ klasörüne yazılamıyor; komutu sudo ile çalıştırın." >&2; exit 1; }

compose=(docker compose -f compose.yaml -f compose.prod.yaml)

echo "DİKKAT: veritabanı '$dosya' yedeğindeki hâline dönecek."
echo "Bu yedekten sonra girilen bütün kayıtlar kaybolur."
read -r -p "Devam etmek için EVET yazın: " onay
[ "$onay" = "EVET" ] || { echo "Vazgeçildi."; exit 1; }

# Kullanıcı ve veritabanı adı kapsayıcının kendi ortamından okunur (.env kabuğa yüklenmez).
once="yedekler/geri-yukleme-oncesi-$(date +%Y-%m-%d-%H%M%S).dump"
if ! "${compose[@]}" exec -T db sh -c 'pg_dump --username "$DB_OWNER_USER" --dbname "$POSTGRES_DB" --format=custom' > "$once" \
	|| [ ! -s "$once" ]; then
	rm -f "$once"
	echo "Şu anki durumun yedeği alınamadı; geri yükleme yapılmadı, veritabanına dokunulmadı." >&2
	exit 1
fi
echo "Şu anki durumun yedeği alındı: $once"

"${compose[@]}" stop app backup
# Ne olursa olsun uygulama ve yedek servisi yeniden açılır.
trap '"${compose[@]}" up -d app backup' EXIT

"${compose[@]}" cp "$dosya" db:/tmp/geri-yukle.dump
if "${compose[@]}" exec -T db /geri-yukle/veritabanini-geri-yukle.sh /tmp/geri-yukle.dump; then
	echo "Tamam. Uygulama açılıyor; birkaç dakika içinde siteye girip kayıtları denetleyin."
else
	echo "GERİ YÜKLEME YAPILAMADI; veritabanı değişmedi, uygulama eski veriyle açılıyor." >&2
	"${compose[@]}" exec -T db rm -f /tmp/geri-yukle.dump || true
	exit 1
fi
"${compose[@]}" exec -T db rm -f /tmp/geri-yukle.dump
