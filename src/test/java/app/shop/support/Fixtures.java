package app.shop.support;

import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import app.shop.auth.Role;
import app.shop.common.PhoneNumbers;
import app.shop.customer.CustomerData;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantRepository;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;
import app.shop.vehicle.Plate;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleService;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Testler için dükkân ve kullanıcı açar. Her çağrı benzersiz ad ve telefon üretir. */
@Component
public class Fixtures {

    /** Bu sınıfın açtığı tüm kullanıcıların parolası. */
    public static final String PASSWORD = "fixture-parola";

    private static final AtomicLong NEXT_PHONE = new AtomicLong(5_100_000_000L);
    private static final AtomicLong NEXT_PLATE = new AtomicLong(1);

    private final TenantRepository tenants;
    private final AppUserRepository users;
    private final CustomerService customers;
    private final VehicleService vehicles;
    private final TransactionTemplate transaction;
    private final String passwordHash;

    Fixtures(TenantRepository tenants, AppUserRepository users, CustomerService customers, VehicleService vehicles,
            PasswordEncoder passwordEncoder, TransactionTemplate transaction) {
        this.tenants = tenants;
        this.users = users;
        this.customers = customers;
        this.vehicles = vehicles;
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

    /** Dükkâna telefonsuz bir müşteri ekler. */
    public long createCustomer(Shop shop, String fullName) {
        return createCustomer(shop, fullName, null);
    }

    /** @param phone yazıldığı gibi telefon (ör. "0532 111 22 33") ya da {@code null} */
    public long createCustomer(Shop shop, String fullName, String phone) {
        String normalized = phone == null ? null : PhoneNumbers.normalize(phone).orElseThrow();
        return TenantContext.callAsTenant(shop.tenantId(), () -> customers
                .create(new CustomerData(fullName, normalized, CustomerType.INDIVIDUAL, null, null)));
    }

    /** @param plate yazıldığı gibi plaka (ör. "34 abc 123") */
    public long createVehicle(Shop shop, long customerId, String plate) {
        String normalized = Plate.normalize(plate).orElseThrow();
        return TenantContext.callAsTenant(shop.tenantId(),
                () -> vehicles.add(customerId, new VehicleData(normalized, null, null, null)));
    }

    /** Başka hiçbir testin kullanmadığı, Türk kalıbına uyan bir plaka (saklama biçiminde). */
    public String nextPlate() {
        long n = NEXT_PLATE.getAndIncrement();
        return "34TST%04d".formatted(n).substring(0, 9);
    }

    public String nextPhone() {
        return Long.toString(NEXT_PHONE.getAndIncrement());
    }

    public record Shop(long tenantId, String name, long ownerId, String ownerPhone, long staffId, String staffPhone) {
    }

}
