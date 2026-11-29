package app.shop.report;

import static app.shop.report.DailyReportService.ISTANBUL;
import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.function.Supplier;

import app.shop.ledger.LedgerService;
import app.shop.payment.PaymentMethod;
import app.shop.product.StockService;
import app.shop.report.OverviewService.MonthTotal;
import app.shop.report.OverviewService.SalesOverview;
import app.shop.report.OverviewService.SeasonCount;
import app.shop.report.OverviewService.StoredTires;
import app.shop.report.OverviewService.TopProduct;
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

/** Ana ekrandaki genel bakış: aylık satış, tahsilat, en çok satılanlar, emanetler. */
class OverviewServiceTest extends IntegrationTest {

    /** "Şu an": 15 Kasım 2026, 14:00 (İstanbul). */
    private static final ZonedDateTime NOW = istanbul(2026, 11, 15, 14, 0);

    @Autowired
    OverviewService overview;

    @Autowired
    SaleService sales;

    @Autowired
    LedgerService ledger;

    @Autowired
    StockService stock;

    @Autowired
    Fixtures fixtures;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop shop;
    long hasan;

    @BeforeEach
    void shop() {
        shop = fixtures.createShop();
        hasan = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
    }

    /**
     * Elle hesap (şu an 15 Kasım 14:00):
     *
     * <pre>
     * Kasım 2025 20'si        400  -> 12 aylık pencerenin dışında
     * Aralık 2025 5'i         700  -> pencerenin ilk ayı
     * 10 Ekim 10:00          3000  -> Ekim; geçen ayın aynı dönemi (1-15 Ekim 14:00) içinde
     * 31 Ekim 23:30          1000  -> Ekim (İstanbul saatiyle; UTC'de 20:30), aynı dönemin dışında
     * 1 Kasım 00:10           500  -> Kasım (UTC'de hâlâ 31 Ekim 21:10)
     * 10 Kasım 10:00         2000  -> Kasım
     * 12 Kasım 300 (iptal)         -> sayılmaz
     * 20 Kasım (şu andan sonra) 9999 -> sayılmaz
     *
     * Bu ay: 500 + 2000 = 2500, 2 satış. Geçen ayın aynı dönemi: 3000. Değişim: -%16,7 -> -%17.
     * Ekim: 4000.
     * </pre>
     */
    @Test
    void monthTotals_followIstanbulMonths_skipCancelledAndFutureSales() {
        insertSale(null, "400", istanbul(2025, 11, 20, 12, 0));
        insertSale(null, "700", istanbul(2025, 12, 5, 12, 0));
        insertSale(null, "3000", istanbul(2026, 10, 10, 10, 0));
        insertSale(null, "1000", istanbul(2026, 10, 31, 23, 30));
        insertSale(null, "500", istanbul(2026, 11, 1, 0, 10));
        insertSale(null, "2000", istanbul(2026, 11, 10, 10, 0));
        long cancelled = insertSale(null, "300", istanbul(2026, 11, 12, 9, 0));
        inShop(() -> sales.cancel(cancelled, "Yanlış girildi", shop.ownerId()));
        insertSale(null, "9999", istanbul(2026, 11, 20, 9, 0));

        SalesOverview result = inShop(() -> overview.sales(NOW));

        assertThat(result.month()).isEqualTo(YearMonth.of(2026, 11));
        assertThat(result.monthTotal()).isEqualByComparingTo("2500.00");
        assertThat(result.monthCount()).isEqualTo(2);
        assertThat(result.previousPeriod()).isEqualByComparingTo("3000.00");
        assertThat(result.changePercent()).isEqualTo(-17);

        assertThat(result.months()).hasSize(12);
        assertThat(result.months().getFirst()).isEqualTo(new MonthTotal(YearMonth.of(2025, 12), new BigDecimal("700.00")));
        assertThat(result.months().getLast()).isEqualTo(new MonthTotal(YearMonth.of(2026, 11), new BigDecimal("2500.00")));
        assertThat(result.months().get(10)).isEqualTo(new MonthTotal(YearMonth.of(2026, 10), new BigDecimal("4000.00")));
        assertThat(result.months().subList(1, 10)).allSatisfy(month -> assertThat(month.total()).isZero());
    }

