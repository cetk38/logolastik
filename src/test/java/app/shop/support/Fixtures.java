package app.shop.support;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import app.shop.auth.Role;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantRepository;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Testler için dükkân ve kullanıcı açar. Her çağrı benzersiz ad ve telefon üretir. */
@Component
public class Fixtures {

    /** Bu sınıfın açtığı tüm kullanıcıların parolası. */
    public static final String PASSWORD = "fixture-parola";

    private static final AtomicLong NEXT_PHONE = new AtomicLong(5_100_000_000L);

    private final TenantRepository tenants;
    private final AppUserRepository users;
    private final TransactionTemplate transaction;
    private final String passwordHash;

    Fixtures(TenantRepository tenants, AppUserRepository users, PasswordEncoder passwordEncoder,
            TransactionTemplate transaction) {
        this.tenants = tenants;
        this.users = users;
        this.transaction = transaction;
        this.passwordHash = passwordEncoder.encode(PASSWORD);
    }

    /** Bir sahibi ve bir çalışanı olan yeni bir dükkân açar. */
    public Shop createShop() {
        String name = "Dükkân " + UUID.randomUUID().toString().substring(0, 8);
        return TenantContext.callAsPlatform(() -> transaction.execute(status -> {
            Tenant tenant = tenants.save(new Tenant(name, null, "İzmir", LocalDate.now().plusYears(1)));
            AppUser owner = users.save(
                    new AppUser(tenant.getId(), name + " Sahibi", nextPhone(), passwordHash, Role.OWNER));
            AppUser staff = users.save(
                    new AppUser(tenant.getId(), name + " Çalışanı", nextPhone(), passwordHash, Role.STAFF));
            return new Shop(tenant.getId(), name, owner.getId(), owner.getPhone(), staff.getId(), staff.getPhone());
        }));
    }

    public void deactivateUser(long userId) {
        TenantContext.runAsPlatform(() -> transaction.executeWithoutResult(
                status -> users.findById(userId).orElseThrow().setActive(false)));
    }

    public String nextPhone() {
        return Long.toString(NEXT_PHONE.getAndIncrement());
    }

    public record Shop(long tenantId, String name, long ownerId, String ownerPhone, long staffId, String staffPhone) {
    }

}
