package app.shop.report;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.function.Supplier;

import app.shop.ledger.LedgerService;
import app.shop.payment.PaymentMethod;
import app.shop.sale.SalePayment;
import app.shop.sale.SaleService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gün sonu, "olay günü" mantığıyla: bir günün raporu o gün olanları gösterir ve sonradan
 * değişmez. Tutarlar elle hesaplanmış senaryoyla kuruşu kuruşuna karşılaştırılır.
 */
class DailyReportServiceTest extends IntegrationTest {

    private static final SalePayment CASH = new SalePayment.Paid(PaymentMethod.CASH);
    private static final SalePayment CARD = new SalePayment.Paid(PaymentMethod.CARD);
    private static final SalePayment TRANSFER = new SalePayment.Paid(PaymentMethod.TRANSFER);
    private static final SalePayment CREDIT = new SalePayment.Credit(BigDecimal.ZERO, null);

    @Autowired
    DailyReportService reports;

    @Autowired
    SaleService sales;

    @Autowired
    LedgerService ledger;

    @Autowired
    Fixtures fixtures;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop shop;
    long hasan;
    /** Lastik: 3.250,00 TL, stokta 20. */
    long tire;
    /** Hizmet: 150,00 TL. */
    long service;

    @BeforeEach
    void shop() {
        shop = fixtures.createShop();
        hasan = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 20);
        service = fixtures.createService(shop, "Balans ayarı", "150");
    }

    /**
     * Elle hesap (bugün):
     *
     * <pre>
     * S1 nakit   2 × 3.250,00 = 6.500,00   nakit 6.500,00
     * S2 kart    1 ×   150,00 =   150,00   kart 150,00
     * S3 havale  1 × 3.000,00 = 3.000,00   havale 3.000,00
     * S4 veresiye 1 × 3.250,00, 1.000,00 nakit alındı     -> veresiye 2.250,00
     * S5 veresiye 2 × 150,00 = 300,00, hiç alınmadı       -> veresiye 300,00
     * S6 nakit   1 × 150,00, aynı gün iptal (150 nakit geri verildi)
     * Y  dün yapılan 1.000,00 kartlı satış, bugün iptal (1.000 kart geri verildi)
     * T1 borç tahsilatı 500,00 havale
     * T2 borç tahsilatı 200,00 nakit, bugün iptal
     *
     * Satış: 6 adet, 13.350,00 (S6 iptal edilse de bugünün satışıdır)
     * Satışla alınan: nakit 6.500 + 1.000 + 150 = 7.650,00; kart 150,00; havale 3.000,00
     * Borç tahsilatı: nakit 200,00; havale 500,00
     * Açılan veresiye: 13.350,00 − 10.800,00 = 2.550,00
     * İptaller: 2 satış (S6, Y), 1.150,00; geri verilen nakit 150 + 200, kart 1.000
     * Kasa: nakit 7.850 − 350 = 7.500,00; kart 150 − 1.000 = −850,00; havale 3.500,00; toplam 10.150,00
     * Dün: 1 satış 1.000,00, kart 1.000,00; bugünkü iptal dünü değiştirmez.
     * </pre>
     */
    @Test
    void dayReport_matchesTheHandCalculatedDay_andYesterdayDoesNotChange() {
        LocalDate today = LocalDate.now(DailyReportService.ISTANBUL);
        LocalDate yesterday = today.minusDays(1);
        Instant yesterdayNoon = yesterday.atTime(12, 0).atZone(DailyReportService.ISTANBUL).toInstant();
        long saleY = insertSale(hasan, "1000.00", "166.67", yesterdayNoon);
        insertPayment(hasan, saleY, "CARD", "1000.00", yesterdayNoon);
        DayReport yesterdayBefore = inShop(() -> reports.forDay(yesterday));

        fixtures.createSale(shop, null, null, CASH, line(tire, 2, "3250"));
        fixtures.createSale(shop, null, null, CARD, line(service, 1, "150"));
        fixtures.createSale(shop, null, null, TRANSFER, line(tire, 1, "3000"));
        fixtures.createSale(shop, hasan, null, new SalePayment.Credit(new BigDecimal("1000"), PaymentMethod.CASH),
                line(tire, 1, "3250"));
        fixtures.createSale(shop, hasan, null, CREDIT, line(service, 2, "150"));
        long s6 = fixtures.createSale(shop, null, null, CASH, line(service, 1, "150"));
        inShop(() -> sales.cancel(s6, "Yanlış girildi", shop.ownerId()));
        inShop(() -> sales.cancel(saleY, "İade", shop.ownerId()));
        fixtures.collect(shop, hasan, "500", PaymentMethod.TRANSFER);
        long t2 = fixtures.collect(shop, hasan, "200", PaymentMethod.CASH);
        inShop(() -> ledger.cancelCollection(t2, "Yanlış müşteri", shop.ownerId()));

        DayReport report = inShop(() -> reports.forDay(today));

        assertThat(report.day()).isEqualTo(today);
        assertThat(report.saleCount()).isEqualTo(6);
        assertThat(report.salesTotal()).isEqualByComparingTo("13350.00");
        assertAmounts(report.receivedWithSales(), "7650.00", "150.00", "3000.00");
        assertAmounts(report.receivedCollections(), "200.00", "0.00", "500.00");
        assertThat(report.creditOpened()).isEqualByComparingTo("2550.00");
        assertThat(report.cancelledSaleCount()).isEqualTo(2);
        assertThat(report.cancelledSalesTotal()).isEqualByComparingTo("1150.00");
        assertAmounts(report.refundedWithSales(), "150.00", "1000.00", "0.00");
        assertAmounts(report.cancelledCollections(), "200.00", "0.00", "0.00");
        assertAmounts(report.net(), "7500.00", "-850.00", "3500.00");
        assertThat(report.net().total()).isEqualByComparingTo("10150.00");
        assertThat(report.empty()).isFalse();
        // Ölçek her kalemde 2 ondalık (ekranda kuruş).
        assertThat(report.salesTotal().scale()).isEqualTo(2);
        assertThat(report.net().cash().scale()).isEqualTo(2);

        // Dünün raporu bugünkü iptalden etkilenmez.
        DayReport yesterdayAfter = inShop(() -> reports.forDay(yesterday));
        assertThat(yesterdayAfter).isEqualTo(yesterdayBefore);
        assertThat(yesterdayAfter.saleCount()).isEqualTo(1);
        assertThat(yesterdayAfter.salesTotal()).isEqualByComparingTo("1000.00");
        assertAmounts(yesterdayAfter.receivedWithSales(), "0.00", "1000.00", "0.00");
        assertThat(yesterdayAfter.creditOpened()).isEqualByComparingTo("0.00");
        assertThat(yesterdayAfter.cancelledSaleCount()).isZero();
        assertAmounts(yesterdayAfter.net(), "0.00", "1000.00", "0.00");

        // Ana ekran özeti bugünün raporudur.
        assertThat(inShop(() -> reports.today())).isEqualTo(report);
    }

    @Test
    void dayBoundary_isMidnightInIstanbul() {
        // 10 Ocak 20:59:59 UTC İstanbul'da 23:59:59; 21:00 UTC İstanbul'da 11 Ocak 00:00.
        Instant lastSecond = OffsetDateTime.parse("2026-01-10T20:59:59Z").toInstant();
        Instant midnight = OffsetDateTime.parse("2026-01-10T21:00:00Z").toInstant();
        long late = insertSale(null, "100.00", "16.67", lastSecond);
        insertPayment(null, late, "CASH", "100.00", lastSecond);
        long early = insertSale(null, "250.00", "41.67", midnight);
        insertPayment(null, early, "CARD", "250.00", midnight);

        DayReport tenth = inShop(() -> reports.forDay(LocalDate.of(2026, 1, 10)));
        DayReport eleventh = inShop(() -> reports.forDay(LocalDate.of(2026, 1, 11)));

        assertThat(tenth.saleCount()).isEqualTo(1);
        assertThat(tenth.salesTotal()).isEqualByComparingTo("100.00");
        assertAmounts(tenth.net(), "100.00", "0.00", "0.00");
        assertThat(eleventh.saleCount()).isEqualTo(1);
        assertThat(eleventh.salesTotal()).isEqualByComparingTo("250.00");
        assertAmounts(eleventh.net(), "0.00", "250.00", "0.00");
    }

    @Test
    void emptyDay_hasZeros() {
        DayReport report = inShop(() -> reports.forDay(LocalDate.of(2026, 1, 1)));

        assertThat(report.empty()).isTrue();
        assertThat(report.saleCount()).isZero();
        assertThat(report.salesTotal()).isEqualByComparingTo("0");
        assertThat(report.creditOpened()).isEqualByComparingTo("0");
        assertThat(report.net().isZero()).isTrue();
    }

    @Test
    void otherShopsSalesAndPayments_areLeftOut() {
        Shop other = fixtures.createShop();
        long otherService = fixtures.createService(other, "Gizli hizmet", "9999");
        long otherCustomer = fixtures.createCustomer(other, "Gizli Müşteri");
        fixtures.createSale(other, null, null, CASH, line(otherService, 1, "9999"));
        fixtures.createSale(other, otherCustomer, null, CREDIT, line(otherService, 1, "9999"));
        fixtures.collect(other, otherCustomer, "500");
        fixtures.createSale(shop, null, null, CARD, line(service, 1, "150"));

        DayReport report = inShop(() -> reports.today());

        assertThat(report.saleCount()).isEqualTo(1);
        assertThat(report.salesTotal()).isEqualByComparingTo("150.00");
        assertAmounts(report.net(), "0.00", "150.00", "0.00");
        assertThat(report.creditOpened()).isEqualByComparingTo("0.00");
        // Dükkân bağlamı olmadan hiçbir şey görünmez (RLS).
        DayReport noContext = transaction.execute(status -> reports.today());
        assertThat(noContext.empty()).isTrue();
    }

    // --- Yardımcılar ---

    private static void assertAmounts(MethodAmounts amounts, String cash, String card, String transfer) {
        assertThat(amounts.cash()).as("nakit").isEqualByComparingTo(cash);
        assertThat(amounts.card()).as("kart").isEqualByComparingTo(card);
        assertThat(amounts.transfer()).as("havale").isEqualByComparingTo(transfer);
    }

    /** Geçmiş zamanlı satış: uygulama created_at sütununu güncelleyemez, bu yüzden eklerken verilir. */
    private long insertSale(Long customerId, String total, String vat, Instant createdAt) {
        return inShopTx(() -> jdbc.sql("""
                insert into sale (tenant_id, sale_no, customer_id, total_gross, total_vat, created_by, created_at)
                values (:tenant, app_next_counter('SALE_NO'), :customer, :total, :vat, :user, :createdAt)
                returning id
                """).param("tenant", shop.tenantId()).param("customer", customerId)
                .param("total", new BigDecimal(total)).param("vat", new BigDecimal(vat))
                .param("user", shop.staffId()).param("createdAt", createdAt.atOffset(java.time.ZoneOffset.UTC))
                .query(Long.class).single());
    }

    private void insertPayment(Long customerId, long saleId, String method, String amount, Instant paidAt) {
        inShopTx(() -> jdbc.sql("""
                insert into payment (tenant_id, customer_id, sale_id, method, amount, paid_at, created_by)
                values (:tenant, :customer, :sale, :method, :amount, :paidAt, :user)
                """).param("tenant", shop.tenantId()).param("customer", customerId).param("sale", saleId)
                .param("method", method).param("amount", new BigDecimal(amount))
                .param("paidAt", paidAt.atOffset(java.time.ZoneOffset.UTC)).param("user", shop.staffId())
                .update());
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