    /** Satışta alınan ve borç tahsilatı; iptal edilen tahsilat ve başka ayın parası sayılmaz. */
    @Test
    void collected_isThisMonthsMoney_withSalesAndDebtCollections() {
        long octoberSale = insertSale(hasan, "1000", istanbul(2026, 10, 31, 23, 30));
        insertPayment(hasan, octoberSale, "CASH", "1000", istanbul(2026, 10, 31, 23, 30));
        long novemberSale = insertSale(hasan, "2000", istanbul(2026, 11, 10, 10, 0));
        insertPayment(hasan, novemberSale, "CARD", "1200", istanbul(2026, 11, 10, 10, 0));
        insertPayment(hasan, null, "CASH", "150", istanbul(2026, 11, 14, 16, 0));
        long wrong = insertPayment(hasan, null, "TRANSFER", "99", istanbul(2026, 11, 14, 17, 0));
        inShop(() -> ledger.cancelCollection(wrong, "Yanlış müşteri", shop.ownerId()));

        SalesOverview result = inShop(() -> overview.sales(NOW));

        assertThat(result.collected()).isEqualByComparingTo("1350.00");
    }

    @Test
    void noSalesLastMonth_meansNoPercentage_andAnEmptyShopIsAllZeros() {
        SalesOverview empty = inShop(() -> overview.sales(NOW));
        assertThat(empty.monthTotal()).isZero();
        assertThat(empty.monthCount()).isZero();
        assertThat(empty.changePercent()).isNull();
        assertThat(empty.collected()).isZero();
        assertThat(empty.months()).hasSize(12).allSatisfy(month -> assertThat(month.total()).isZero());

        insertSale(null, "500", istanbul(2026, 11, 2, 10, 0));
        assertThat(inShop(() -> overview.sales(NOW)).changePercent()).isNull();
    }

    @Test
    void changePercent_roundsHalfUp() {
        assertThat(OverviewService.changePercent(new BigDecimal("1125"), new BigDecimal("1000"))).isEqualTo(13);
        assertThat(OverviewService.changePercent(new BigDecimal("1000"), new BigDecimal("1000"))).isZero();
        assertThat(OverviewService.changePercent(BigDecimal.ZERO, new BigDecimal("1000"))).isEqualTo(-100);
        assertThat(OverviewService.changePercent(new BigDecimal("1000"), BigDecimal.ZERO)).isNull();
    }

    @Test
    void monthStart_isMidnightInIstanbul() {
        // 1 Kasım 00:00 İstanbul = 31 Ekim 21:00 UTC.
        assertThat(OverviewService.startOf(YearMonth.of(2026, 11))).isEqualTo(Instant.parse("2026-10-31T21:00:00Z"));
    }

