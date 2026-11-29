package app.shop.web.debts;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.ledger.Debtor;
import app.shop.ledger.LedgerService;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentRepository;
import app.shop.payment.PaymentService;
import app.shop.sale.SalePayment;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A dükkânının kullanıcısı B dükkânının müşterisinin borcunu, ekstresini ve tahsilatını
 * göremez; B'nin müşterisinden tahsilat alamaz, B'nin tahsilatını iptal edemez. Ekranlarda
 * (404), servislerde ve doğrudan veritabanında sınanır.
 */
class CrossTenantDebtTest extends IntegrationTest {

    private static final SalePayment CREDIT = new SalePayment.Credit(BigDecimal.ZERO, null);

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    LedgerService ledger;

    @Autowired
    PaymentService payments;

    @Autowired
    PaymentRepository paymentRepository;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop a;
    Shop b;
    MockHttpSession ownerOfA;
    long customerOfA;
    /** B'nin müşterisi: 9.999,00 TL veresiye, 1.000,00 TL'si tahsil edilmiş. */
    long customerOfB;
    long collectionOfB;

    @BeforeEach
    void twoShopsWithDebts() throws Exception {
        a = fixtures.createShop();
        b = fixtures.createShop();
        ownerOfA = logins.asOwner(a);
        long serviceOfA = fixtures.createService(a, "Balans", "150");
        customerOfA = fixtures.createCustomer(a, "Hasan Öztürk");
        fixtures.createSale(a, customerOfA, null, CREDIT, line(serviceOfA, 1, "150"));

        long serviceOfB = fixtures.createService(b, "Gizli hizmet", "9999");
        customerOfB = fixtures.createCustomer(b, "Gizli Borçlu", "0533 444 55 66");
        fixtures.createSale(b, customerOfB, null, CREDIT, line(serviceOfB, 1, "9999"));
        collectionOfB = fixtures.collect(b, customerOfB, "1000");
    }

    // --- Ekranlar ---

    @Test
    void otherShopsCustomer_cannotBeCollectedFrom_orSeen() throws Exception {
        mvc.perform(get("/musteriler/" + customerOfB).session(ownerOfA)).andExpect(status().isNotFound());
        mvc.perform(get("/musteriler/" + customerOfB + "/tahsilat").session(ownerOfA))
                .andExpect(status().isNotFound());
        // Geçersiz veriyle bile doğrulama iletisi değil 404 dönmeli.
        mvc.perform(post("/musteriler/" + customerOfB + "/tahsilat").session(ownerOfA).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/musteriler/" + customerOfB + "/tahsilat").session(ownerOfA).with(csrf())
                        .param("amount", "100").param("method", "CASH")
                        .param("requestId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound());

        assertDebtOfBUntouched();
    }

    @Test
    void otherShopsCollection_cannotBeCancelled() throws Exception {
        mvc.perform(get("/tahsilatlar/" + collectionOfB + "/iptal").session(ownerOfA))
                .andExpect(status().isNotFound());
        mvc.perform(post("/tahsilatlar/" + collectionOfB + "/iptal").session(ownerOfA).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/tahsilatlar/" + collectionOfB + "/iptal").session(ownerOfA).with(csrf())
                .param("reason", "Kaçak")).andExpect(status().isNotFound());

        assertDebtOfBUntouched();
    }

    @Test
    void debtList_showsOnlyOwnDebtors() throws Exception {
        String page = mvc.perform(get("/veresiye").session(ownerOfA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("Hasan Öztürk").contains("150,00 TL");
        assertThat(page).doesNotContain("Gizli").doesNotContain("8.999,00").doesNotContain("0533 444 55 66")
                .doesNotContain("/musteriler/" + customerOfB);
    }

    // --- Servisler ve depolar ---

    @Test
    void services_treatOtherShopsRecordsAsMissing() {
        assertThatThrownBy(() -> inShop(a, () -> ledger.balance(customerOfB))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> ledger.statement(customerOfB, 10)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> fixtures.collect(a, customerOfB, "10")).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> ledger.cancelCollection(collectionOfB, "Kaçak", a.ownerId())))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> payments.get(collectionOfB))).isInstanceOf(NotFoundException.class);

        assertThat(inShop(a, () -> ledger.debtors())).extracting(Debtor::customerId)
                .containsExactly(customerOfA);
        assertThat(inShop(a, () -> paymentRepository.findAll())).isEmpty();
        assertDebtOfBUntouched();
    }

    @Test
    void requestIdsOfOneShop_doNotAffectAnother() {
        UUID requestId = UUID.randomUUID();

        LedgerService.Collected inB = inShop(b, () -> ledger.collect(customerOfB, PaymentMethod.CASH,
                BigDecimal.ONE, null, requestId, b.staffId()));
        LedgerService.Collected inA = inShop(a, () -> ledger.collect(customerOfA, PaymentMethod.CASH,
                BigDecimal.ONE, null, requestId, a.staffId()));

        assertThat(inB.duplicate()).isFalse();
        assertThat(inA.duplicate()).as("başka dükkânın istek kimliği bu dükkânın tahsilatını engellememeli").isFalse();
        assertThat(inShop(a, () -> ledger.balance(customerOfA))).isEqualByComparingTo("149.00");
    }

    // --- Doğrudan veritabanı ---

    @Test
    void database_refusesCollectionsForAnotherShop() {
        // B adına tahsilat: RLS reddeder.
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into payment (tenant_id, customer_id, method, amount, created_by)
                values (:tenant, :customer, 'CASH', 1, :user)
                """).param("tenant", b.tenantId()).param("customer", customerOfB).param("user", b.staffId()).update()))
                .hasStackTraceContaining("row-level security");
        // Kendi dükkânım adına B'nin müşterisine: bileşik yabancı anahtar reddeder.
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into payment (tenant_id, customer_id, method, amount, created_by)
                values (:tenant, :customer, 'CASH', 1, :user)
                """).param("tenant", a.tenantId()).param("customer", customerOfB).param("user", a.staffId()).update()))
                .hasStackTraceContaining("payment_customer_fkey");
        // B'nin tahsilatını iptal etmeye çalışmak hiçbir satırı etkilemez.
        Integer cancelled = inShopTx(a, () -> jdbc.sql("""
                update payment set status = 'CANCELLED', cancelled_by = :user, cancelled_at = now(),
                                   cancel_reason = 'Kaçak'
                where id = :id
                """).param("user", a.ownerId()).param("id", collectionOfB).update());
        assertThat(cancelled).isZero();

        assertDebtOfBUntouched();
    }

    // --- Yardımcılar ---

    private void assertDebtOfBUntouched() {
        assertThat(inShop(b, () -> ledger.balance(customerOfB))).isEqualByComparingTo("8999.00");
        assertThat(inShop(b, () -> payments.get(collectionOfB)).isCancelled()).isFalse();
        assertThat(inShop(b, () -> paymentRepository.count())).isEqualTo(1);
    }

    private <T> T inShop(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
