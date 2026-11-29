package app.shop.web.sales;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.payment.Payment;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentRepository;
import app.shop.payment.PaymentService;
import app.shop.payment.PaymentStatus;
import app.shop.product.ProductService;
import app.shop.sale.NewSale;
import app.shop.sale.Sale;
import app.shop.sale.SaleItemRepository;
import app.shop.sale.SalePayment;
import app.shop.sale.SaleRepository;
import app.shop.sale.SaleService;
import app.shop.sale.SaleStatus;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A dükkânının kullanıcısı B dükkânının satışını, satış satırını ve tahsilatını göremez,
 * değiştiremez; kendi satışına B'nin müşterisini, aracını ya da ürününü bağlayamaz.
 * Ekranlarda (404), servislerde ve doğrudan veritabanında sınanır.
 */
class CrossTenantSaleTest extends IntegrationTest {

    private static final SalePayment CASH = new SalePayment.Paid(PaymentMethod.CASH);

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    SaleService sales;

    @Autowired
    SaleViews views;

    @Autowired
    PaymentService payments;

    @Autowired
    ProductService products;

    @Autowired
    SaleRepository saleRepository;

    @Autowired
    SaleItemRepository itemRepository;

    @Autowired
    PaymentRepository paymentRepository;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop a;
    Shop b;
    MockHttpSession ownerOfA;
    long tireOfA;
    long saleOfA;
    long tireOfB;
    long customerOfB;
    long vehicleOfB;
    /** B'nin satışı: Gizli Müşteri'ye 2 lastik, 1.000 TL'si peşin alınmış veresiye. */
    long saleOfB;

