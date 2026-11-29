package app.shop.tenancy;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import app.shop.customer.CustomerData;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.ledger.LedgerService;
import app.shop.payment.PaymentMethod;
import app.shop.report.DailyReportService;
import app.shop.payment.PaymentService;
import app.shop.product.ProductData;
import app.shop.product.ProductKind;
import app.shop.product.ProductService;
import app.shop.product.StockService;
import app.shop.sale.NewSale;
import app.shop.sale.SalePayment;
import app.shop.sale.SaleService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.SqlRecorder;
import app.shop.tire.Season;
import app.shop.tire.TireData;
import app.shop.tire.TireService;
import app.shop.tire.TireSize;
import app.shop.tirehotel.StorageData;
import app.shop.tirehotel.StorageStatus;
import app.shop.tirehotel.TireStorageService;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleService;
import app.shop.web.customers.CustomerDirectory;
import app.shop.web.sales.SaleCheckout;
import app.shop.web.sales.SaleViews;
import app.shop.web.stock.StockCatalog;
import app.shop.web.stock.StockQuery;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

/**
 * Kiracı ayrımının birinci katmanı: uygulamanın iş tablolarına gönderdiği her sorgu
 * {@code tenant_id} koşulu taşır. RLS'den bağımsız sınanır; RLS kapansa bile uygulama
 * başka dükkânın satırını istemez.
 */
class TenantFilterSqlTest extends IntegrationTest {

    /** İş verisi tutan tablolar. Yeni bir iş tablosu eklendiğinde buraya da eklenir. */
    private static final String BUSINESS_TABLES = "customer|vehicle|product|tire_spec|stock_movement"
            + "|sale|sale_item|payment|tenant_counter|tire_storage";
    private static final Pattern TABLE_REFERENCE = Pattern
            .compile("\\b(?:from|join)\\s+(?:" + BUSINESS_TABLES + ")\\b");
    private static final Pattern BUSINESS_TABLE = Pattern.compile("\\b(?:" + BUSINESS_TABLES + ")\\b");
    private static final Pattern TENANT_PREDICATE = Pattern.compile("\\btenant_id\\s*=\\s*\\?");

    @Autowired
    CustomerService customers;

    @Autowired
    VehicleService vehicles;

    @Autowired
    CustomerDirectory directory;

    @Autowired
    StockCatalog catalog;

    @Autowired
    ProductService products;

    @Autowired
    TireService tires;

    @Autowired
    StockService stock;

    @Autowired
    SaleService sales;

    @Autowired
    SaleCheckout checkout;

    @Autowired
    SaleViews saleViews;

    @Autowired
    PaymentService payments;

    @Autowired
    LedgerService ledger;

    @Autowired
    TireStorageService storages;

    @Autowired
    DailyReportService reports;

    @Autowired
    Fixtures fixtures;

    @Autowired
    SqlRecorder sql;

