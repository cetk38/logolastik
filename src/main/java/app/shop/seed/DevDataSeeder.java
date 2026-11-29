package app.shop.seed;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.shop.auth.Role;
import app.shop.config.AppProperties;
import app.shop.customer.CustomerData;
import app.shop.customer.CustomerRepository;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantRepository;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleService;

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
 * Yalnızca {@code dev} profilinde: denemek için iki örnek dükkân, kullanıcıları ve
 * birkaç müşterisini açar. Yeniden çalıştırıldığında var olanı atlar.
 */
@Component
@Profile("dev")
@Order(20)
public class DevDataSeeder implements ApplicationRunner {

    public static final List<SampleShop> SHOPS = List.of(
            new SampleShop("Örnek Lastik A", "İstanbul", "Ahmet Yılmaz", "5000000001", "Mehmet Kaya", "5000000002",
                    List.of(
                            new SampleCustomer("Hasan Öztürk", "5321112233", CustomerType.INDIVIDUAL, null,
                                    List.of(new SampleVehicle("34ABC123", "beyaz Fiat Doblo", "195/65 R15"))),
                            new SampleCustomer("Şükrü Çağlar", "5422223344", CustomerType.INDIVIDUAL, null,
                                    List.of(new SampleVehicle("34KL4567", "gri Renault Clio", "185/65 R15"))),
                            new SampleCustomer("Yıldız Nakliyat Ltd. Şti.", "2125556677", CustomerType.COMMERCIAL,
                                    "1234567890",
                                    List.of(new SampleVehicle("34YN001", "Ford Transit", "215/75 R16C"),
                                            new SampleVehicle("34YN002", "Ford Transit", "215/75 R16C"))))),
            new SampleShop("Örnek Lastik B", "Ankara", "Ayşe Demir", "5000000003", "Ali Çelik", "5000000004",
                    List.of(
                            new SampleCustomer("Zeynep Arslan", "5053334455", CustomerType.INDIVIDUAL, null,
                                    List.of(new SampleVehicle("06ZA789", "kırmızı Toyota Corolla", "205/55 R16"))),
                            new SampleCustomer("İbrahim Işık", "5364445566", CustomerType.INDIVIDUAL, null,
                                    List.of(new SampleVehicle("06BJK06", "siyah Volkswagen Passat", "215/55 R17"))),
                            new SampleCustomer("Başkent Taksi", "3124447788", CustomerType.COMMERCIAL, "9876543210",
                                    List.of(new SampleVehicle("06T1234", "sarı Fiat Egea", "205/55 R16"))))));

    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    private final AppProperties properties;
    private final TenantRepository tenants;
    private final AppUserRepository users;
    private final CustomerRepository customerRepository;
    private final CustomerService customers;
    private final VehicleService vehicles;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transaction;

    public DevDataSeeder(AppProperties properties, TenantRepository tenants, AppUserRepository users,
            CustomerRepository customerRepository, CustomerService customers, VehicleService vehicles,
            PasswordEncoder passwordEncoder, TransactionTemplate transaction) {
        this.properties = properties;
        this.tenants = tenants;
        this.users = users;
        this.customerRepository = customerRepository;
        this.customers = customers;
        this.vehicles = vehicles;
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

        // Dükkân ve kullanıcılar platform bağlamında açılır.
        Map<SampleShop, Long> tenantIds = TenantContext.callAsPlatform(() -> transaction.execute(status -> {
            Map<SampleShop, Long> ids = new LinkedHashMap<>();
            for (SampleShop shop : SHOPS) {
                ids.put(shop, seedShop(shop, passwordHash));
            }
            return ids;
        }));

        // Müşteriler iş verisidir: her dükkânın kendi bağlamında eklenir.
        tenantIds.forEach((shop, tenantId) -> TenantContext.runAsTenant(tenantId,
                () -> transaction.executeWithoutResult(status -> seedCustomers(shop))));
    }

    private Long seedShop(SampleShop shop, String passwordHash) {
        return users.findByPhone(shop.ownerPhone()).map(AppUser::getTenantId).orElseGet(() -> {
            Tenant tenant = tenants
                    .save(new Tenant(shop.name(), null, shop.city(), LocalDate.now(ISTANBUL).plusYears(1)));
            users.save(new AppUser(tenant.getId(), shop.ownerName(), shop.ownerPhone(), passwordHash, Role.OWNER));
            users.save(new AppUser(tenant.getId(), shop.staffName(), shop.staffPhone(), passwordHash, Role.STAFF));
            log.info("Örnek dükkân oluşturuldu: {}", shop.name());
            return tenant.getId();
        });
    }

    private void seedCustomers(SampleShop shop) {
        if (customerRepository.count() > 0) {
            return;
        }
        for (SampleCustomer sample : shop.customers()) {
            long customerId = customers.create(
                    new CustomerData(sample.fullName(), sample.phone(), sample.type(), sample.taxNo(), null));
            for (SampleVehicle vehicle : sample.vehicles()) {
                vehicles.add(customerId, new VehicleData(vehicle.plate(), vehicle.description(), vehicle.tireSize(), null));
            }
        }
        log.info("Örnek müşteriler eklendi: {}", shop.name());
    }

    public record SampleShop(String name, String city, String ownerName, String ownerPhone, String staffName,
            String staffPhone, List<SampleCustomer> customers) {
    }

    public record SampleCustomer(String fullName, String phone, CustomerType type, String taxNo,
            List<SampleVehicle> vehicles) {
    }

    public record SampleVehicle(String plate, String description, String tireSize) {
    }

}
