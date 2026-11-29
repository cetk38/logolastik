package app.shop.ledger;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.customer.CustomerService;
import app.shop.ledger.LedgerService.Entry;
import app.shop.ledger.LedgerService.Kind;
import app.shop.ledger.LedgerService.Statement;
import app.shop.payment.Payment;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentRepository;
import app.shop.payment.PaymentService;
import app.shop.payment.PaymentStatus;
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
 * Adım 4 kabul ölçütü: bakiye, elle hesaplanan örnek senaryoyla aynı çıkar. Ayrıca tahsilat
 * kuralları, ekstre ve veresiye listesi.
 */
class LedgerServiceTest extends IntegrationTest {

    private static final SalePayment CASH = new SalePayment.Paid(PaymentMethod.CASH);
    private static final SalePayment CREDIT = new SalePayment.Credit(BigDecimal.ZERO, null);

    @Autowired
    LedgerService ledger;

    @Autowired
    SaleService sales;

    @Autowired
    PaymentService payments;

    @Autowired
    PaymentRepository paymentRepository;

    @Autowired
    CustomerService customers;

    @Autowired
    Fixtures fixtures;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop shop;
    long hasan;
    /** Lastik: 3.250,00 TL. */
    long tire;
    /** Hizmet: 150,00 TL. */
    long service;

    @BeforeEach
    void shopWithCustomer() {
        shop = fixtures.createShop();
        hasan = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        service = fixtures.createService(shop, "Balans ayarı", "150");
    }

    // --- Kabul: elle hesaplanan senaryo ---

    /**
     * Elle hesap (artı bakiye müşterinin borcudur):
     *
     * <pre>
     * 1. Veresiye satış A: 4 × 3.250,00 = 13.000,00; 3.000,00 nakit alındı   ->  10.000,00
     * 2. Nakit satış B: 1 × 150,00, tamamı ödendi (+150 −150)                ->  10.000,00
     * 3. Veresiye satış C: 2 × 33,33 = 66,66, hiç ödenmedi                   ->  10.066,66
     * 4. Tahsilat P1: 2.500,50 kart                                          ->   7.566,16
     * 5. Tahsilat P2: 66,66 havale                                           ->   7.499,50
     * 6. Satış C iptal (−66,66)                                              ->   7.432,84
     * 7. Tahsilat P1 iptal (+2.500,50)                                       ->   9.933,34
     * 8. Satış A iptal (−13.000,00) ve onunla alınan 3.000,00 iptal          ->     −66,66
     * </pre>
     *
     * Sonunda dükkân müşteriye 66,66 TL borçludur: iptal edilen C satışı için alınan para.
     * Başka müşterinin ve müşterisiz (perakende) satışların bakiyeye etkisi yoktur.
     */
    @Test
    void balance_matchesTheHandCalculatedScenario_atEveryStep() {
        long zeynep = fixtures.createCustomer(shop, "Zeynep Kara");
        fixtures.createSale(shop, zeynep, null, CREDIT, line(service, 1, "150"));
        fixtures.createSale(shop, null, null, CASH, line(tire, 1, "3250"));

        long saleA = fixtures.createSale(shop, hasan, null,
                new SalePayment.Credit(new BigDecimal("3000"), PaymentMethod.CASH), line(tire, 4, "3250"));
        assertBalance("10000.00");
        fixtures.createSale(shop, hasan, null, CASH, line(service, 1, "150"));
        assertBalance("10000.00");
        long saleC = fixtures.createSale(shop, hasan, null, CREDIT, line(tire, 2, "33.33"));
        assertBalance("10066.66");
        long p1 = fixtures.collect(shop, hasan, "2500.50", PaymentMethod.CARD);
        assertBalance("7566.16");
        fixtures.collect(shop, hasan, "66.66", PaymentMethod.TRANSFER);
        assertBalance("7499.50");
        // Ekstre, en yenisi önce: P2, P1, C, B tahsilatı, B, A tahsilatı, A; her satırdan sonraki bakiye elle:
        Statement midway = inShop(() -> ledger.statement(hasan, LedgerService.STATEMENT_LIMIT));
        assertThat(midway.entries()).extracting(entry -> entry.balanceAfter().toPlainString())
                .containsExactly("7499.50", "7566.16", "10066.66", "10000.00", "10150.00", "10000.00", "13000.00");

        inShop(() -> sales.cancel(saleC, "Yanlış girildi", shop.ownerId()));
        assertBalance("7432.84");
        inShop(() -> ledger.cancelCollection(p1, "Kart çekimi geri döndü", shop.ownerId()));
        assertBalance("9933.34");
        inShop(() -> sales.cancel(saleA, "Lastikler iade edildi", shop.ownerId()));
        assertBalance("-66.66");

        // Ekstre, en yenisi önce: P2, P1 (iptal), C (iptal), B tahsilatı, B, A tahsilatı (iptal), A (iptal).
        Statement statement = inShop(() -> ledger.statement(hasan, LedgerService.STATEMENT_LIMIT));
        assertThat(statement.entries()).extracting(Entry::kind).containsExactly(Kind.PAYMENT, Kind.PAYMENT,
                Kind.SALE, Kind.PAYMENT, Kind.SALE, Kind.PAYMENT, Kind.SALE);
        assertThat(statement.entries()).extracting(Entry::cancelled)
                .containsExactly(false, true, true, false, false, true, true);
        assertThat(statement.entries()).extracting(entry -> entry.amount().toPlainString())
                .containsExactly("66.66", "2500.50", "66.66", "150.00", "150.00", "3000.00", "13000.00");
        assertThat(statement.entries()).extracting(entry -> entry.balanceAfter().toPlainString())
                .containsExactly("-66.66", "0.00", "0.00", "0.00", "150.00", "0.00", "0.00");
        assertThat(statement.carriedBalance()).isEqualByComparingTo("0");
        assertThat(statement.hasOlder()).isFalse();
        assertThat(statement.entries().get(1).cancelReason()).isEqualTo("Kart çekimi geri döndü");
        assertThat(statement.entries().get(2).cancelReason()).isEqualTo("Yanlış girildi");
        assertThat(statement.entries().get(1).collection()).isTrue();
        assertThat(statement.entries().get(3).collection()).isFalse();

        // Başka müşteri etkilenmez; borçlu listesinde yalnızca o vardır.
        assertThat(inShop(() -> ledger.balance(zeynep))).isEqualByComparingTo("150.00");
        assertThat(inShop(() -> ledger.debtors())).extracting(Debtor::customerId).containsExactly(zeynep);
    }

