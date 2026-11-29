#!/bin/bash
# Veritabanı yedeği (pg_dump, sıkıştırılmış "custom" biçim). compose.prod.yaml'daki
# "backup" servisinde çalışır.
#
#   yedek.sh          : her gece YEDEK_SAATI'nde (varsayılan 03:00, İstanbul) yedek alır
#   yedek.sh simdi    : hemen bir yedek alır ve çıkar (başarısızsa sıfırdan farklı kodla)
#
# Yedekler /yedekler klasörüne (sunucuda proje kökündeki yedekler/) yazılır; yalnızca sahibi
# okuyabilir (içinde bütün dükkânların verisi var). YEDEK_GUN günden (varsayılan 14) eski
# yedekler YALNIZCA yeni yedek sağlam alındıktan sonra silinir. Yedeği şema sahibi kullanıcı
# alır (tablo sahibi olduğu için satır düzeyi güvenlik onu süzmez; bütün veri yedeğe girer).
set -euo pipefail
umask 077

: "${DB_NAME:?DB_NAME tanımlı olmalı}"
: "${DB_OWNER_USER:?DB_OWNER_USER tanımlı olmalı}"
: "${DB_OWNER_PASSWORD:?DB_OWNER_PASSWORD tanımlı olmalı}"
HEDEF="${YEDEK_KLASORU:-/yedekler}"
SUNUCU="${YEDEK_DB_HOST:-db}"
SAAT="${YEDEK_SAATI:-03:00}"
GUN="${YEDEK_GUN:-14}"

zaman() { date '+%Y-%m-%d %H:%M:%S'; }

yedek_al() {
	local ad gecici
	ad="${DB_NAME}-$(date +%Y-%m-%d-%H%M%S).dump"
	gecici="$HEDEF/$ad.yaziliyor"
	# Önceki yarıda kalmış denemelerin artığı.
	find "$HEDEF" -maxdepth 1 -name '*.yaziliyor' -mmin +60 -delete 2>/dev/null || true
	if ! PGPASSWORD="$DB_OWNER_PASSWORD" pg_dump --host="$SUNUCU" --username="$DB_OWNER_USER" \
			--dbname="$DB_NAME" --format=custom --file="$gecici"; then
		rm -f "$gecici"
		echo "$(zaman) YEDEK ALINAMADI: veritabanına bağlanılamadı ya da yazılamadı." >&2
		echo "  Ne yapmalı: 'docker compose logs backup db' ile nedene bakın; .env'deki DB_OWNER_PASSWORD" >&2
		echo "  veritabanı kurulurkenkiyle aynı mı, diskte yer var mı (df -h) denetleyin." >&2
		return 1
	fi
	# Dosya gerçekten okunabilir bir yedek mi?
	if ! pg_restore --list "$gecici" >/dev/null; then
		rm -f "$gecici"
		echo "$(zaman) YEDEK ALINAMADI: oluşan dosya okunamadı (bozuk)." >&2
		return 1
	fi
	mv "$gecici" "$HEDEF/$ad"
	# Eski yedekler ancak yeni yedek sağlam alındıktan sonra silinir.
	find "$HEDEF" -maxdepth 1 -name "${DB_NAME}-*.dump" -mmin +$((GUN * 24 * 60)) -delete
	echo "$(zaman) yedek alındı: $ad ($(du -h "$HEDEF/$ad" | cut -f1))"
}

if [ "${1:-}" = "simdi" ]; then
	yedek_al
	exit $?
fi

# Kapatılırken (docker compose stop) beklemeden çıkılır.
trap 'exit 0' TERM INT

echo "Gecelik yedek: her gün $SAAT (${TZ:-UTC}), son $GUN gün saklanır."
while true; do
	simdi=$(date +%s)
	hedef=$(date -d "today $SAAT" +%s)
	if [ "$simdi" -ge "$hedef" ]; then
		hedef=$(date -d "tomorrow $SAAT" +%s)
	fi
	sleep $((hedef - simdi)) &
	wait $!
	# Ayrı süreçte çalışır: hata kesin bildirilir, servis durmaz, ertesi gece yeniden dener.
	"$0" simdi || true
done
