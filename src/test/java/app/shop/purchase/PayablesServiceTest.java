package app.shop.purchase;

import static app.shop.support.PurchaseFixtures.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.payment.PaymentMethod;
import app.shop.report.DailyReportService;
import app.shop.report.DayReport;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.PurchaseFixtures;
import app.shop.tenancy.TenantContext;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

/** Tedarikçiye borç, vade (en eski vadeden düşme), ödeme, ödeme iptali, ekstre ve kasa. */
class PayablesServiceTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Istanbul"));

    @Autowired
    PayablesService payables;

    @Autowired
    PurchaseService purchases;

    @Autowired
    DailyReportService reports;

    @Autowired
    Fixtures fixtures;

    @Autowired
    PurchaseFixtures purchaseFixtures;

    Shop shop;
    long supplier;
    long valve;

    @BeforeEach
    void shop() {
        shop = fixtures.createShop();
        supplier = purchaseFixtures.createSupplier(shop, "Lastik Dağıtım A.Ş.", 0);
        valve = fixtures.createOtherProduct(shop, "Subap", "25", 0);
    }

    /**
     * Elle hesap (bugün T):
     *
     * <pre>
     * A: 3.000, vade T−10 (geçti)
     * B: 5.000, vade T+3 (bu hafta)
     * C: 2.000, vade T+30
     * Ödeme 4.000 -> A kapanır (3.000), B'den 1.000 düşer.
     * Açık: B 4.000 (bu hafta), C 2.000. Toplam 6.000; vadesi geçen yok.
     * Sonra ödeme 1.000 iptal edilir -> B 5.000 açık kalır, toplam 7.000.
     * </pre>
     */
    @Test
    void paymentsCoverTheOldestDueFirst() {
        long a = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY.minusDays(40), TODAY.minusDays(10), item(valve, 1, "3000"));
        long b = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY.minusDays(20), TODAY.plusDays(3), item(valve, 1, "5000"));
        long c = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, TODAY.plusDays(30), item(valve, 1, "2000"));

        PayablesService.Overview before = inShop(() -> payables.overview(TODAY));
        assertThat(before.total()).isEqualByComparingTo("10000.00");
        assertThat(before.overdueTotal()).isEqualByComparingTo("3000.00");
        assertThat(before.overdueCount()).isEqualTo(1);
        assertThat(before.thisWeekTotal()).isEqualByComparingTo("5000.00");
        assertThat(before.open()).extracting(PayablesService.OpenItem::purchaseId).containsExactly(a, b, c);

        purchaseFixtures.pay(shop, supplier, "3000", PaymentMethod.TRANSFER);
        long second = purchaseFixtures.pay(shop, supplier, "1000", PaymentMethod.CASH);

        PayablesService.Overview after = inShop(() -> payables.overview(TODAY));
        assertThat(after.total()).isEqualByComparingTo("6000.00");
        assertThat(after.overdueCount()).isZero();
        assertThat(after.overdueTotal()).isZero();
        assertThat(after.thisWeekTotal()).isEqualByComparingTo("4000.00");
        assertThat(after.open()).extracting(PayablesService.OpenItem::purchaseId).containsExactly(b, c);
        assertThat(after.open().getFirst().remaining()).isEqualByComparingTo("4000.00");
        assertThat(after.balanceOf(supplier)).isEqualByComparingTo("6000.00");
        assertThat(after.nextDueOf(supplier)).isEqualTo(TODAY.plusDays(3));
        assertThat(inShop(() -> payables.openItems(supplier, TODAY))).hasSize(2);

        assertThat(inShop(() -> payables.cancelPayment(second, "Yanlış tutar", shop.ownerId()))).isTrue();
        assertThat(inShop(() -> payables.cancelPayment(second, "İkinci kez", shop.ownerId()))).isFalse();
        assertThat(inShop(() -> payables.balance(supplier))).isEqualByComparingTo("7000.00");
        assertThat(inShop(() -> payables.openItems(supplier, TODAY)).getFirst().remaining()).isEqualByComparingTo("5000.00");
    }

    @Test
    void paymentAbovePayable_isRefused_andRequestIdIsKept() {
        purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null, item(valve, 1, "1000"));

        assertThatThrownBy(() -> purchaseFixtures.pay(shop, supplier, "1000.01", PaymentMethod.CASH))
                .isInstanceOf(AmountExceedsPayableException.class)
                .satisfies(ex -> assertThat(((AmountExceedsPayableException) ex).payable()).isEqualByComparingTo("1000.00"));

        UUID requestId = UUID.randomUUID();
        PayablesService.Paid first = inShop(() -> payables.pay(supplier, PaymentMethod.CASH, new BigDecimal("400"),
                null, requestId, shop.ownerId()));
        PayablesService.Paid again = inShop(() -> payables.pay(supplier, PaymentMethod.CASH, new BigDecimal("400"),
                null, requestId, shop.ownerId()));
        assertThat(first.remainingPayable()).isEqualByComparingTo("600.00");
        assertThat(again.duplicate()).isTrue();
        assertThat(again.paymentId()).isEqualTo(first.paymentId());
        assertThat(inShop(() -> payables.balance(supplier))).isEqualByComparingTo("600.00");
    }

    @Test
    void paymentWithPurchase_isCancelledOnlyByCancellingThePurchase() {
        long purchase = purchaseFixtures.purchasePaid(shop, supplier, TODAY, PaymentMethod.CASH, item(valve, 2, "100"));
        long paymentId = inShop(() -> purchases.paymentWith(purchase)).orElseThrow().getId();

        assertThatThrownBy(() -> inShop(() -> payables.cancelPayment(paymentId, "x", shop.ownerId())))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void statement_runsTheBalance_newestFirst_andKeepsCancelledEntries() {
        long a = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY.minusDays(5), null, item(valve, 1, "1000"));
        long paid = purchaseFixtures.pay(shop, supplier, "300", PaymentMethod.TRANSFER);
        long b = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null, item(valve, 1, "500"));
        inShop(() -> purchases.cancel(b, "Yanlış girildi", shop.ownerId()));

        var statement = inShop(() -> payables.statement(supplier));

        assertThat(statement).extracting(PayablesService.Entry::id).containsExactly(b, paid, a);
        assertThat(statement.get(0).cancelled()).isTrue();
        assertThat(statement.get(0).balanceAfter()).isEqualByComparingTo("700.00");
        assertThat(statement.get(1).balanceAfter()).isEqualByComparingTo("700.00");
        assertThat(statement.get(2).balanceAfter()).isEqualByComparingTo("1000.00");
    }

    /** Kasa: tedarikçiye nakit ödeme o günün kasasından düşer; o gün iptal edilirse geri eklenir. */
    @Test
    void cashPaidToSuppliers_leavesTheTill() {
        purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null, item(valve, 1, "2000"));
        purchaseFixtures.pay(shop, supplier, "1500", PaymentMethod.CASH);
        long cancelled = purchaseFixtures.pay(shop, supplier, "200", PaymentMethod.CASH);
        inShop(() -> payables.cancelPayment(cancelled, "Yanlış", shop.ownerId()));
        purchaseFixtures.purchasePaid(shop, supplier, TODAY, PaymentMethod.CARD, item(valve, 1, "300"));

        DayReport today = inShop(() -> reports.today());

        assertThat(today.paidToSuppliers().cash()).isEqualByComparingTo("1700.00");
        assertThat(today.paidToSuppliers().card()).isEqualByComparingTo("300.00");
        assertThat(today.cancelledSupplierPayments().cash()).isEqualByComparingTo("200.00");
        assertThat(today.net().cash()).isEqualByComparingTo("-1500.00");
        assertThat(today.net().card()).isEqualByComparingTo("-300.00");
        assertThat(today.empty()).isFalse();
    }

    @Test
    void otherShopsPayments_cannotBeSeenOrCancelled() {
        Shop other = fixtures.createShop();
        long otherSupplier = purchaseFixtures.createSupplier(other, "Gizli Toptancı", 0);
        long otherValve = fixtures.createOtherProduct(other, "Gizli", "1", 0);
        purchaseFixtures.purchaseOnTerm(other, otherSupplier, TODAY, null, item(otherValve, 1, "500"));
        long otherPayment = purchaseFixtures.pay(other, otherSupplier, "100", PaymentMethod.CASH);

        assertThatThrownBy(() -> inShop(() -> payables.getPayment(otherPayment))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(() -> payables.cancelPayment(otherPayment, "x", shop.ownerId())))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> purchaseFixtures.pay(shop, otherSupplier, "10", PaymentMethod.CASH))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(() -> payables.statement(otherSupplier))).isInstanceOf(NotFoundException.class);
        assertThat(inShop(() -> reports.today()).paidToSuppliers().isZero()).isTrue();
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
