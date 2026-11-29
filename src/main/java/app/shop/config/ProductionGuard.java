package app.shop.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Canlı ortam açılış denetimi: parolalar {@code .env.example}'daki örnek değerlerde kaldıysa
 * ya da çok kısaysa, ya da canlıda geliştirme profili de açıksa uygulama hiç açılmaz (veritabanına
 * bağlanmadan, göçler çalışmadan) ve nedenini yazar. Bean'ler oluşmadan önce çalışır.
 */
@Component
@Profile("prod")
class ProductionGuard implements BeanFactoryPostProcessor, EnvironmentAware {

    /** Canlıda parolanın en kısa uzunluğu. */
    static final int MIN_SECRET_LENGTH = 12;

    /** .env.example'daki örnek değerlerin başı. */
    private static final String EXAMPLE_PREFIX = "degistir";

    /** Ayar adı -> .env'deki adı (iletide bu ad yazılır). */
    private static final Map<String, String> SECRETS = Map.of(
            "spring.datasource.password", "DB_APP_PASSWORD",
            "spring.flyway.password", "DB_OWNER_PASSWORD",
            "app.platform-admin.password", "PLATFORM_ADMIN_PASSWORD",
            "POSTGRES_PASSWORD", "POSTGRES_PASSWORD");

    private Environment environment;

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        List<String> problems = problems(environment);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Canlı ortam açılamadı. .env dosyasını düzeltin (bkz. README, "
                    + "\"3. Ayarları yazın\"):\n - " + String.join("\n - ", problems));
        }
    }

    /** Bulunan sorunlar; boşsa açılabilir. */
    static List<String> problems(Environment environment) {
        List<String> problems = new ArrayList<>();
        if (Arrays.asList(environment.getActiveProfiles()).contains("dev")) {
            problems.add("SPRING_PROFILES_ACTIVE canlıda yalnızca 'prod' olmalı ('dev' örnek veri oluşturur)");
        }
        SECRETS.forEach((property, name) -> {
            String value;
            try {
                value = environment.getProperty(property);
            } catch (IllegalArgumentException unresolved) {
                // Ayar, .env'de olmayan bir değişkene bağlı (ör. ${DB_APP_PASSWORD}).
                problems.add(name + " tanımlı değil");
                return;
            }
            if (value == null || value.isBlank()) {
                // Sahip parolası ve süper kullanıcı parolası uygulamaya gelmeyebilir; zorunlu olanlar ayrıca denetlenir.
                if (!name.equals("POSTGRES_PASSWORD") && !name.equals("PLATFORM_ADMIN_PASSWORD")) {
                    problems.add(name + " boş");
                }
            } else if (value.toLowerCase(Locale.ROOT).startsWith(EXAMPLE_PREFIX)) {
                problems.add(name + " örnek değerde kalmış; yeni bir parola üretin");
            } else if (value.length() < MIN_SECRET_LENGTH) {
                problems.add(name + " en az " + MIN_SECRET_LENGTH + " karakter olmalı");
            }
        });
        problems.sort(null);
        return problems;
    }

}