    @BeforeEach
    void twoShopsWithSales() throws Exception {
        a = fixtures.createShop();
        b = fixtures.createShop();
        ownerOfA = logins.asOwner(a);
        tireOfA = fixtures.createTire(a, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        saleOfA = fixtures.createSale(a, null, null, CASH, line(tireOfA, 1, "3250"));

        tireOfB = fixtures.createTire(b, "Gizlimarka", "Sirdesen", "205/55 R16", Season.WINTER, "9999", 7);
        customerOfB = fixtures.createCustomer(b, "Gizli Müşteri", "0533 444 55 66");
        vehicleOfB = fixtures.createVehicle(b, customerOfB, "06 GZL 06");
        saleOfB = fixtures.createSale(b, customerOfB, vehicleOfB,
                new SalePayment.Credit(new BigDecimal("1000"), PaymentMethod.CASH), line(tireOfB, 2, "9999"));
    }

    // --- Ekranlar ---

    @Test
    void otherShopsSalePages_are404_andTheSaleCannotBeCancelled() throws Exception {
        mvc.perform(get("/satislar/" + saleOfB).session(ownerOfA)).andExpect(status().isNotFound());
        mvc.perform(get("/satislar/" + saleOfB + "/iptal").session(ownerOfA)).andExpect(status().isNotFound());
        // Nedensiz istekte bile doğrulama iletisi değil 404 dönmeli.
        mvc.perform(post("/satislar/" + saleOfB + "/iptal").session(ownerOfA).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/satislar/" + saleOfB + "/iptal").session(ownerOfA).with(csrf()).param("reason", "Kaçak"))
                .andExpect(status().isNotFound());

        assertSaleOfBUntouched();
    }

    @Test
    void salesList_neverShowsOtherShopsSales() throws Exception {
        String page = mvc.perform(get("/satislar").session(ownerOfA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("href=\"/satislar/" + saleOfA + "\"").contains("3.250,00 TL");
        assertThat(page).doesNotContain("href=\"/satislar/" + saleOfB + "\"").doesNotContain("Gizli")
                .doesNotContain("06 GZL 06").doesNotContain("19.998,00");
    }

    @Test
    void newSale_cannotBeOpenedWithOtherShopsVehicleOrCustomer() throws Exception {
        mvc.perform(get("/satis/yeni").param("arac", Long.toString(vehicleOfB)).session(ownerOfA))
                .andExpect(status().isNotFound());
        mvc.perform(get("/satis/yeni").param("musteri", Long.toString(customerOfB)).session(ownerOfA))
                .andExpect(status().isNotFound());

        assertSaleOfBUntouched();
    }

    @Test
    void newSale_cannotUseOtherShopsProductCustomerOrVehicle() throws Exception {
        for (String op : new String[] { "add:" + tireOfB, "customer:" + customerOfB, "vehicle:" + vehicleOfB }) {
            mvc.perform(post("/satis/yeni/guncelle").session(ownerOfA).with(csrf()).param("op", op))
                    .andExpect(status().isNotFound());
        }
        // Formda taşınan kimlikler de sunucuda denetlenir.
        mvc.perform(post("/satis/yeni/guncelle").session(ownerOfA).with(csrf()).param("op", "recalc")
                        .param("lines[0].productId", Long.toString(tireOfB)).param("lines[0].quantity", "1")
                        .param("lines[0].unitPrice", "1"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/satis/yeni/guncelle").session(ownerOfA).with(csrf()).param("op", "recalc")
                        .param("customerId", Long.toString(customerOfB)))
                .andExpect(status().isNotFound());

        // Kayıt: B'nin ürünü, müşterisi ya da aracıyla satış yazılamaz.
        mvc.perform(saleOfAWith("lines[0].productId", tireOfB)).andExpect(status().isNotFound());
        mvc.perform(saleOfAWith("customerId", customerOfB)).andExpect(status().isNotFound());
        mvc.perform(saleOfAWith("vehicleId", vehicleOfB)).andExpect(status().isNotFound());

        assertThat(inShop(a, () -> saleRepository.findAll())).extracting(Sale::getId).containsExactly(saleOfA);
        assertThat(inShop(a, () -> products.get(tireOfA)).getQuantity()).isEqualTo(9);
        assertSaleOfBUntouched();
    }

    @Test
    void searchesOnTheNewSaleScreen_neverShowOtherShopsRecords() throws Exception {
        for (String query : new String[] { "sirdesen", "gizlimarka", "2055516", "" }) {
            String hits = mvc.perform(get("/satis/yeni/urunler").param("productQuery", query)
                            .header("HX-Request", "true").session(ownerOfA))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(hits).as(query).doesNotContain("Sirdesen").doesNotContain("add:" + tireOfB)
                    .doesNotContain("9.999,00");
        }
        for (String query : new String[] { "gizli", "06gzl", "0533 444", "" }) {
            String hits = mvc.perform(get("/satis/yeni/musteriler").param("customerQuery", query)
                            .header("HX-Request", "true").session(ownerOfA))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(hits).as(query).doesNotContain("Gizli").doesNotContain("06 GZL 06")
                    .doesNotContain("customer:" + customerOfB).doesNotContain("vehicle:" + vehicleOfB);
        }
    }

    // --- Servisler ve depolar ---

    @Test
    void services_treatOtherShopsSalesAsMissing() {
        assertThatThrownBy(() -> inShop(a, () -> sales.get(saleOfB))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> sales.items(saleOfB))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> sales.cancel(saleOfB, "Kaçak", a.ownerId())))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> views.detail(saleOfB))).isInstanceOf(NotFoundException.class);

        assertThat(inShop(a, () -> payments.forSale(saleOfB))).isEmpty();
        assertThat(inShop(a, () -> payments.forSales(List.of(saleOfA, saleOfB)))).containsOnlyKeys(saleOfA);
        assertThat(inShop(a, () -> saleRepository.findAll())).extracting(Sale::getId).containsExactly(saleOfA);
        assertThat(inShop(a, () -> itemRepository.findAll())).hasSize(1);
        assertThat(inShop(a, () -> itemRepository.findBySaleIdOrderByLineNo(saleOfB))).isEmpty();
        assertThat(inShop(a, () -> paymentRepository.findAll())).extracting(Payment::getSaleId).containsExactly(saleOfA);

        assertSaleOfBUntouched();
    }

    @Test
    void sale_cannotBeCreatedWithOtherShopsProductOrCustomer() {
        assertThatThrownBy(() -> fixtures.createSale(a, null, null, CASH, line(tireOfB, 1, "1")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> fixtures.createSale(a, customerOfB, null, CASH, line(tireOfA, 1, "3250")))
                .isInstanceOf(NotFoundException.class);
        // Araç bileşik yabancı anahtarla korunur: B'nin aracı A'nın satışına bağlanamaz.
        assertThatThrownBy(() -> fixtures.createSale(a, null, vehicleOfB, CASH, line(tireOfA, 1, "3250")))
                .hasStackTraceContaining("sale_vehicle_fkey");

        assertThat(inShop(a, () -> saleRepository.findAll())).hasSize(1);
        assertThat(inShop(a, () -> products.get(tireOfA)).getQuantity()).isEqualTo(9);
        assertThat(inShop(b, () -> products.get(tireOfB)).getQuantity()).isEqualTo(5);
        // Başarısız denemeler numara harcamaz.
        long next = fixtures.createSale(a, null, null, CASH, line(tireOfA, 1, "3250"));
        assertThat(inShop(a, () -> sales.get(next)).getSaleNo()).isEqualTo(2);
    }

    @Test
    void withoutShopContext_nothingIsVisible_evenToPlatform() {
        assertThat(saleRepository.findAll()).isEmpty();
        assertThat(itemRepository.findAll()).isEmpty();
        assertThat(paymentRepository.findAll()).isEmpty();
        assertThat(TenantContext.callAsPlatform(() -> saleRepository.findAll())).isEmpty();
        assertThat(TenantContext.callAsPlatform(() -> paymentRepository.findAll())).isEmpty();

        for (String table : new String[] { "sale", "sale_item", "payment", "tenant_counter" }) {
            assertThat(count(table)).as(table).isZero();
            Long seenByPlatform = TenantContext.callAsPlatform(() -> transaction.execute(s -> count(table)));
            assertThat(seenByPlatform).as(table).isZero();
        }
    }

    @Test
    void requestIdsAndSaleNumbers_areSeparatePerShop() {
        UUID requestId = UUID.randomUUID();
        NewSale inA = new NewSale(null, null, List.of(line(tireOfA, 1, "3250")), CASH, null, requestId);
        NewSale inB = new NewSale(null, null, List.of(line(tireOfB, 1, "9999")), CASH, null, requestId);

        SaleService.Created createdInA = inShop(a, () -> sales.create(inA, a.ownerId()));
        SaleService.Created createdInB = inShop(b, () -> sales.create(inB, b.ownerId()));

        assertThat(createdInA.duplicate()).isFalse();
        assertThat(createdInB.duplicate()).as("başka dükkânın istek kimliği bu dükkânın satışını engellememeli").isFalse();
        assertThat(inShop(a, () -> sales.findByRequestId(requestId))).contains(createdInA.saleId());
        assertThat(inShop(b, () -> sales.findByRequestId(requestId))).contains(createdInB.saleId());
        // Her dükkânın satış numarası kendi sırasını izler.
        assertThat(inShop(a, () -> sales.get(createdInA.saleId())).getSaleNo()).isEqualTo(2);
        assertThat(inShop(b, () -> sales.get(createdInB.saleId())).getSaleNo()).isEqualTo(2);
    }

    // --- Doğrudan veritabanı ---

    @Test
    void database_limitsRawSqlToTheCurrentShop() {
        for (String table : new String[] { "sale", "sale_item", "payment", "tenant_counter" }) {
            Long seenByA = inShopTx(a, () -> count(table));
            assertThat(seenByA).as(table).isEqualTo(1);
        }

        Integer cancelledSales = inShopTx(a, () -> jdbc.sql("""
                update sale set status = 'CANCELLED', cancelled_by = :user, cancelled_at = now(), cancel_reason = 'Kaçak'
                where id = :id
                """).param("user", a.ownerId()).param("id", saleOfB).update());
        assertThat(cancelledSales).isZero();
        Integer cancelledPayments = inShopTx(a, () -> jdbc.sql("""
                update payment set status = 'CANCELLED', cancelled_by = :user, cancelled_at = now()
                where sale_id = :id
                """).param("user", a.ownerId()).param("id", saleOfB).update());
        assertThat(cancelledPayments).isZero();
        Integer movedCounters = inShopTx(a, () -> jdbc.sql("update tenant_counter set last_value = 500").update());
        assertThat(movedCounters).as("yalnızca kendi sayacı").isEqualTo(1);

        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into sale (tenant_id, sale_no, total_gross, total_vat, created_by)
                values (:tenant, 900, 1, 0, :user)
                """).param("tenant", b.tenantId()).param("user", b.ownerId()).update()))
                .hasStackTraceContaining("row-level security");
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into payment (tenant_id, method, amount, created_by)
                values (:tenant, 'CASH', 1, :user)
                """).param("tenant", b.tenantId()).param("user", b.ownerId()).update()))
                .hasStackTraceContaining("row-level security");

