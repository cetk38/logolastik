package app.shop.seed;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import app.shop.auth.Role;
import app.shop.config.AppProperties;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantRepository;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Yalnızca {@code dev} profilinde: denemek için iki örnek dükkân ve kullanıcılarını açar.
 * Yeniden çalıştırıldığında var olanı atlar.
 */
@Component
@Profile("dev")
@Order(20)
public class DevDataSeeder implements ApplicationRunner {

    public static final List<SampleShop> SHOPS = List.of(
            new SampleShop("Örnek Lastik A", "İstanbul", "Ahmet Yılmaz", "5000000001", "Mehmet Kaya", "5000000002"),
            new SampleShop("Örnek Lastik B", "Ankara", "Ayşe Demir", "5000000003", "Ali Çelik", "5000000004"));

    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    private final AppProperties properties;
    private final TenantRepository tenants;
    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transaction;

    public DevDataSeeder(AppProperties properties, TenantRepository tenants, AppUserRepository users,
            PasswordEncoder passwordEncoder, TransactionTemplate transaction) {
        this.properties = properties;
        this.tenants = tenants;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.transaction = transaction;
    }

    @Override
    public void run(ApplicationArguments args) {
        String password = properties.devSeed().password();
        if (!StringUtils.hasText(password)) {
            throw new IllegalStateException("dev profili örnek dükkânları açmak için DEV_SEED_PASSWORD ister. "
                    + ".env dosyasına ekleyip uygulamayı yeniden başlatın (bkz. .env.example).");
        }
        String passwordHash = passwordEncoder.encode(password);
        TenantContext.runAsPlatform(() -> transaction.executeWithoutResult(status -> {
            for (SampleShop shop : SHOPS) {
                seed(shop, passwordHash);
            }
        }));
    }

    private void seed(SampleShop shop, String passwordHash) {
        if (users.existsByPhone(shop.ownerPhone())) {
            return;
        }
        Tenant tenant = tenants.save(new Tenant(shop.name(), null, shop.city(), LocalDate.now(ISTANBUL).plusYears(1)));
        users.save(new AppUser(tenant.getId(), shop.ownerName(), shop.ownerPhone(), passwordHash, Role.OWNER));
        users.save(new AppUser(tenant.getId(), shop.staffName(), shop.staffPhone(), passwordHash, Role.STAFF));
        log.info("Örnek dükkân oluşturuldu: {}", shop.name());
    }

    public record SampleShop(String name, String city, String ownerName, String ownerPhone, String staffName,
            String staffPhone) {
    }

}
