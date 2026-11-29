package app.shop.support;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import app.shop.auth.Role;
import app.shop.common.PhoneNumbers;
import app.shop.customer.CustomerData;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.ledger.LedgerService;
import app.shop.payment.PaymentMethod;
import app.shop.product.ProductData;
import app.shop.product.ProductKind;
import app.shop.sale.NewSale;
import app.shop.sale.SalePayment;
import app.shop.sale.SaleService;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantRepository;
import app.shop.tire.Season;
import app.shop.tire.TireData;
import app.shop.tire.TireService;
import app.shop.tirehotel.StorageData;
import app.shop.tirehotel.TireStorageService;
import app.shop.tire.TireSize;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;
import app.shop.vehicle.Plate;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleService;
import app.shop.web.stock.StockCatalog;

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
    private static final BigDecimal VAT_RATE = new BigDecimal("20");

    private final TenantRepository tenants;
    private final AppUserRepository users;
    private final CustomerService customers;
    private final VehicleService vehicles;
    private final StockCatalog catalog;
    private final SaleService sales;
    private final LedgerService ledger;
    private final TireStorageService storages;
    private final TransactionTemplate transaction;
    private final String passwordHash;

    Fixtures(TenantRepository tenants, AppUserRepository users, CustomerService customers, VehicleService vehicles,
            StockCatalog catalog, SaleService sales, LedgerService ledger, TireStorageService storages,
            PasswordEncoder passwordEncoder, TransactionTemplate transaction) {
        this.tenants = tenants;
        this.users = users;
        this.customers = customers;
        this.vehicles = vehicles;
        this.catalog = catalog;
        this.sales = sales;
        this.ledger = ledger;
        this.storages = storages;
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

    /**
     * Dükkâna bir lastik ekler; adı marka, desen ve ebattan üretilir. Açılış stoğunu dükkân
     * sahibi yazmış sayılır.
     *
     * @param size yazıldığı gibi ebat (ör. "205/55 R16")
     * @param price KDV dahil satış fiyatı (ör. "3250")
     */
    public long createTire(Shop shop, String brand, String pattern, String size, Season season, String price,
            int quantity) {
        TireData tire = new TireData(pattern, TireSize.parse(size).orElseThrow(), "91", "H", season);
        ProductData product = new ProductData(ProductKind.TIRE, TireService.productName(brand, tire), brand,
                new BigDecimal(price), VAT_RATE, null, 0, null);
        return TenantContext.callAsTenant(shop.tenantId(),
                () -> catalog.create(product, tire, quantity, shop.ownerId()));
    }

    /** Dükkâna stok tutulan, lastik olmayan bir ürün ekler. */
    public long createOtherProduct(Shop shop, String name, String price, int quantity) {
        ProductData product = new ProductData(ProductKind.OTHER, name, null, new BigDecimal(price), VAT_RATE, null,
                0, null);
        return TenantContext.callAsTenant(shop.tenantId(),
                () -> catalog.create(product, null, quantity, shop.ownerId()));
    }

    /** Dükkâna bir hizmet ekler (stok tutulmaz). */
    public long createService(Shop shop, String name, String price) {
        ProductData product = new ProductData(ProductKind.SERVICE, name, null, new BigDecimal(price), VAT_RATE, null,
                0, null);
        return TenantContext.callAsTenant(shop.tenantId(), () -> catalog.create(product, null, 0, shop.ownerId()));
    }

    /**
     * Dükkânın çalışanının kaydettiği bir satış.
     *
     * @param customerId müşteri ya da {@code null} (perakende)
     * @param vehicleId araç ya da {@code null}
     */
    public long createSale(Shop shop, Long customerId, Long vehicleId, SalePayment payment, NewSale.Line... lines) {
        NewSale request = new NewSale(customerId, vehicleId, List.of(lines), payment, null, null);
        return TenantContext.callAsTenant(shop.tenantId(), () -> sales.create(request, shop.staffId()).saleId());
    }

    /**
     * Müşterinin borcuna karşı çalışanın aldığı nakit tahsilat.
     *
     * @param amount tutar (ör. "1000.50")
     * @return tahsilatın kimliği
     */
    public long collect(Shop shop, long customerId, String amount) {
        return collect(shop, customerId, amount, PaymentMethod.CASH);
    }

    public long collect(Shop shop, long customerId, String amount, PaymentMethod method) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> ledger.collect(customerId, method,
                new BigDecimal(amount), null, UUID.randomUUID(), shop.staffId()).paymentId());
    }

    /**
     * Çalışanın aldığı emanet: 4 kış lastiği, jantsız.
     *
     * @param shelfCode saklama biçiminde raf kodu (ör. "A-12")
     * @return emanetin kimliği
     */
    public long createStorage(Shop shop, long customerId, long vehicleId, String shelfCode) {
        StorageData data = new StorageData(shelfCode, "205/55 R16", "Lassa", Season.WINTER, 4, false, null, null);
        return TenantContext.callAsTenant(shop.tenantId(),
                () -> storages.checkIn(customerId, vehicleId, data, UUID.randomUUID(), shop.staffId()).storageId());
    }

    /** Emaneti çalışan teslim eder. */
    public void returnStorage(Shop shop, long storageId) {
        TenantContext.callAsTenant(shop.tenantId(), () -> storages.checkOut(storageId, shop.staffId()));
    }

    /** @param unitPrice KDV dahil birim fiyat (ör. "3250") */
    public static NewSale.Line line(long productId, int quantity, String unitPrice) {
        return new NewSale.Line(productId, quantity, new BigDecimal(unitPrice));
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
