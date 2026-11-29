# [ÜRÜN ADI]

Lastikçi dükkânları için çok kiracılı web uygulaması: satış, veresiye, stok, lastik oteli, gün
sonu. Tek kurulumda birçok dükkân çalışır; her dükkân yalnızca kendi verisini görür. Telefonda
tarayıcıdan kullanılır.

İçindekiler: [Canlı kurulum](#canlı-kurulum) · [Güncelleme](#güncelleme) ·
[Yedekler](#yedekler) · [Yedekten dönme](#yedekten-dönme) · [Sorun giderme](#sorun-giderme) ·
[Geliştirme](#geliştirme)

---

## Canlı kurulum

Boş bir Linux sunucusunda (Ubuntu 24.04 ile denendi) yaklaşık 15 dakika sürer.

**Gerekenler**

- En az 2 GB bellekli bir sunucu ve ona `ssh` ile bağlantı.
- Bir alan adı (ör. `lastik.ornek.com.tr`). Alan adının **A kaydı sunucunun IP adresini**
  göstermeli; DNS değişikliğinin yayılmasını bekleyin (`ping lastik.ornek.com.tr` sunucunun
  IP'sini göstermeli).
- Sunucuda **80 ve 443** numaralı kapılar dışarıya açık olmalı (HTTPS sertifikası bunlarla alınır).

### 1. Docker'ı kurun

```bash
curl -fsSL https://get.docker.com | sh
```

Kurulumu denetleyin; `docker compose version` 2.24 ya da daha yeni olmalı:

```bash
docker compose version
```

### 2. Kodu sunucuya alın

Depoyu kopyalayın (adresi kendi deponuzla değiştirin) ve klasörüne girin:

```bash
git clone <depo-adresi> shop
```

```bash
cd shop
```

### 3. Ayarları yazın

```bash
cp .env.example .env
```

`.env` dosyasını açın (`nano .env`) ve şunları yapın:

1. `COMPOSE_FILE=...` ve `APP_DOMAIN=...` satırlarının başındaki `#` işaretini kaldırın;
   `APP_DOMAIN`'e alan adınızı yazın.
2. `SPRING_PROFILES_ACTIVE=prod` yapın.
3. Bütün parolaları yeniden üretin: `POSTGRES_PASSWORD`, `DB_OWNER_PASSWORD`, `DB_APP_PASSWORD`,
   `PLATFORM_ADMIN_PASSWORD`. Her biri için aşağıdaki komutun çıktısını kullanın (her seferinde
   farklı bir değer üretir):

   ```bash
   openssl rand -base64 24 | tr -d '/+=' | cut -c1-20
   ```

4. `PLATFORM_ADMIN_PHONE`'a kendi cep telefonunuzu `5XXXXXXXXX` biçiminde (başında 0 olmadan)
   yazın; platform yönetimine bununla girersiniz.
5. İsterseniz `APP_PRODUCT_NAME`'i ve yedek ayarlarını (`YEDEK_SAATI`, `YEDEK_GUN`) değiştirin.

`.env` gizlidir: kimseyle paylaşmayın, depoya eklemeyin. Parolalardan biri örnek değerde kalırsa
uygulama açılmaz ve günlükte hangisi olduğunu yazar.

### 4. Başlatın

```bash
docker compose up -d --build
```

İlk seferde imaj derlendiği için birkaç dakika sürer. Durumu izleyin; `db`, `app`, `caddy` ve
`backup` servisleri çalışıyor, `db` ve `app` "healthy" olmalı:

```bash
docker compose ps
```

Sonra tarayıcıda `https://<alan-adınız>` adresini açın. Sertifika ilk açılışta birkaç saniyede
alınır.

### 5. İlk giriş

1. `.env`'deki `PLATFORM_ADMIN_PHONE` ve `PLATFORM_ADMIN_PASSWORD` ile giriş yapın.
2. Menüden **Parolamı değiştir** ile parolanızı değiştirin. (`.env`'deki parola yalnızca ilk
   açılışta kullanılır.)
3. **Yeni dükkân** ile ilk dükkânı ve sahibini açın. Sahibin geçici parolası bir kez gösterilir;
   sahibe iletin. Sahip girince kendi parolasını değiştirir, çalışanlarını **Çalışanlar**'dan ekler.

---

## Güncelleme

```bash
git pull
```

```bash
docker compose up -d --build
```

Veritabanı değişiklikleri (göçler) uygulama açılırken kendiliğinden uygulanır. Güncellemeden
önce bir yedek almak iyi olur (bkz. [Elle yedek](#elle-yedek)).

---

## Yedekler

- Her gece `YEDEK_SAATI`'nde (varsayılan 03:00, İstanbul) veritabanının tamamı yedeklenir.
- Yedekler sunucuda proje klasöründeki `yedekler/` klasörüne yazılır
  (`shop-2026-11-29-0300.dump` gibi). `YEDEK_GUN`'den (varsayılan 14) eski olanlar silinir.
- **Sunucu bozulursa yedekler de gider.** Yedekleri düzenli olarak başka bir yere kopyalayın.
  Örneğin kendi bilgisayarınızdan:

  ```bash
  scp 'kullanici@sunucu:shop/yedekler/*.dump' ./
  ```

### Elle yedek

```bash
docker compose exec backup /scripts/yedek.sh simdi
```

Yedek servisinin günlüğü (alınan yedekler, hatalar):

```bash
docker compose logs backup --tail 50
```

---

## Yedekten dönme

Veritabanı seçilen yedekteki hâline döner; **o yedekten sonra girilen bütün kayıtlar kaybolur.**

1. Dönülecek yedeği seçin:

   ```bash
   ls -lh yedekler/
   ```

2. Geri yükleyin (dosya adını kendi seçtiğinizle değiştirin):

   ```bash
   ./docker/backup/geri-yukle.sh yedekler/shop-2026-11-29-0300.dump
   ```

   Betik onay ister (`EVET` yazın). Sonra şunları yapar:
   - Uygulamayı durdurur.
   - Şu anki durumun yedeğini `yedekler/geri-yukleme-oncesi-*.dump` olarak alır; yanlış dosya
     seçtiyseniz bu dosyayla aynı yoldan geri dönebilirsiniz.
   - Veritabanını silip seçilen yedekten kurar.
   - Uygulamayı yeniden açar.

3. Siteye girip son kayıtları denetleyin (ör. **Satışlar** ve **Gün sonu**).

Yedek başka bir makineden geliyorsa önce sunucuya kopyalayın (ör. `scp yedek.dump
kullanici@sunucu:shop/yedekler/`). Yedekler aynı `.env` kullanıcı adlarıyla (`DB_OWNER_USER`,
`DB_APP_USER`) kurulmuş bir sistemden alınmış olmalıdır.

**Sunucu tamamen kaybolduysa:** yeni bir sunucuda [Canlı kurulum](#canlı-kurulum) adımlarını
aynı `.env` değerleriyle yapın, yedek dosyasını `yedekler/` klasörüne kopyalayın ve yukarıdaki
geri yüklemeyi çalıştırın.

---

## Sorun giderme

Uygulamanın son günlük satırları:

```bash
docker compose logs app --tail 200
```

| Belirti | Neden ve çözüm |
|---|---|
| `app` sürekli yeniden başlıyor, günlükte "Canlı ortam açılamadı" | `.env`'de örnek ya da kısa parola kalmış; yazan değişkeni düzeltip `docker compose up -d` yapın. |
| Site açılmıyor, `caddy` günlüğünde sertifika hatası | Alan adının A kaydı sunucuyu göstermiyor ya da 80/443 kapalı. `docker compose logs caddy --tail 50` |
| Giriş sayfasında "Çok fazla hatalı deneme" | Aynı telefonla 15 dakikada 5 hatalı deneme yapıldı; 15 dakika bekleyin. |
| Dükkânda sarı şerit: "Aboneliğiniz ... sona erdi" | Platform yönetiminde dükkânın abonelik bitişini ileri alın. |
| Etiketteki QR başka bir adres açıyor | `APP_DOMAIN` doğru mu ve siteye bu adla mı giriliyor, denetleyin. |

Her şeyi yeniden başlatmak (veri silinmez):

```bash
docker compose restart
```

---

## Geliştirme

Gerekenler: Docker, Java 25 (`export JAVA_HOME=$(/usr/libexec/java_home -v 25)` macOS'ta).
İlk seferde `.env.example`'ı `.env` olarak kopyalayın (geliştirmede `COMPOSE_FILE` ve
`APP_DOMAIN` satırları kapalı kalır).

Veritabanını başlatın:

```bash
docker compose up -d db
```

Uygulamayı çalıştırın (dev profili, iki örnek dükkân, http://localhost:8080):

```bash
./mvnw spring-boot:run
```

Derleyin ve bütün testleri çalıştırın (Docker açık olmalı; testler gerçek PostgreSQL kullanır):

```bash
./mvnw verify
```

Her şeyi kapsayıcıda çalıştırın (canlı eki olmadan, http://localhost:8080):

```bash
docker compose up --build
```
