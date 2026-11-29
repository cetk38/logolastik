package app.shop.sale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.payment.Payment;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentRepository;
import app.shop.payment.PaymentStatus;
import app.shop.product.ProductData;
import app.shop.product.ProductKind;
import app.shop.product.ProductService;
import app.shop.product.StockMovement;
import app.shop.product.StockMovementRepository;
import app.shop.product.StockMovementType;
import app.shop.product.StockService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Adım 3 kabul ölçütleri: nakit, kart, havale, veresiye ve kısmi ödemeli satış doğru kayıt
 * üretir; iptal stoğu ve tahsilatı geri alır; toplamlar kuruşu kuruşuna doğrudur.
 */
class SaleServiceTest extends IntegrationTest {

    @Autowired
    SaleService sales;

    @Autowired
    SaleRepository saleRepository;

    @Autowired
    SaleItemRepository itemRepository;

    @Autowired
    PaymentRepository paymentRepository;

    @Autowired
    ProductService products;

    @Autowired
    StockService stock;

    @Autowired
    StockMovementRepository movements;

    @Autowired
    Fixtures fixtures;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop shop;
    long customerId;
    /** Lastik: stokta 10 adet, 3.250,00 TL, KDV %20. */
    long tire;
    /** Hizmet: 150,00 TL, KDV %20; stok tutulmaz. */
    long service;

    @BeforeEach
    void shopWithStock() {
        shop = fixtures.createShop();
        customerId = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        service = fixtures.createService(shop, "Balans ayarı", "150");
    }

    // --- Ödeme biçimleri ---

