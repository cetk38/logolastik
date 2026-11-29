#!/bin/bash
# Veritabanı yedeği (pg_dump, sıkıştırılmış "custom" biçim). compose.prod.yaml'daki
# "backup" servisinde çalışır.
#
#   yedek.sh          : her gece YEDEK_SAATI'nde (varsayılan 03:00, İstanbul) yedek alır
#   yedek.sh simdi    : hemen bir yedek alır ve çıkar
#
# Yedekler /yedekler klasörüne (sunucuda proje kökündeki yedekler/) yazılır; YEDEK_GUN
# günden (varsayılan 14) eski olanlar silinir. Yedeği şema sahibi kullanıcı alır (tablo
# sahibi olduğu için satır düzeyi güvenlik onu süzmez; bütün dükkânların verisi yedeğe girer).
set -euo pipefail

: "${DB_NAME:?DB_NAME tanımlı olmalı}"
: "${DB_OWNER_USER:?DB_OWNER_USER tanımlı olmalı}"
: "${DB_OWNER_PASSWORD:?DB_OWNER_PASSWORD tanımlı olmalı}"
HEDEF="${YEDEK_KLASORU:-/yedekler}"
SUNUCU="${YEDEK_DB_HOST:-db}"
SAAT="${YEDEK_SAATI:-03:00}"
GUN="${YEDEK_GUN:-14}"

yedek_al() {
	local ad="${DB_NAME}-$(date +%Y-%m-%d-%H%M).dump"
	PGPASSWORD="$DB_OWNER_PASSWORD" pg_dump --host="$SUNUCU" --username="$DB_OWNER_USER" --dbname="$DB_NAME" \
		--format=custom --file="$HEDEF/$ad.yaziliyor"
	# Yarım kalan dosya yedek sanılmasın: bitince adı değişir.
	mv "$HEDEF/$ad.yaziliyor" "$HEDEF/$ad"
	find "$HEDEF" -maxdepth 1 -name "${DB_NAME}-*.dump" -mtime +"$GUN" -delete
	echo "$(date '+%Y-%m-%d %H:%M:%S') yedek alındı: $ad ($(du -h "$HEDEF/$ad" | cut -f1))"
}

if [ "${1:-}" = "simdi" ]; then
	yedek_al
	exit 0
fi

echo "Gecelik yedek: her gün $SAAT ($TZ), son $GUN gün saklanır."
while true; do
	simdi=$(date +%s)
	hedef=$(date -d "today $SAAT" +%s)
	if [ "$simdi" -ge "$hedef" ]; then
		hedef=$(date -d "tomorrow $SAAT" +%s)
	fi
	sleep $((hedef - simdi))
	# Bir gecenin yedeği alınamazsa servis durmasın; ertesi gece yeniden dener.
	yedek_al || echo "$(date '+%Y-%m-%d %H:%M:%S') YEDEK ALINAMADI" >&2
done
