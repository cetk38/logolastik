package app.shop.seed;

import app.shop.auth.Role;
import app.shop.common.PhoneNumbers;
import app.shop.config.AppProperties;
import app.shop.tenancy.TenantContext;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Hiç platform yöneticisi yoksa ortam değişkenlerindeki bilgilerle bir tane açar.
 * Yönetici varsa hiçbir şey yapmaz; ortam değişkenini sonradan değiştirmek mevcut
 * hesabı değiştirmez.
 */
@Component
@Order(10)
public class PlatformAdminSeeder implements ApplicationRunner {

    static final int MIN_PASSWORD_LENGTH = 8;

    private static final Logger log = LoggerFactory.getLogger(PlatformAdminSeeder.class);

    private final AppProperties properties;
    private final AppUserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transaction;

    public PlatformAdminSeeder(AppProperties properties, AppUserRepository users, PasswordEncoder passwordEncoder,
            TransactionTemplate transaction) {
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.transaction = transaction;
    }

    @Override
    public void run(ApplicationArguments args) {
        TenantContext.runAsPlatform(() -> transaction.executeWithoutResult(status -> seed()));
    }

    private void seed() {
        if (users.existsByRole(Role.PLATFORM_ADMIN)) {
            return;
        }
        AppProperties.PlatformAdmin admin = properties.platformAdmin();
        String phone = requireValidPhone(admin.phone());
        requireValidPassword(admin.password());
        String fullName = StringUtils.hasText(admin.fullName()) ? admin.fullName().strip() : "Platform Yöneticisi";
        users.save(new AppUser(null, fullName, phone, passwordEncoder.encode(admin.password()), Role.PLATFORM_ADMIN));
        log.info("Platform yöneticisi oluşturuldu.");
    }

    static String requireValidPhone(String phone) {
        return PhoneNumbers.normalizeMobile(phone).orElseThrow(() -> new IllegalStateException(
                "Hiç platform yöneticisi yok ve PLATFORM_ADMIN_PHONE geçerli değil. "
                        + "5XXXXXXXXX biçiminde bir cep telefonu tanımlayıp uygulamayı yeniden başlatın."));
    }

    static void requireValidPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "Hiç platform yöneticisi yok ve PLATFORM_ADMIN_PASSWORD geçerli değil. "
                            + "En az " + MIN_PASSWORD_LENGTH
                            + " karakterlik bir parola tanımlayıp uygulamayı yeniden başlatın.");
        }
    }

}