    @Test
    void everyStatementOnBusinessTables_isLimitedToTheTenant() {
        Shop shop = fixtures.createShop();

        List<String> statements = sql.record(() -> TenantContext.runAsTenant(shop.tenantId(), () -> {
            long first = directory.register(
                    new CustomerData("Hasan Öztürk", "5321112233", CustomerType.INDIVIDUAL, null, null),
                    new VehicleData("34ABC123", "beyaz kamyonet", null, null));
            long second = customers.create(new CustomerData("Yeni Sahip", null, CustomerType.COMMERCIAL, "1234567890", null));
            long vehicleId = vehicles.findByPlate("34 abc 123").orElseThrow().getId();

            customers.get(first);
            customers.findByPhone("5321112233");
            customers.update(first, new CustomerData("Hasan Öztürk (oğlu)", null, CustomerType.INDIVIDUAL, null, "not"));
            vehicles.get(vehicleId);
            vehicles.listForCustomer(first);
            vehicles.update(vehicleId, new VehicleData("34ABD124", null, "205/55 R16", null));
            vehicles.transfer(vehicleId, second);
            vehicles.add(second, new VehicleData("34KL4567", null, null, null));
            directory.search("");
            directory.search("hasan");
            directory.search("0532 111");
            directory.search("34 abd");

            // Stok: ürün, lastik bilgisi ve hareketler
            long tire = catalog.create(
                    new ProductData(ProductKind.TIRE, "Lassa Snoways 4 205/55 R16 91H", "Lassa",
                            new BigDecimal("3250"), new BigDecimal("20"), null, 4, "A1"),
                    new TireData("Snoways 4", TireSize.parse("205/55 R16").orElseThrow(), "91", "H", Season.WINTER),
                    10, shop.ownerId());
            long service = catalog.create(new ProductData(ProductKind.SERVICE, "Balans", null,
                    new BigDecimal("150"), new BigDecimal("20"), null, 0, null), null, 0, shop.ownerId());
            products.get(tire);
            tires.find(tire);
            stock.receive(tire, 4, new BigDecimal("2700"), "not", shop.ownerId());
            // Tekrar koruması sorguları (istek kimliğiyle arama) da kiracıyla sınırlı olmalı.
            UUID requestId = UUID.randomUUID();
            stock.receive(tire, 1, null, null, shop.ownerId(), requestId);
            stock.receive(tire, 1, null, null, shop.ownerId(), requestId);
            catalog.create(new ProductData(ProductKind.OTHER, "Subap", null, new BigDecimal("25"),
                    new BigDecimal("20"), null, 0, null), null, 3, shop.ownerId(), requestId);
            catalog.create(new ProductData(ProductKind.OTHER, "Subap", null, new BigDecimal("25"),
                    new BigDecimal("20"), null, 0, null), null, 3, shop.ownerId(), requestId);
            stock.adjustTo(tire, 9, "Sayım", shop.ownerId());
            stock.history(tire, 10);
            catalog.update(tire,
                    new ProductData(ProductKind.TIRE, "Lassa Snoways 5 215/60 R17 96V", "Lassa",
                            new BigDecimal("3900"), new BigDecimal("20"), null, 2, "B2"),
                    new TireData("Snoways 5", TireSize.parse("215/60 R17").orElseThrow(), "96", "V", Season.WINTER),
                    true);
            products.get(service);
            for (String text : new String[] { "", "2055516", "2156017 kış lassa", "balans", "yaz" }) {
                catalog.search(new StockCatalog.Criteria(StockQuery.parse(text), null, null, false, false));
            }
            catalog.search(new StockCatalog.Criteria(StockQuery.parse(""), ProductKind.TIRE, Season.WINTER, true, true));

            // Satış: satış, satırlar, tahsilat, satış hareketi, iptal ve ekran sorguları
            UUID saleRequest = UUID.randomUUID();
            List<NewSale.Line> lines = List.of(new NewSale.Line(tire, 2, new BigDecimal("3900")),
                    new NewSale.Line(service, 1, new BigDecimal("150")));
            long paidSale = sales.create(new NewSale(first, null, lines, new SalePayment.Paid(PaymentMethod.CASH),
                    "not", saleRequest), shop.ownerId()).saleId();
            // Tekrar koruması sorgusu
            sales.create(new NewSale(first, null, lines, new SalePayment.Paid(PaymentMethod.CASH), "not", saleRequest),
                    shop.ownerId());
            long creditSale = checkout.register(new SaleCheckout.Checkout(null, vehicleId, null, lines,
                    new SalePayment.Credit(new BigDecimal("1000"), PaymentMethod.CARD), null, UUID.randomUUID()),
                    shop.ownerId()).saleId();
            checkout.register(new SaleCheckout.Checkout(null, null,
                    new SaleCheckout.NewCustomer(
                            new CustomerData("Satışla Gelen", "5339998877", CustomerType.INDIVIDUAL, null, null),
                            new VehicleData("35SAT35", null, null, null)),
                    lines, new SalePayment.Credit(BigDecimal.ZERO, null), null, UUID.randomUUID()), shop.ownerId());
            sales.get(paidSale);
            sales.items(paidSale);
            sales.findByRequestId(saleRequest);
            payments.forSale(paidSale);
            payments.forSales(List.of(paidSale, creditSale));
            saleViews.detail(creditSale);
            saleViews.between(Instant.now().minus(1, ChronoUnit.DAYS), Instant.now().plus(1, ChronoUnit.DAYS));
            sales.cancel(paidSale, "Müşteri vazgeçti", shop.ownerId());
            sales.cancel(paidSale, "İkinci kez", shop.ownerId());
            saleViews.detail(paidSale);

            // Veresiye (ikinci müşterinin veresiye borcu var): bakiye, borçlular, ekstre, tahsilat ve iptali (müşteri kilidi dahil)
            UUID collectionRequest = UUID.randomUUID();
            long collection = ledger.collect(second, PaymentMethod.CASH, new BigDecimal("100"), "not",
                    collectionRequest, shop.ownerId()).paymentId();
            ledger.collect(second, PaymentMethod.CASH, new BigDecimal("100"), "not", collectionRequest, shop.ownerId());
            ledger.balance(second);
            ledger.debtors();
            ledger.statement(second, 1);
            ledger.statement(second, LedgerService.STATEMENT_LIMIT);
            ledger.cancelCollection(collection, "Yanlış girildi", shop.ownerId());
            payments.findByRequestId(collectionRequest);

            // Lastik oteli: emanet, tekrar koruması, düzeltme, arama, etiket, teslim
            long storageVehicle = vehicles.findByPlate("34KL4567").orElseThrow().getId();
            UUID storageRequest = UUID.randomUUID();
            StorageData storageData = new StorageData("A-1", "205/55 R16", "Lassa", Season.WINTER, 4, false, null, null);
            long storage = storages.checkIn(second, storageVehicle, storageData, storageRequest, shop.ownerId())
                    .storageId();
            storages.checkIn(second, storageVehicle, storageData, storageRequest, shop.ownerId());
            storages.update(storage, storageData);
            for (String text : new String[] { "", "34kl", "a-1", "yeni sahip" }) {
                storages.search(StorageStatus.STORED, text, 50);
            }
            storages.storedForCustomer(second);
            storages.storedOnShelf("A-1");
            storages.findByLabelToken(storages.get(storage).getLabelToken());
            storages.checkOut(storage, shop.ownerId());
            storages.search(StorageStatus.RETURNED, "", 50);

            // Gün sonu ve ana ekran özeti
            reports.today();
            reports.forDay(java.time.LocalDate.now().minusDays(1));
        }));

        List<String> onBusinessTables = statements.stream()
                .map(statement -> statement.toLowerCase(Locale.ROOT))
                .filter(statement -> BUSINESS_TABLE.matcher(statement).find())
                .toList();

        // Kayıt yöntemi beklenen sorguları gerçekten yakalamış olmalı.
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into customer"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into vehicle"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update customer"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update vehicle"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("exists(select"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into product"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into tire_spec"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into stock_movement"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update product"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update tire_spec"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("from tire_spec"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("from stock_movement"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into sale "));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into sale_item"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into payment"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update sale "));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update payment"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("from sale "));
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("from sale_item"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("from payment"));
        // İptaldeki kilitli okuma da kiracıyla sınırlı olmalı (aşağıdaki genel denetimden geçer).
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("from sale ") && statement.contains("for "));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into tire_storage"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update tire_storage"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("from tire_storage"));
        assertThat(onBusinessTables).hasSizeGreaterThan(70);

        for (String statement : onBusinessTables) {
            if (statement.startsWith("insert")) {
                assertThat(statement).as("eklemede tenant_id yazılmalı").contains("tenant_id");
            } else if (statement.startsWith("update")) {
                assertThat(statement).as("güncelleme kiracıyla sınırlı olmalı")
                        .containsPattern("where (?:id|product_id)=\\? and tenant_id=");
            } else {
                long tables = TABLE_REFERENCE.matcher(statement).results().count();
                long predicates = TENANT_PREDICATE.matcher(statement).results().count();
                assertThat(tables).as("sorguda iş tablosu olmalı: %s", statement).isPositive();
                assertThat(predicates).as("her iş tablosu için tenant_id koşulu olmalı: %s", statement)
                        .isGreaterThanOrEqualTo(tables);
            }
        }
    }

}
