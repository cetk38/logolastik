package app.shop.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Gerçek PostgreSQL ile çalışan testlerin ortak tabanı. Tüm alt sınıflar aynı
 * uygulama bağlamını ve aynı veritabanını paylaşır; bu yüzden her test kendi verisini
 * {@link Fixtures} ile açar ve başka testlerin verisinin var olabileceğini hesaba katar.
 */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class IntegrationTest {

    public static final String ADMIN_PHONE = "5999999999";
    public static final String ADMIN_PASSWORD = "test-yonetici-parola";
    public static final String ADMIN_NAME = "Test Yöneticisi";
    public static final String DEV_SEED_PASSWORD = "test-dev-parola";
    public static final String PRODUCT_NAME = "Test Ürünü";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        // Uygulama kısıtlı kullanıcıyla, Flyway şema sahibiyle bağlanır (canlıdaki gibi).
        registry.add("spring.datasource.url", TestDatabase::jdbcUrl);
        registry.add("spring.datasource.username", () -> TestDatabase.APP_USER);
        registry.add("spring.datasource.password", () -> TestDatabase.APP_PASSWORD);
        registry.add("spring.flyway.user", () -> TestDatabase.OWNER_USER);
        registry.add("spring.flyway.password", () -> TestDatabase.OWNER_PASSWORD);
        registry.add("spring.flyway.placeholders.app_role", () -> TestDatabase.APP_USER);

        // Geliştiricinin .env dosyasındaki değerler testleri etkilemesin.
        registry.add("app.product-name", () -> PRODUCT_NAME);
        registry.add("app.platform-admin.phone", () -> ADMIN_PHONE);
        registry.add("app.platform-admin.password", () -> ADMIN_PASSWORD);
        registry.add("app.platform-admin.full-name", () -> ADMIN_NAME);
        registry.add("app.dev-seed.password", () -> DEV_SEED_PASSWORD);
    }

}