    @Test
    void cashSale_writesSaleLinesStockMovementAndFullPayment() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 2, "3250"), line(service, 1, "150"));

        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getSaleNo()).isEqualTo(1);
        assertThat(sale.getStatus()).isEqualTo(SaleStatus.COMPLETED);
        assertThat(sale.getCustomerId()).isEqualTo(customerId);
        assertThat(sale.getTotalGross()).isEqualByComparingTo("6650.00");
        // 6500 × 20/120 = 1083,33 ve 150 × 20/120 = 25,00
        assertThat(sale.getTotalVat()).isEqualByComparingTo("1108.33");
        assertThat(sale.getCreatedBy()).isEqualTo(shop.staffId());
        assertThat(sale.getTenantId()).isEqualTo(shop.tenantId());
        assertThat(sale.getCancelledAt()).isNull();

        List<SaleItem> items = inShop(() -> sales.items(saleId));
        assertThat(items).extracting(SaleItem::getLineNo).containsExactly(1, 2);
        assertThat(items).extracting(SaleItem::getDescription)
                .containsExactly("Lassa Snoways 4 205/55 R16 91H", "Balans ayarı");
        assertThat(items).extracting(SaleItem::getQuantity).containsExactly(2, 1);
        assertThat(items.get(0).getUnitPriceGross()).isEqualByComparingTo("3250.00");
        assertThat(items.get(0).getVatRate()).isEqualByComparingTo("20");
        assertThat(items.get(0).getLineTotalGross()).isEqualByComparingTo("6500.00");
        assertThat(items.get(0).getLineVat()).isEqualByComparingTo("1083.33");
        assertThat(items.get(1).getLineTotalGross()).isEqualByComparingTo("150.00");
        assertThat(items.get(1).getLineVat()).isEqualByComparingTo("25.00");

        // Stok: lastik 10 -> 8, tek satış hareketi; hizmette hareket yok.
        assertThat(quantityOf(tire)).isEqualTo(8);
        StockMovement movement = inShop(() -> stock.history(tire, 1)).get(0);
        assertThat(movement.getType()).isEqualTo(StockMovementType.SALE);
        assertThat(movement.getQuantity()).isEqualTo(-2);
        assertThat(movement.getSaleId()).isEqualTo(saleId);
        assertThat(movement.getCreatedBy()).isEqualTo(shop.staffId());
        assertThat(inShop(() -> movements.sumQuantity(tire))).isEqualTo(8);
        assertThat(inShop(() -> movements.sumQuantity(service))).isZero();

        // Tahsilat: satış tutarı kadar, nakit.
        List<Payment> payments = paymentsOf(saleId);
        assertThat(payments).hasSize(1);
        Payment payment = payments.get(0);
        assertThat(payment.getMethod()).isEqualTo(PaymentMethod.CASH);
        assertThat(payment.getAmount()).isEqualByComparingTo("6650.00");
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
        assertThat(payment.getCustomerId()).isEqualTo(customerId);
        assertThat(payment.getSaleId()).isEqualTo(saleId);
        assertThat(payment.getCreatedBy()).isEqualTo(shop.staffId());
        assertThat(payment.getPaidAt()).isNotNull();
    }

    @ParameterizedTest
    @EnumSource(PaymentMethod.class)
    void paidSale_writesOnePaymentOfTheTotal_withTheChosenMethod(PaymentMethod method) {
        long saleId = sell(customerId, new SalePayment.Paid(method), line(tire, 1, "3250"));

        List<Payment> payments = paymentsOf(saleId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getMethod()).isEqualTo(method);
        assertThat(payments.get(0).getAmount()).isEqualByComparingTo("3250.00");
    }

    @Test
    void creditSale_writesNoPayment_butStillLowersStock() {
        long saleId = sell(customerId, new SalePayment.Credit(BigDecimal.ZERO, null), line(tire, 4, "3250"));

        assertThat(paymentsOf(saleId)).isEmpty();
        assertThat(inShop(() -> sales.get(saleId)).getTotalGross()).isEqualByComparingTo("13000.00");
        assertThat(quantityOf(tire)).isEqualTo(6);
    }

    @Test
    void partialCreditSale_writesOnlyWhatWasPaidNow() {
        long saleId = sell(customerId, new SalePayment.Credit(new BigDecimal("1000.00"), PaymentMethod.CARD),
                line(tire, 2, "3250"));

        List<Payment> payments = paymentsOf(saleId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getAmount()).isEqualByComparingTo("1000.00");
        assertThat(payments.get(0).getMethod()).isEqualTo(PaymentMethod.CARD);
        assertThat(payments.get(0).getCustomerId()).isEqualTo(customerId);
        assertThat(inShop(() -> sales.get(saleId)).getTotalGross()).isEqualByComparingTo("6500.00");
    }

    @Test
    void creditSale_needsACustomer_andNothingIsWrittenWithoutOne() {
        assertThatThrownBy(() -> sell(null, new SalePayment.Credit(BigDecimal.ZERO, null), line(tire, 1, "3250")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("müşteri");

        assertThat(saleCount()).isZero();
        assertThat(quantityOf(tire)).isEqualTo(10);
    }

    @Test
    void amountPaidNow_cannotExceedTheTotal_andNeedsAMethod() {
        assertThatThrownBy(() -> sell(customerId, new SalePayment.Credit(new BigDecimal("3250.01"), PaymentMethod.CASH),
                line(tire, 1, "3250"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sell(customerId, new SalePayment.Credit(new BigDecimal("100"), null),
                line(tire, 1, "3250"))).isInstanceOf(IllegalArgumentException.class);

        assertThat(saleCount()).isZero();
    }

    @Test
    void retailSale_withoutCustomer_isAllowedWhenPaid() {
        long saleId = sell(null, new SalePayment.Paid(PaymentMethod.CASH), line(service, 1, "150"));

        assertThat(inShop(() -> sales.get(saleId)).getCustomerId()).isNull();
        assertThat(paymentsOf(saleId).get(0).getCustomerId()).isNull();
    }

    @Test
    void freeSale_writesNoPayment() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(service, 1, "0"));

        assertThat(inShop(() -> sales.get(saleId)).getTotalGross()).isEqualByComparingTo("0.00");
        assertThat(paymentsOf(saleId)).isEmpty();
    }

    // --- Tutarlar kuruşu kuruşuna ---

    @Test
    void totals_areCorrectToTheKurus_withMixedVatRatesAndRounding() {
        long tenPercent = inShop(() -> products.create(new ProductData(ProductKind.OTHER, "Subap", null,
                new BigDecimal("25.50"), new BigDecimal("10"), null, 0, null)));

        // Elle hesap (KDV = tutar × oran / (100 + oran), satır satır HALF_UP):
        //   3 × 33,33 = 99,99      KDV %20 -> 16,665 -> 16,67
        //   1 × 150,00 = 150,00    KDV %20 -> 25,00
        //   4 × 25,50 = 102,00     KDV %10 -> 9,2727 -> 9,27
        //   toplam 351,99          KDV 50,94
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH),
                line(tire, 3, "33.33"), line(service, 1, "150"), line(tenPercent, 4, "25.50"));

        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getTotalGross()).isEqualByComparingTo("351.99");
        assertThat(sale.getTotalVat()).isEqualByComparingTo("50.94");
        List<SaleItem> items = inShop(() -> sales.items(saleId));
        assertThat(items).extracting(item -> item.getLineTotalGross().toPlainString())
                .containsExactly("99.99", "150.00", "102.00");
        assertThat(items).extracting(item -> item.getLineVat().toPlainString())
                .containsExactly("16.67", "25.00", "9.27");
        assertThat(items.get(2).getVatRate()).isEqualByComparingTo("10");
        assertThat(paymentsOf(saleId).get(0).getAmount()).isEqualByComparingTo("351.99");
    }

    @Test
    void priceAtSaleTime_mayDifferFromTheProductCard_andIsWhatIsRecorded() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 2, "3000"));

        assertThat(inShop(() -> sales.get(saleId)).getTotalGross()).isEqualByComparingTo("6000.00");
        assertThat(inShop(() -> sales.items(saleId)).get(0).getUnitPriceGross()).isEqualByComparingTo("3000.00");
        // Ürün kartındaki fiyat değişmez.
        assertThat(inShop(() -> products.get(tire)).getSalePriceGross()).isEqualByComparingTo("3250.00");
    }

    @Test
    void receiptKeepsTheNameAndPriceOfTheSaleDay_evenIfTheProductChangesLater() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(service, 1, "150"));

        inShop(() -> {
            products.update(service, new ProductData(ProductKind.SERVICE, "Rot balans", null, new BigDecimal("600"),
                    new BigDecimal("10"), null, 0, null), true);
            return null;
        });

        SaleItem item = inShop(() -> sales.items(saleId)).get(0);
        assertThat(item.getDescription()).isEqualTo("Balans ayarı");
        assertThat(item.getUnitPriceGross()).isEqualByComparingTo("150.00");
        assertThat(item.getVatRate()).isEqualByComparingTo("20");
    }

    @Test
    void inactiveProduct_cannotBeSold_andNothingIsWritten() {
        inShop(() -> {
            products.update(service, new ProductData(ProductKind.SERVICE, "Balans ayarı", null, new BigDecimal("150"),
                    new BigDecimal("20"), null, 0, null), false);
            return null;
        });

        assertThatThrownBy(() -> sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 1, "3250"),
                line(service, 1, "150"))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Pasif");

        assertThat(saleCount()).isZero();
        assertThat(paymentCount()).isZero();
        assertThat(quantityOf(tire)).isEqualTo(10);
    }

    // --- Stok ---

    @Test
    void sellingMoreThanStock_isAllowed_andStockGoesNegative() {
        sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 13, "3250"));

        assertThat(quantityOf(tire)).isEqualTo(-3);
        assertThat(inShop(() -> movements.sumQuantity(tire))).isEqualTo(-3);
    }

    @Test
    void sameProductOnTwoLines_keepsBothLines_butWritesOneStockMovement() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 2, "3250"), line(tire, 1, "3000"));

        assertThat(inShop(() -> sales.items(saleId))).hasSize(2);
        assertThat(quantityOf(tire)).isEqualTo(7);
        List<StockMovement> history = inShop(() -> stock.history(tire, 10));
        assertThat(history).hasSize(2);
        assertThat(history.get(0).getQuantity()).isEqualTo(-3);
    }

    // --- Satış numarası ---

    @Test
    void saleNumbers_areSequentialPerShop_withoutGaps_evenAfterAFailedSale() {
        long first = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 1, "3250"));
        // Kaydedilemeyen satış numara harcamaz.
        assertThatThrownBy(() -> sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(999_999_999L, 1, "10")))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> sell(null, new SalePayment.Credit(BigDecimal.ZERO, null), line(tire, 1, "3250")))
                .isInstanceOf(IllegalArgumentException.class);
        long second = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 1, "3250"));

        assertThat(inShop(() -> sales.get(first)).getSaleNo()).isEqualTo(1);
        assertThat(inShop(() -> sales.get(second)).getSaleNo()).isEqualTo(2);

        // Her dükkânın sayacı ayrıdır.
        Shop other = fixtures.createShop();
        long otherService = fixtures.createService(other, "Balans", "100");
        long otherSale = TenantContext.callAsTenant(other.tenantId(), () -> sales.create(new NewSale(null, null,
                List.of(new NewSale.Line(otherService, 1, new BigDecimal("100"))),
                new SalePayment.Paid(PaymentMethod.CASH), null, null), other.ownerId()).saleId());
        assertThat(TenantContext.callAsTenant(other.tenantId(), () -> sales.get(otherSale)).getSaleNo()).isEqualTo(1);
    }

    @Test
    void concurrentSales_getDistinctNumbersWithoutGaps_andStockIsExact() throws Exception {
        int threads = 6;
        Set<Long> numbers = ConcurrentHashMap.newKeySet();

        runConcurrently(threads, () -> {
            long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 1, "3250"), line(service, 1, "150"));
            numbers.add(inShop(() -> sales.get(saleId)).getSaleNo());
        });

        assertThat(numbers).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 5L, 6L);
        assertThat(quantityOf(tire)).isEqualTo(10 - threads);
        assertThat(inShop(() -> movements.sumQuantity(tire))).isEqualTo(10 - threads);
        assertThat(paymentCount()).isEqualTo(threads);
    }

    // --- Tekrar koruması ---

    @Test
    void sameRequestSentTwice_writesOneSale() {
        UUID requestId = UUID.randomUUID();
        NewSale request = new NewSale(customerId, null, List.of(line(tire, 2, "3250")),
                new SalePayment.Paid(PaymentMethod.CASH), null, requestId);

        SaleService.Created first = inShop(() -> sales.create(request, shop.staffId()));
        SaleService.Created second = inShop(() -> sales.create(request, shop.staffId()));

        assertThat(first.duplicate()).isFalse();
        assertThat(second.duplicate()).isTrue();
        assertThat(second.saleId()).isEqualTo(first.saleId());
        assertThat(saleCount()).isEqualTo(1);
        assertThat(paymentCount()).isEqualTo(1);
        assertThat(quantityOf(tire)).isEqualTo(8);
    }

    // --- İptal ---

    @Test
    void cancel_restoresStock_cancelsLinkedPayments_andKeepsEveryRecord() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CARD), line(tire, 2, "3250"), line(service, 1, "150"));

        Boolean cancelled = inShop(() -> sales.cancel(saleId, "  Müşteri vazgeçti  ", shop.ownerId()));

        assertThat(cancelled).isTrue();
        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getStatus()).isEqualTo(SaleStatus.CANCELLED);
        assertThat(sale.getCancelledBy()).isEqualTo(shop.ownerId());
        assertThat(sale.getCancelledAt()).isNotNull();
        assertThat(sale.getCancelReason()).isEqualTo("Müşteri vazgeçti");
        // Tutarlar ve satırlar yerinde kalır.
        assertThat(sale.getTotalGross()).isEqualByComparingTo("6650.00");
        assertThat(sale.getSaleNo()).isEqualTo(1);
        assertThat(inShop(() -> sales.items(saleId))).hasSize(2);

        // Stok ters hareketle geri gelir; hizmette hareket yok.
        assertThat(quantityOf(tire)).isEqualTo(10);
        List<StockMovement> history = inShop(() -> stock.history(tire, 10));
        assertThat(history).extracting(StockMovement::getType)
                .containsExactly(StockMovementType.SALE_CANCEL, StockMovementType.SALE, StockMovementType.ADJUSTMENT);
        assertThat(history.get(0).getQuantity()).isEqualTo(2);
        assertThat(history.get(0).getSaleId()).isEqualTo(saleId);
        assertThat(history.get(0).getCreatedBy()).isEqualTo(shop.ownerId());
        assertThat(inShop(() -> movements.sumQuantity(tire))).isEqualTo(10);
        assertThat(inShop(() -> movements.sumQuantity(service))).isZero();

        // Tahsilat silinmez, iptal edilir; kim ve ne zaman iptal ettiği saklanır.
        List<Payment> payments = paymentsOf(saleId);
        assertThat(payments).hasSize(1);
        assertThat(payments.get(0).getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(payments.get(0).getCancelledBy()).isEqualTo(shop.ownerId());
        assertThat(payments.get(0).getCancelledAt()).isNotNull();
        assertThat(payments.get(0).getAmount()).isEqualByComparingTo("6650.00");
    }

    @Test
    void cancelledSale_cannotBeCancelledAgain_andStockIsRestoredOnce() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 2, "3250"));

        assertThat(inShop(() -> sales.cancel(saleId, "Yanlış girildi", shop.ownerId()))).isTrue();
        assertThat(inShop(() -> sales.cancel(saleId, "İkinci kez", shop.ownerId()))).isFalse();

        assertThat(quantityOf(tire)).isEqualTo(10);
        assertThat(inShop(() -> stock.history(tire, 10))).hasSize(3);
        assertThat(inShop(() -> sales.get(saleId)).getCancelReason()).isEqualTo("Yanlış girildi");
    }

    @Test
    void concurrentCancels_restoreStockOnce() throws Exception {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 2, "3250"));
        AtomicInteger cancelled = new AtomicInteger();

        runConcurrently(5, () -> {
            if (inShop(() -> sales.cancel(saleId, "Aynı anda", shop.ownerId()))) {
                cancelled.incrementAndGet();
            }
        });

        assertThat(cancelled).hasValue(1);
        assertThat(quantityOf(tire)).isEqualTo(10);
        assertThat(inShop(() -> movements.sumQuantity(tire))).isEqualTo(10);
    }

    @Test
    void cancel_needsAReason() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 1, "3250"));

        for (String reason : new String[] { null, "", "   " }) {
            assertThatThrownBy(() -> inShop(() -> sales.cancel(saleId, reason, shop.ownerId())))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(inShop(() -> sales.get(saleId)).getStatus()).isEqualTo(SaleStatus.COMPLETED);
        assertThat(quantityOf(tire)).isEqualTo(9);
    }

    @Test
    void cancelOfPartialCreditSale_cancelsThePaymentTakenAtTheSale() {
        long saleId = sell(customerId, new SalePayment.Credit(new BigDecimal("1000"), PaymentMethod.CASH), line(tire, 2, "3250"));

        inShop(() -> sales.cancel(saleId, "İade", shop.ownerId()));

        assertThat(paymentsOf(saleId)).extracting(Payment::getStatus).containsExactly(PaymentStatus.CANCELLED);
        assertThat(quantityOf(tire)).isEqualTo(10);
    }

    // --- Geçersiz istekler ---

    @Test
    void saleWithoutLines_orWithInvalidLine_isRefused_andWritesNothing() {
        assertThatThrownBy(() -> sell(customerId, new SalePayment.Paid(PaymentMethod.CASH)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 0, "3250")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 1, "-1")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sell(999_999_999L, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 1, "3250")))
                .isInstanceOf(NotFoundException.class);

        assertThat(saleCount()).isZero();
        assertThat(itemCount()).isZero();
        assertThat(paymentCount()).isZero();
        assertThat(quantityOf(tire)).isEqualTo(10);
    }

    // --- Veritabanı mali kayıtları korur ---

    @Test
    void database_refusesToChangeOrDeleteFinancialRecords() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 2, "3250"));

        for (String statement : new String[] {
                "update sale set total_gross = 1 where id = " + saleId,
                "update sale set sale_no = 99 where id = " + saleId,
                "update sale set customer_id = null where id = " + saleId,
                "update sale set created_by = created_by where id = " + saleId,
                "delete from sale where id = " + saleId,
                "update sale_item set quantity = 1 where sale_id = " + saleId,
                "update sale_item set unit_price_gross = 1 where sale_id = " + saleId,
                "delete from sale_item where sale_id = " + saleId,
                "update payment set amount = 1 where sale_id = " + saleId,
                "update payment set method = 'CARD' where sale_id = " + saleId,
                "delete from payment where sale_id = " + saleId }) {
            assertThatThrownBy(() -> inShopTx(() -> jdbc.sql(statement).update()))
                    .as(statement).hasStackTraceContaining("permission denied");
        }

        Sale untouched = inShop(() -> sales.get(saleId));
        assertThat(untouched.getTotalGross()).isEqualByComparingTo("6500.00");
        assertThat(paymentsOf(saleId).get(0).getAmount()).isEqualByComparingTo("6500.00");
    }

    @Test
    void database_refusesToUndoOrRewriteACancellation() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 2, "3250"));
        inShop(() -> sales.cancel(saleId, "Müşteri vazgeçti", shop.ownerId()));

        for (String statement : new String[] {
                "update sale set status = 'COMPLETED', cancelled_by = null, cancelled_at = null, cancel_reason = null"
                        + " where id = :id",
                "update sale set cancel_reason = 'Başka neden' where id = :id",
                "update payment set status = 'COMPLETED', cancelled_by = null, cancelled_at = null where sale_id = :id",
                "update payment set cancelled_at = now() where sale_id = :id" }) {
            assertThatThrownBy(() -> inShopTx(() -> jdbc.sql(statement).param("id", saleId).update()))
                    .as(statement).hasStackTraceContaining("iptal geri alınamaz");
        }
        // İptal edilmemiş kayıtta da yalnızca iptale geçiş yazılabilir.
        long other = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 1, "3250"));
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("update sale set updated_at = now() where id = :id")
                .param("id", other).update())).hasStackTraceContaining("iptal geri alınamaz");

        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getStatus()).isEqualTo(SaleStatus.CANCELLED);
        assertThat(sale.getCancelReason()).isEqualTo("Müşteri vazgeçti");
        assertThat(paymentsOf(saleId)).extracting(Payment::getStatus).containsExactly(PaymentStatus.CANCELLED);
    }

    @Test
    void database_keepsCancellationConsistent_andLineTotalsExact() {
        long saleId = sell(customerId, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 2, "3250"));

        // İptal durumu kim, ne zaman, neden bilgisi olmadan yazılamaz.
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("update sale set status = 'CANCELLED' where id = :id")
                .param("id", saleId).update())).hasStackTraceContaining("sale_cancel_check");
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("update payment set status = 'CANCELLED' where sale_id = :id")
                .param("id", saleId).update())).hasStackTraceContaining("payment_cancel_check");
        // Satır tutarı adet × birim fiyat olmak zorundadır.
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("""
                insert into sale_item (tenant_id, sale_id, line_no, product_id, description, quantity,
                                       unit_price_gross, vat_rate, line_total_gross, line_vat)
                values (:tenant, :sale, 9, :product, 'Yanlış toplam', 2, 100, 20, 250, 0)
                """).param("tenant", shop.tenantId()).param("sale", saleId).param("product", tire).update()))
                .hasStackTraceContaining("sale_item_total_check");
        // Satış hareketi satışa bağlı olmak zorundadır.
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("""
                insert into stock_movement (tenant_id, product_id, type, quantity, created_by)
                values (:tenant, :product, 'SALE', -1, :user)
                """).param("tenant", shop.tenantId()).param("product", tire).param("user", shop.staffId()).update()))
                .hasStackTraceContaining("stock_movement_sale_check");
    }

    // --- Yardımcılar ---

    private static NewSale.Line line(long productId, int quantity, String unitPrice) {
        return new NewSale.Line(productId, quantity, new BigDecimal(unitPrice));
    }

    /** Satışı çalışan olarak kaydeder. */
    private long sell(Long customer, SalePayment payment, NewSale.Line... lines) {
        NewSale request = new NewSale(customer, null, List.of(lines), payment, null, null);
        return inShop(() -> sales.create(request, shop.staffId()).saleId());
    }

    private List<Payment> paymentsOf(long saleId) {
        return inShop(() -> paymentRepository.findBySaleIdOrderById(saleId));
    }

    private long saleCount() {
        return inShop(() -> saleRepository.count());
    }

    private long itemCount() {
        return inShop(() -> itemRepository.count());
    }

    private long paymentCount() {
        return inShop(() -> paymentRepository.count());
    }

    private int quantityOf(long productId) {
        return inShop(() -> products.get(productId).getQuantity());
    }

    /** Görevi verilen sayıda iş parçacığında, hepsi hazır olunca aynı anda başlatır. */
    private void runConcurrently(int threads, Runnable task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    task.run();
                    return null;
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> result : results) {
                result.get(60, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
