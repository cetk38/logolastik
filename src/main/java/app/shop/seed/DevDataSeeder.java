package app.shop.seed;

import java.math.BigDecimal;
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
import app.shop.product.ProductData;
import app.shop.product.ProductKind;
import app.shop.product.ProductRepository;
import app.shop.product.ProductService;
import app.shop.product.StockService;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantRepository;
import app.shop.tire.Season;
import app.shop.tire.TireData;
import app.shop.tire.TireService;
import app.shop.tire.TireSize;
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
 * Yalnızca {@code dev} profilinde: denemek için iki örnek dükkân, kullanıcıları, birkaç
 * müşterisi ve ürünü açar. Yeniden çalıştırıldığında var olanı atlar.
 */
@Component
@Profile("dev")
@Order(20)
public class DevDataSeeder implements ApplicationRunner {

    private static final BigDecimal VAT = new BigDecimal("20");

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
                                            new SampleVehicle("34YN002", "Ford Transit", "215/75 R16C")))),
                    List.of(
                            SampleProduct.tire("Lassa", "Snoways 4", "205/55 R16", "91", "H", Season.WINTER,
                                    "3250", "2700", 12, 4, "A1"),
                            SampleProduct.tire("Michelin", "Primacy 4", "205/55 R16", "91", "V", Season.SUMMER,
                                    "4100", "3450", 8, 4, "A2"),
                            SampleProduct.tire("Petlas", "Explero", "215/65 R16", "98", "H", Season.ALL_SEASON,
                                    "3600", "3000", 2, 4, "B1"),
                            SampleProduct.tire("Lassa", "Transway 2", "215/75 R16", "113/111", "R", Season.SUMMER,
                                    "3900", "3300", 6, 2, "C1"),
                            SampleProduct.service("Balans ayarı", "150"),
                            SampleProduct.service("Lastik montajı", "200"),
                            SampleProduct.other("Subap", null, "25", "10", 100, 20, "K1"))),
            new SampleShop("Örnek Lastik B", "Ankara", "Ayşe Demir", "5000000003", "Ali Çelik", "5000000004",
                    List.of(
                            new SampleCustomer("Zeynep Arslan", "5053334455", CustomerType.INDIVIDUAL, null,
                                    List.of(new SampleVehicle("06ZA789", "kırmızı Toyota Corolla", "205/55 R16"))),
                            new SampleCustomer("İbrahim Işık", "5364445566", CustomerType.INDIVIDUAL, null,
                                    List.of(new SampleVehicle("06BJK06", "siyah Volkswagen Passat", "215/55 R17"))),
                            new SampleCustomer("Başkent Taksi", "3124447788", CustomerType.COMMERCIAL, "9876543210",
                                    List.of(new SampleVehicle("06T1234", "sarı Fiat Egea", "205/55 R16")))),
                    List.of(
                            SampleProduct.tire("Goodyear", "UltraGrip 9+", "195/65 R15", "91", "T", Season.WINTER,
                                    "2900", "2400", 10, 4, "R1"),
                            SampleProduct.tire("Bridgestone", "Turanza T005", "225/45 R17", "94", "W", Season.SUMMER,
                                    "5200", "4400", 4, 4, "R2"),
                            SampleProduct.service("Rot balans", "600"))));

    private static final Logger log = LoggerFactory.getLogger(DevDataSeeder.class);
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    private final AppProperties properties;
    private final TenantRepository tenants;
    private final AppUserRepository users;
    private final CustomerRepository customerRepository;
    private final CustomerService customers;
    private final VehicleService vehicles;
    private final ProductRepository productRepository;
    private final ProductService products;
    private final TireService tires;
    private final StockService stock;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transaction;

    public DevDataSeeder(AppProperties properties, TenantRepository tenants, AppUserRepository users,
            CustomerRepository customerRepository, CustomerService customers, VehicleService vehicles,
            ProductRepository productRepository, ProductService products, TireService tires, StockService stock,
            PasswordEncoder passwordEncoder, TransactionTemplate transaction) {
        this.properties = properties;
        this.tenants = tenants;
        this.users = users;
        this.customerRepository = customerRepository;
        this.customers = customers;
        this.vehicles = vehicles;
        this.productRepository = productRepository;
        this.products = products;
        this.tires = tires;
        this.stock = stock;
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
        Map<SampleShop, AppUser> owners = TenantContext.callAsPlatform(() -> transaction.execute(status -> {
            Map<SampleShop, AppUser> result = new LinkedHashMap<>();
            for (SampleShop shop : SHOPS) {
                result.put(shop, seedShop(shop, passwordHash));
            }
            return result;
        }));

        // Müşteriler ve ürünler iş verisidir: her dükkânın kendi bağlamında eklenir.
        owners.forEach((shop, owner) -> TenantContext.runAsTenant(owner.getTenantId(),
                () -> transaction.executeWithoutResult(status -> {
                    seedCustomers(shop);
                    seedProducts(shop, owner.getId());
                })));
    }

    /** @return dükkânın sahibi */
    private AppUser seedShop(SampleShop shop, String passwordHash) {
        return users.findByPhone(shop.ownerPhone()).orElseGet(() -> {
            Tenant tenant = tenants
                    .save(new Tenant(shop.name(), null, shop.city(), LocalDate.now(ISTANBUL).plusYears(1)));
            AppUser owner = users.save(
                    new AppUser(tenant.getId(), shop.ownerName(), shop.ownerPhone(), passwordHash, Role.OWNER));
            users.save(new AppUser(tenant.getId(), shop.staffName(), shop.staffPhone(), passwordHash, Role.STAFF));
            log.info("Örnek dükkân oluşturuldu: {}", shop.name());
            return owner;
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

    private void seedProducts(SampleShop shop, long ownerId) {
        if (productRepository.count() > 0) {
            return;
        }
        for (SampleProduct sample : shop.products()) {
            String name = sample.tire() == null ? sample.name() : TireService.productName(sample.brand(), sample.tire());
            long productId = products.create(new ProductData(sample.kind(), name, sample.brand(),
                    new BigDecimal(sample.salePrice()),
                    VAT, sample.purchasePrice() == null ? null : new BigDecimal(sample.purchasePrice()),
                    sample.minQuantity(), sample.shelfCode()));
            if (sample.tire() != null) {
                tires.save(productId, sample.tire());
            }
            stock.open(productId, sample.quantity(), ownerId);
        }
        log.info("Örnek ürünler eklendi: {}", shop.name());
    }

    public record SampleShop(String name, String city, String ownerName, String ownerPhone, String staffName,
            String staffPhone, List<SampleCustomer> customers, List<SampleProduct> products) {
    }

    public record SampleCustomer(String fullName, String phone, CustomerType type, String taxNo,
            List<SampleVehicle> vehicles) {
    }

    public record SampleVehicle(String plate, String description, String tireSize) {
    }

    /** @param tire lastik değilse {@code null}; lastikte ad marka, desen ve ebattan üretilir */
    public record SampleProduct(ProductKind kind, String name, String brand, TireData tire, String salePrice,
            String purchasePrice, int quantity, int minQuantity, String shelfCode) {

        static SampleProduct tire(String brand, String pattern, String size, String loadIndex, String speedIndex,
                Season season, String salePrice, String purchasePrice, int quantity, int minQuantity,
                String shelfCode) {
            TireData tire = new TireData(pattern, TireSize.parse(size).orElseThrow(), loadIndex, speedIndex, season);
            return new SampleProduct(ProductKind.TIRE, null, brand, tire, salePrice, purchasePrice, quantity,
                    minQuantity, shelfCode);
        }

        static SampleProduct service(String name, String salePrice) {
            return new SampleProduct(ProductKind.SERVICE, name, null, null, salePrice, null, 0, 0, null);
        }

        static SampleProduct other(String name, String brand, String salePrice, String purchasePrice, int quantity,
                int minQuantity, String shelfCode) {
            return new SampleProduct(ProductKind.OTHER, name, brand, null, salePrice, purchasePrice, quantity,
                    minQuantity, shelfCode);
        }

    }

}
