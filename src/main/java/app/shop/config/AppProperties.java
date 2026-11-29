package app.shop.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Uygulamaya özgü ayarlar ({@code app.*}); değerler ortam değişkenlerinden gelir. */
@ConfigurationProperties("app")
public record AppProperties(String productName, PlatformAdmin platformAdmin, DevSeed devSeed) {

    /** İlk platform yöneticisi; yalnızca hiç yönetici yokken kullanılır. */
    public record PlatformAdmin(String phone, String password, String fullName) {
    }

    /** {@code dev} profilindeki örnek dükkân kullanıcılarının parolası. */
    public record DevSeed(String password) {
    }

}