    /**
     * Brüt kâr (bu ay, KDV dahil):
     *
     * <pre>
     * Lastik: 4 × 3250 = 13000, alış 2500 -> 13000 − 10000 = 3000
     * Balans (hizmet): 4 × 150 = 600, maliyet 0 -> 600
     * Subap: alış fiyatı bilinmiyor -> kâra katılmaz, 1 satır sayılır
     * İptal edilen satış (lastik 2 × 3250) -> sayılmaz
     * Toplam: 3600
     * </pre>
     *
     * Alış fiyatı sonradan değişse de satış anındaki maliyet kullanılır.
     */
    @Test
    void grossProfit_usesTheCostAtTheTimeOfSale_andSkipsUnknownCosts() {
        long snow = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 0);
        inShop(() -> stock.receive(snow, 10, new BigDecimal("2500"), null, shop.ownerId(), null));
        long valve = fixtures.createOtherProduct(shop, "Subap", "25", 100);
        long balance = fixtures.createService(shop, "Balans ayarı", "150");

        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH),
                line(snow, 4, "3250"), line(balance, 4, "150"), line(valve, 4, "25"));
        long cancelled = fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH),
                line(snow, 2, "3250"));
        inShop(() -> sales.cancel(cancelled, "İade", shop.ownerId()));
        // Sonraki alış daha pahalı: geçmiş satışın kârı değişmez.
        inShop(() -> stock.receive(snow, 5, new BigDecimal("3000"), null, shop.ownerId(), null));

        SalesOverview result = inShop(() -> overview.sales());

        assertThat(result.grossProfit()).isEqualByComparingTo("3600.00");
        assertThat(result.linesWithoutCost()).isEqualTo(1);
    }

    @Test
    void salesBeforeCostsWereRecorded_countAsUnknown() {
        insertSale(null, "500", istanbul(2026, 11, 2, 10, 0));

        SalesOverview result = inShop(() -> overview.sales(NOW));

        // Satırı olmayan (eski biçim) satış kâra katılmaz; kâr sıfır.
        assertThat(result.grossProfit()).isZero();
    }

    /** Hizmetler ve iptal edilen satışlar sayılmaz; adede göre sıralı, en çok 5. */
    @Test
    void topProducts_countGoodsSoldThisMonth() {
        long snow = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 20);
        long primacy = fixtures.createTire(shop, "Michelin", "Primacy 4", "205/55 R16", Season.SUMMER, "4100", 20);
        long valve = fixtures.createOtherProduct(shop, "Subap", "25", 100);
        long balance = fixtures.createService(shop, "Balans ayarı", "150");
        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH),
                line(snow, 4, "3250"), line(balance, 4, "150"), line(valve, 4, "25"));
        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CARD),
                line(primacy, 2, "4100"), line(valve, 1, "25"));
        long cancelled = fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH),
                line(primacy, 8, "4100"));
        inShop(() -> sales.cancel(cancelled, "İade", shop.ownerId()));

        assertThat(inShop(() -> overview.topProducts()))
                .extracting(TopProduct::productId, TopProduct::quantity)
                .containsExactly(tuple(valve, 5L), tuple(snow, 4L), tuple(primacy, 2L));
        assertThat(inShop(() -> overview.topProducts()).getFirst().name()).isEqualTo("Subap");
    }

    @Test
    void storedTires_countSetsOnTheShelf_bySeason() {
        long car = fixtures.createVehicle(shop, hasan, fixtures.nextPlate());
        fixtures.createStorage(shop, hasan, car, "A-1");
        fixtures.createStorage(shop, hasan, car, "A-2");
        long returned = fixtures.createStorage(shop, hasan, car, "A-3");
        fixtures.returnStorage(shop, returned);

        StoredTires stored = inShop(() -> overview.storedTires());

        assertThat(stored.total()).isEqualTo(2);
        assertThat(stored.bySeason()).extracting(SeasonCount::season)
                .containsExactly(Season.SUMMER, Season.WINTER, Season.ALL_SEASON);
        assertThat(stored.bySeason().stream().mapToLong(SeasonCount::count).sum()).isEqualTo(2);
    }

    @Test
    void otherShopsData_isNotCounted() {
        Shop other = fixtures.createShop();
        long otherCustomer = fixtures.createCustomer(other, "Gizli Müşteri");
        long otherTire = fixtures.createTire(other, "Gizli", "Desen", "195/65 R15", Season.SUMMER, "2000", 10);
        fixtures.createSale(other, otherCustomer, null, new SalePayment.Paid(PaymentMethod.CASH),
                line(otherTire, 3, "2000"));
        long otherCar = fixtures.createVehicle(other, otherCustomer, fixtures.nextPlate());
        fixtures.createStorage(other, otherCustomer, otherCar, "GIZLI-1");

        SalesOverview result = inShop(() -> overview.sales());
        assertThat(result.monthTotal()).isZero();
        assertThat(result.collected()).isZero();
        assertThat(inShop(() -> overview.topProducts())).isEmpty();
        assertThat(inShop(() -> overview.storedTires()).total()).isZero();
    }

    private static ZonedDateTime istanbul(int year, int month, int day, int hour, int minute) {
        return LocalDateTime.of(year, month, day, hour, minute).atZone(ISTANBUL);
    }

    /** Geçmiş zamanlı satış: uygulama created_at sütununu güncelleyemez, bu yüzden eklerken verilir. */
    private long insertSale(Long customerId, String total, ZonedDateTime createdAt) {
        return inShopTx(() -> jdbc.sql("""
                insert into sale (tenant_id, sale_no, customer_id, total_gross, total_vat, created_by, created_at)
                values (:tenant, app_next_counter('SALE_NO'), :customer, :total, 0, :user, :createdAt)
                returning id
                """).param("tenant", shop.tenantId()).param("customer", customerId)
                .param("total", new BigDecimal(total)).param("user", shop.staffId())
                .param("createdAt", createdAt.toInstant().atOffset(ZoneOffset.UTC))
                .query(Long.class).single());
    }

    private long insertPayment(Long customerId, Long saleId, String method, String amount, ZonedDateTime paidAt) {
        return inShopTx(() -> jdbc.sql("""
                insert into payment (tenant_id, customer_id, sale_id, method, amount, paid_at, created_by)
                values (:tenant, :customer, :sale, :method, :amount, :paidAt, :user)
                returning id
                """).param("tenant", shop.tenantId()).param("customer", customerId).param("sale", saleId)
                .param("method", method).param("amount", new BigDecimal(amount))
                .param("paidAt", paidAt.toInstant().atOffset(ZoneOffset.UTC)).param("user", shop.staffId())
                .query(Long.class).single());
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