        assertSaleOfBUntouched();
        // B'nin sayacı yerinde: sıradaki satışı 2 numarayı alır.
        long next = fixtures.createSale(b, null, null, CASH, line(tireOfB, 1, "9999"));
        assertThat(inShop(b, () -> sales.get(next)).getSaleNo()).isEqualTo(2);
    }

    @Test
    void database_refusesLinksToAnotherShopsRecords() {
        // Kendi dükkânım adına ama B'nin kayıtlarına bağlı satırlar: bileşik yabancı anahtarlar reddeder.
        String saleInsert = """
                insert into sale (tenant_id, sale_no, customer_id, vehicle_id, total_gross, total_vat, created_by)
                values (:tenant, 900, :customer, :vehicle, 1, 0, :user)
                """;
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(saleInsert).param("tenant", a.tenantId())
                .param("customer", customerOfB).param("vehicle", null).param("user", a.ownerId()).update()))
                .hasStackTraceContaining("sale_customer_fkey");
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(saleInsert).param("tenant", a.tenantId())
                .param("customer", null).param("vehicle", vehicleOfB).param("user", a.ownerId()).update()))
                .hasStackTraceContaining("sale_vehicle_fkey");
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(saleInsert).param("tenant", a.tenantId())
                .param("customer", null).param("vehicle", null).param("user", b.ownerId()).update()))
                .hasStackTraceContaining("sale_created_by_fkey");

        String itemInsert = """
                insert into sale_item (tenant_id, sale_id, line_no, product_id, description, quantity,
                                       unit_price_gross, vat_rate, line_total_gross, line_vat)
                values (:tenant, :sale, 9, :product, 'Sızan satır', 1, 10, 20, 10, 1.67)
                """;
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(itemInsert).param("tenant", a.tenantId())
                .param("sale", saleOfB).param("product", tireOfA).update()))
                .hasStackTraceContaining("sale_item_sale_fkey");
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(itemInsert).param("tenant", a.tenantId())
                .param("sale", saleOfA).param("product", tireOfB).update()))
                .hasStackTraceContaining("sale_item_product_fkey");

        String paymentInsert = """
                insert into payment (tenant_id, customer_id, sale_id, method, amount, created_by)
                values (:tenant, :customer, :sale, 'CASH', 1, :user)
                """;
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(paymentInsert).param("tenant", a.tenantId())
                .param("customer", null).param("sale", saleOfB).param("user", a.ownerId()).update()))
                .hasStackTraceContaining("payment_sale_fkey");
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(paymentInsert).param("tenant", a.tenantId())
                .param("customer", customerOfB).param("sale", saleOfA).param("user", a.ownerId()).update()))
                .hasStackTraceContaining("payment_customer_fkey");

        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into stock_movement (tenant_id, product_id, type, quantity, created_by, sale_id)
                values (:tenant, :product, 'SALE', -1, :user, :sale)
                """).param("tenant", a.tenantId()).param("product", tireOfA).param("user", a.ownerId())
                .param("sale", saleOfB).update()))
                .hasStackTraceContaining("stock_movement_sale_fkey");

        assertThat(inShop(a, () -> products.get(tireOfA)).getQuantity()).isEqualTo(9);
        assertSaleOfBUntouched();
    }

    // --- Yardımcılar ---

    /** A'nın kendi ürünüyle geçerli bir satış formu; verilen alan B'nin kaydını gösterir. */
    private MockHttpServletRequestBuilder saleOfAWith(String field, long idOfB) {
        MockHttpServletRequestBuilder request = post("/satis").session(ownerOfA).with(csrf())
                .param("requestId", UUID.randomUUID().toString()).param("payment", "CASH")
                .param("lines[0].quantity", "1").param("lines[0].unitPrice", "3.250");
        if (!field.equals("lines[0].productId")) {
            request.param("lines[0].productId", Long.toString(tireOfA));
        }
        return request.param(field, Long.toString(idOfB));
    }

    private void assertSaleOfBUntouched() {
        Sale sale = inShop(b, () -> sales.get(saleOfB));
        assertThat(sale.getStatus()).isEqualTo(SaleStatus.COMPLETED);
        assertThat(sale.getTotalGross()).isEqualByComparingTo("19998.00");
        assertThat(sale.getCancelledAt()).isNull();
        assertThat(inShop(b, () -> itemRepository.findBySaleIdOrderByLineNo(saleOfB))).hasSize(1);
        List<Payment> paymentsOfB = inShop(b, () -> paymentRepository.findBySaleIdOrderById(saleOfB));
        assertThat(paymentsOfB).extracting(Payment::getStatus).containsExactly(PaymentStatus.COMPLETED);
        assertThat(paymentsOfB.get(0).getAmount()).isEqualByComparingTo("1000.00");
    }

    private <T> T inShop(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

    private long count(String table) {
        return jdbc.sql("select count(*) from " + table).query(Long.class).single();
    }

}
