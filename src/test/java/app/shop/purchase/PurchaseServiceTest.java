package app.shop.purchase;

import static app.shop.support.PurchaseFixtures.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentStatus;
import app.shop.product.Product;
import app.shop.product.ProductService;
import app.shop.product.StockMovementType;
import app.shop.product.StockService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.PurchaseFixtures;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

/** Alış faturası: stok girişi, alış fiyatı, vade, peşin ödeme, iptal, tekrar koruması. */
class PurchaseServiceTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Istanbul"));

    @Autowired
    PurchaseService purchases;

    @Autowired
    PayablesService payables;

    @Autowired
    ProductService products;

    @Autowired
    StockService stock;

    @Autowired
    SupplierPaymentRepository supplierPayments;

    @Autowired
    Fixtures fixtures;

    @Autowired
    PurchaseFixtures purchaseFixtures;

    Shop shop;
    long supplier;
    /** Lastik: satış 3.250, stokta 2. */
    long tire;
    long valve;

    @BeforeEach
    void shop() {
        shop = fixtures.createShop();
        supplier = purchaseFixtures.createSupplier(shop, "Lastik Dağıtım A.Ş.", 90);
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 2);
        valve = fixtures.createOtherProduct(shop, "Subap", "25", 100);
    }

    @Test
    void purchaseOnTerm_addsStock_setsPurchasePrice_andOwesTheSupplier() {
        long id = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY.minusDays(3), null,
                item(tire, 4, "2500"), item(valve, 50, "8"));

        Purchase purchase = inShop(() -> purchases.get(id));
        // 4 × 2.500 + 50 × 8 = 10.400; KDV %20 dahil: 10.000/6 = 1.666,67 + 400/6 = 66,67.
        assertThat(purchase.getTotalGross()).isEqualByComparingTo("10400.00");
        assertThat(purchase.getTotalVat()).isEqualByComparingTo("1733.34");
        assertThat(purchase.getPurchaseNo()).isEqualTo(1);
        // Vade: fatura tarihi + tedarikçinin 90 günü.
        assertThat(purchase.getDueDate()).isEqualTo(TODAY.minusDays(3).plusDays(90));

        Product product = inShop(() -> products.get(tire));
        assertThat(product.getQuantity()).isEqualTo(6);
        assertThat(product.getPurchasePriceGross()).isEqualByComparingTo("2500.00");
        assertThat(inShop(() -> stock.history(tire, 10)).getFirst())
                .satisfies(movement -> {
                    assertThat(movement.getType()).isEqualTo(StockMovementType.PURCHASE);
                    assertThat(movement.getPurchaseId()).isEqualTo(id);
                    assertThat(movement.getQuantity()).isEqualTo(4);
                });
        assertThat(inShop(() -> payables.balance(supplier))).isEqualByComparingTo("10400.00");
        assertThat(inShop(() -> purchases.items(id))).extracting(PurchaseItem::getDescription)
                .containsExactly("Lassa Snoways 4 205/55 R16 91H", "Subap");
    }

    @Test
    void explicitDueDate_isKept_andNumbersAreSequential() {
        long first = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, TODAY.plusDays(30), item(valve, 1, "8"));
        long second = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null, item(valve, 1, "8"));

        assertThat(inShop(() -> purchases.get(first)).getDueDate()).isEqualTo(TODAY.plusDays(30));
        assertThat(inShop(() -> purchases.get(second)).getPurchaseNo()).isEqualTo(2);
    }

    @Test
    void cashPurchase_isPaidWithThePurchase_andDueOnTheInvoiceDate() {
        long id = purchaseFixtures.purchasePaid(shop, supplier, TODAY, PaymentMethod.CASH, item(tire, 2, "2400"));

        assertThat(inShop(() -> purchases.get(id)).getDueDate()).isEqualTo(TODAY);
        assertThat(inShop(() -> payables.balance(supplier))).isZero();
        SupplierPayment payment = inShop(() -> purchases.paymentWith(id)).orElseThrow();
        assertThat(payment.getAmount()).isEqualByComparingTo("4800.00");
        assertThat(payment.getMethod()).isEqualTo(PaymentMethod.CASH);
        assertThat(payment.isWithPurchase()).isTrue();
    }

    @Test
    void cancel_reversesStock_cancelsThePaymentWithIt_andKeepsTheRecord() {
        long id = purchaseFixtures.purchasePaid(shop, supplier, TODAY, PaymentMethod.TRANSFER, item(tire, 4, "2500"));
        long onTerm = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null, item(tire, 1, "2600"));

        assertThat(inShop(() -> purchases.cancel(id, "Yanlış tedarikçi", shop.ownerId()))).isTrue();
        assertThat(inShop(() -> purchases.cancel(id, "İkinci kez", shop.ownerId()))).isFalse();

        Purchase cancelled = inShop(() -> purchases.get(id));
        assertThat(cancelled.isCancelled()).isTrue();
        assertThat(cancelled.getCancelReason()).isEqualTo("Yanlış tedarikçi");
        // Stok: 2 + 4 + 1 − 4 = 3. Alış fiyatı iptalle değişmez (son alış 2.600).
        Product product = inShop(() -> products.get(tire));
        assertThat(product.getQuantity()).isEqualTo(3);
        assertThat(product.getPurchasePriceGross()).isEqualByComparingTo("2600.00");
        assertThat(inShop(() -> stock.history(tire, 1)).getFirst().getType()).isEqualTo(StockMovementType.PURCHASE_CANCEL);
        // Peşin ödeme de iptal; kalan borç yalnızca vadeli alış.
        assertThat(inShop(() -> supplierPayments.findByPurchaseIdAndStatus(id, PaymentStatus.CANCELLED))).hasSize(1);
        assertThat(inShop(() -> payables.balance(supplier))).isEqualByComparingTo("2600.00");
        assertThat(inShop(() -> purchases.get(onTerm)).isCancelled()).isFalse();
    }

    @Test
    void sameRequestId_writesOnePurchase() {
        UUID requestId = UUID.randomUUID();
        NewPurchase request = new NewPurchase(supplier, "A-1", TODAY, null, null, List.of(item(valve, 3, "8")), null,
                requestId);

        PurchaseService.Created first = inShop(() -> purchases.create(request, shop.ownerId()));
        PurchaseService.Created second = inShop(() -> purchases.create(request, shop.ownerId()));

        assertThat(second.duplicate()).isTrue();
        assertThat(second.purchaseId()).isEqualTo(first.purchaseId());
        assertThat(inShop(() -> products.get(valve)).getQuantity()).isEqualTo(103);
    }

    @Test
    void servicesFutureDatesAndEmptyPurchases_areRefused() {
        long balance = fixtures.createService(shop, "Balans ayarı", "150");

        assertThatThrownBy(() -> purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null, item(balance, 1, "10")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Hizmet");
        assertThatThrownBy(() -> purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY.plusDays(1), null,
                item(valve, 1, "8"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, TODAY.minusDays(1),
                item(valve, 1, "8"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(inShop(() -> products.get(valve)).getQuantity()).isEqualTo(100);
    }

    @Test
    void otherShopsSupplierAndProducts_cannotBeUsedOrSeen() {
        Shop other = fixtures.createShop();
        long otherSupplier = purchaseFixtures.createSupplier(other, "Gizli Toptancı", 30);
        long otherTire = fixtures.createTire(other, "Gizli", "Desen", "195/65 R15", Season.SUMMER, "2000", 0);
        long otherPurchase = purchaseFixtures.purchaseOnTerm(other, otherSupplier, TODAY, null, item(otherTire, 1, "100"));

        assertThatThrownBy(() -> purchaseFixtures.purchaseOnTerm(shop, otherSupplier, TODAY, null, item(valve, 1, "8")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null, item(otherTire, 1, "8")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(() -> purchases.get(otherPurchase))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(() -> purchases.cancel(otherPurchase, "x", shop.ownerId())))
                .isInstanceOf(NotFoundException.class);
        assertThat(inShop(() -> purchases.recent(50))).isEmpty();
        assertThat(inShop(() -> payables.overview(TODAY)).open()).isEmpty();
        // Diğer dükkânın stoğu ve borcu değişmedi.
        assertThat(TenantContext.callAsTenant(other.tenantId(), () -> payables.balance(otherSupplier)))
                .isEqualByComparingTo(new BigDecimal("100.00"));
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