    // --- Tahsilat ---

    @Test
    void collect_writesAPaymentNotLinkedToASale() {
        fixtures.createSale(shop, hasan, null, CREDIT, line(tire, 2, "3250"));
        UUID requestId = UUID.randomUUID();

        LedgerService.Collected collected = inShop(() -> ledger.collect(hasan, PaymentMethod.TRANSFER,
                new BigDecimal("1000.5"), "Ahmet bey'in oğlu getirdi", requestId, shop.staffId()));

        assertThat(collected.duplicate()).isFalse();
        assertThat(collected.customerId()).isEqualTo(hasan);
        assertThat(collected.remainingDebt()).isEqualByComparingTo("5499.50");
        Payment payment = inShop(() -> payments.get(collected.paymentId()));
        assertThat(payment.getCustomerId()).isEqualTo(hasan);
        assertThat(payment.getSaleId()).isNull();
        assertThat(payment.isCollection()).isTrue();
        assertThat(payment.getMethod()).isEqualTo(PaymentMethod.TRANSFER);
        assertThat(payment.getAmount()).isEqualByComparingTo("1000.50");
        assertThat(payment.getNote()).isEqualTo("Ahmet bey'in oğlu getirdi");
        assertThat(payment.getRequestId()).isEqualTo(requestId);
        assertThat(payment.getCreatedBy()).isEqualTo(shop.staffId());
        assertThat(payment.getPaidAt()).isNotNull();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.COMPLETED);
    }

    @Test
    void collect_cannotExceedTheDebt_andNeedsADebt() {
        assertThatThrownBy(() -> fixtures.collect(shop, hasan, "1"))
                .isInstanceOfSatisfying(AmountExceedsDebtException.class,
                        ex -> assertThat(ex.debt()).isEqualByComparingTo("0"));

        fixtures.createSale(shop, hasan, null, CREDIT, line(service, 1, "150"));
        assertThatThrownBy(() -> fixtures.collect(shop, hasan, "150.01"))
                .isInstanceOfSatisfying(AmountExceedsDebtException.class,
                        ex -> assertThat(ex.debt()).isEqualByComparingTo("150.00"));

        // Tamamı alınabilir; sonra borç kalmaz.
        fixtures.collect(shop, hasan, "150");
        assertBalance("0.00");
        assertThatThrownBy(() -> fixtures.collect(shop, hasan, "0.01")).isInstanceOf(AmountExceedsDebtException.class);

        // Dükkân müşteriye borçluyken de tahsilat alınmaz (borç sıfır sayılır).
        long paidLater = fixtures.createSale(shop, hasan, null, CREDIT, line(service, 1, "100"));
        fixtures.collect(shop, hasan, "100");
        inShop(() -> sales.cancel(paidLater, "İade", shop.ownerId()));
        assertBalance("-100.00");
        assertThatThrownBy(() -> fixtures.collect(shop, hasan, "1"))
                .isInstanceOfSatisfying(AmountExceedsDebtException.class,
                        ex -> assertThat(ex.debt()).isEqualByComparingTo("0"));
        assertThat(inShop(() -> paymentRepository.count())).isEqualTo(2);
    }

    @Test
    void collect_refusesInvalidAmounts() {
        fixtures.createSale(shop, hasan, null, CREDIT, line(tire, 1, "3250"));

        for (String amount : new String[] { "0", "-5", "10.001" }) {
            assertThatThrownBy(() -> fixtures.collect(shop, hasan, amount)).as(amount)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> inShop(() -> ledger.collect(hasan, null, BigDecimal.TEN, null, UUID.randomUUID(),
                shop.staffId()))).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> fixtures.collect(shop, 999_999_999L, "10")).isInstanceOf(NotFoundException.class);

        assertThat(inShop(() -> paymentRepository.count())).isZero();
    }

    @Test
    void sameRequestSentTwice_writesOneCollection_evenWhenTheDebtIsNowPaid() {
        fixtures.createSale(shop, hasan, null, CREDIT, line(service, 1, "150"));
        UUID requestId = UUID.randomUUID();

        LedgerService.Collected first = inShop(() -> ledger.collect(hasan, PaymentMethod.CASH, new BigDecimal("150"),
                null, requestId, shop.staffId()));
        LedgerService.Collected second = inShop(() -> ledger.collect(hasan, PaymentMethod.CASH,
                new BigDecimal("150"), null, requestId, shop.staffId()));

        assertThat(second.duplicate()).isTrue();
        assertThat(second.paymentId()).isEqualTo(first.paymentId());
        assertThat(second.remainingDebt()).isEqualByComparingTo("0");
        assertThat(inShop(() -> paymentRepository.count())).isEqualTo(1);
    }

    @Test
    void concurrentCollections_neverExceedTheDebt() throws Exception {
        fixtures.createSale(shop, hasan, null, CREDIT, line(service, 1, "1000"));
        AtomicInteger accepted = new AtomicInteger();
        AtomicInteger refused = new AtomicInteger();

        runConcurrently(5, () -> {
            try {
                fixtures.collect(shop, hasan, "300");
                accepted.incrementAndGet();
            } catch (AmountExceedsDebtException ex) {
                refused.incrementAndGet();
            }
        });

        assertThat(accepted).hasValue(3);
        assertThat(refused).hasValue(2);
        assertBalance("100.00");
    }

    /**
     * Müşterinin borcunu değiştiren işlemler müşteri kilidiyle sıraya girer. Kilit olmasaydı
     * satış iptali ile tahsilat aynı anda çalışınca tahsilat iptalin yarım hâlini görüp
     * (satış toplamı eski, satışla alınan para iptal edilmiş) borçtan fazla para alabilirdi.
     */
    @Test
    void saleCancelAndCollection_waitForTheCustomerLock() throws Exception {
        long saleId = fixtures.createSale(shop, hasan, null,
                new SalePayment.Credit(new BigDecimal("400"), PaymentMethod.CASH), line(service, 1, "1000"));
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            Future<?> holder = executor.submit(() -> TenantContext.runAsTenant(shop.tenantId(),
                    () -> transaction.executeWithoutResult(status -> {
                        customers.lock(hasan);
                        locked.countDown();
                        try {
                            release.await(30, TimeUnit.SECONDS);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                        }
                    })));
            assertThat(locked.await(30, TimeUnit.SECONDS)).isTrue();

            Future<Boolean> cancel = executor.submit(() -> inShop(() -> sales.cancel(saleId, "İade", shop.ownerId())));
            Future<String> collect = executor.submit(() -> {
                try {
                    fixtures.collect(shop, hasan, "600");
                    return "alındı";
                } catch (AmountExceedsDebtException ex) {
                    return "reddedildi";
                }
            });
            Thread.sleep(500);
            assertThat(cancel.isDone()).as("satış iptali müşteri kilidini beklemeli").isFalse();
            assertThat(collect.isDone()).as("tahsilat müşteri kilidini beklemeli").isFalse();
            assertBalance("600.00");

            release.countDown();
            holder.get(30, TimeUnit.SECONDS);
            assertThat(cancel.get(30, TimeUnit.SECONDS)).isTrue();
            // İki geçerli sıra var: önce iptal (borç 0, tahsilat reddedilir) ya da önce tahsilat
            // (borç 0, sonra iptal: dükkân 600 TL borçlu). Borçtan fazla tahsilat hiçbirinde yok.
            if (collect.get(30, TimeUnit.SECONDS).equals("alındı")) {
                assertBalance("-600.00");
            } else {
                assertBalance("0.00");
            }
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    // --- Tahsilat iptali ---

    @Test
    void cancelCollection_keepsTheRecord_andAddsTheAmountBackToTheDebt() {
        fixtures.createSale(shop, hasan, null, CREDIT, line(tire, 1, "3250"));
        long paymentId = fixtures.collect(shop, hasan, "1000");

        Boolean cancelled = inShop(() -> ledger.cancelCollection(paymentId, "  Yanlış müşteriye girildi  ",
                shop.ownerId()));

        assertThat(cancelled).isTrue();
        Payment payment = inShop(() -> payments.get(paymentId));
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(payment.getCancelledBy()).isEqualTo(shop.ownerId());
        assertThat(payment.getCancelledAt()).isNotNull();
        assertThat(payment.getCancelReason()).isEqualTo("Yanlış müşteriye girildi");
        assertThat(payment.getAmount()).isEqualByComparingTo("1000.00");
        assertBalance("3250.00");

        // İkinci kez işlenmez; neden değişmez.
        assertThat(inShop(() -> ledger.cancelCollection(paymentId, "Tekrar", shop.ownerId()))).isFalse();
        assertThat(inShop(() -> payments.get(paymentId)).getCancelReason()).isEqualTo("Yanlış müşteriye girildi");
        assertBalance("3250.00");
    }

    @Test
    void cancelCollection_needsAReason_andRefusesMoneyTakenWithASale() {
        long saleId = fixtures.createSale(shop, hasan, null,
                new SalePayment.Credit(new BigDecimal("500"), PaymentMethod.CASH), line(tire, 1, "3250"));
        long withSale = inShop(() -> paymentRepository.findBySaleIdOrderById(saleId)).get(0).getId();
        long collection = fixtures.collect(shop, hasan, "100");

        for (String reason : new String[] { null, "", "   " }) {
            assertThatThrownBy(() -> inShop(() -> ledger.cancelCollection(collection, reason, shop.ownerId())))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> inShop(() -> ledger.cancelCollection(withSale, "Deneme", shop.ownerId())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("satış");
        assertThatThrownBy(() -> inShop(() -> ledger.cancelCollection(999_999_999L, "Deneme", shop.ownerId())))
                .isInstanceOf(NotFoundException.class);

        assertBalance("2650.00");
    }

    // --- Ekstre ---

    @Test
    void statement_showsTheNewestEntries_andCarriesTheOlderBalance() {
        fixtures.createSale(shop, hasan, null, CREDIT, line(service, 1, "100"));
        fixtures.createSale(shop, hasan, null, CREDIT, line(service, 1, "200"));
        fixtures.collect(shop, hasan, "50");
        fixtures.createSale(shop, hasan, null, CREDIT, line(service, 1, "400"));
        fixtures.collect(shop, hasan, "25.25");

        Statement statement = inShop(() -> ledger.statement(hasan, 3));

        // Bakiye 100 + 200 − 50 + 400 − 25,25 = 624,75; gösterilen son üç hareketten önce 250,00.
        assertThat(statement.balance()).isEqualByComparingTo("624.75");
        assertThat(statement.entries()).extracting(entry -> entry.amount().toPlainString())
                .containsExactly("25.25", "400.00", "50.00");
        assertThat(statement.entries()).extracting(entry -> entry.balanceAfter().toPlainString())
                .containsExactly("624.75", "650.00", "250.00");
        assertThat(statement.carriedBalance()).isEqualByComparingTo("300.00");
        assertThat(statement.hasOlder()).isTrue();

        Statement all = inShop(() -> ledger.statement(hasan, 5));
        assertThat(all.hasOlder()).isFalse();
        assertThat(all.carriedBalance()).isEqualByComparingTo("0");
    }

    @Test
    void statement_linksPaymentsToTheirSaleNumber_evenOutsideTheWindow() {
        long first = fixtures.createSale(shop, hasan, null,
                new SalePayment.Credit(new BigDecimal("50"), PaymentMethod.CARD), line(service, 1, "150"));
        long saleNo = inShop(() -> sales.get(first)).getSaleNo();

        Statement statement = inShop(() -> ledger.statement(hasan, 1));

        Entry payment = statement.entries().get(0);
        assertThat(payment.kind()).isEqualTo(Kind.PAYMENT);
        assertThat(payment.saleId()).isEqualTo(first);
        assertThat(payment.saleNo()).isEqualTo(saleNo);
        assertThat(payment.method()).isEqualTo(PaymentMethod.CARD);
        assertThat(payment.collection()).isFalse();
        assertThat(statement.carriedBalance()).isEqualByComparingTo("150.00");
    }

    @Test
    void emptyStatement_hasZeroBalance() {
        Statement statement = inShop(() -> ledger.statement(hasan, LedgerService.STATEMENT_LIMIT));

        assertThat(statement.entries()).isEmpty();
        assertThat(statement.balance()).isEqualByComparingTo("0");
        assertThat(statement.carriedBalance()).isEqualByComparingTo("0");
        assertThat(statement.hasOlder()).isFalse();
    }

    // --- Veresiye listesi ---

    @Test
    void debtors_areSortedByDebt_thenName_andPaidUpCustomersAreLeftOut() {
        long ali = fixtures.createCustomer(shop, "Ali Veli");
        long cemil = fixtures.createCustomer(shop, "Çetin Ak");
        long zafer = fixtures.createCustomer(shop, "Zafer Yıldız");
        long paidUp = fixtures.createCustomer(shop, "Borcu Yok");
        fixtures.createSale(shop, hasan, null, CREDIT, line(tire, 1, "3250"));
        fixtures.createSale(shop, ali, null, CREDIT, line(service, 1, "150"));
        fixtures.createSale(shop, zafer, null, CREDIT, line(service, 1, "150"));
        fixtures.createSale(shop, cemil, null, CREDIT, line(service, 1, "150"));
        fixtures.createSale(shop, paidUp, null, CREDIT, line(service, 1, "150"));
        fixtures.collect(shop, paidUp, "150");
        fixtures.collect(shop, hasan, "250");

        List<Debtor> debtors = inShop(() -> ledger.debtors());

        // Eşit borçta Türkçe alfabe sırası: Ali, Çetin, Zafer.
        assertThat(debtors).extracting(Debtor::customerId).containsExactly(hasan, ali, cemil, zafer);
        assertThat(debtors).extracting(debtor -> debtor.debt().toPlainString())
                .containsExactly("3000.00", "150.00", "150.00", "150.00");
        assertThat(debtors.get(0).fullName()).isEqualTo("Hasan Öztürk");
        assertThat(debtors.get(0).phone()).isEqualTo("5321112233");
    }

    // --- Veritabanı ---

    @Test
    void database_refusesCollectionsWithoutCustomer_andCancelWithoutReason() {
        fixtures.createSale(shop, hasan, null, CREDIT, line(tire, 1, "3250"));
        long paymentId = fixtures.collect(shop, hasan, "100");

        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("""
                insert into payment (tenant_id, method, amount, created_by)
                values (:tenant, 'CASH', 10, :user)
                """).param("tenant", shop.tenantId()).param("user", shop.staffId()).update()))
                .hasStackTraceContaining("payment_owner_check");
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("""
                update payment set status = 'CANCELLED', cancelled_by = :user, cancelled_at = now() where id = :id
                """).param("user", shop.ownerId()).param("id", paymentId).update()))
                .hasStackTraceContaining("payment_cancel_reason_check");
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("update payment set request_id = null where id = :id")
                .param("id", paymentId).update())).hasStackTraceContaining("permission denied");
    }

    // --- Yardımcılar ---

    private void assertBalance(String expected) {
        assertThat(inShop(() -> ledger.balance(hasan))).isEqualByComparingTo(expected);
    }

    private void runConcurrently(int threads, Runnable task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    task.run();
                    return null;
                }));
            }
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
