package app.shop.web.debts;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import app.shop.ledger.LedgerService;
import app.shop.payment.Payment;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentRepository;
import app.shop.payment.PaymentService;
import app.shop.payment.PaymentStatus;
import app.shop.sale.SalePayment;
import app.shop.sale.SaleService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.HtmlForm;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Veresiye listesi, tahsilat al, tahsilat iptali ve müşteri sayfasındaki ekstre. */
class DebtFlowTest extends IntegrationTest {

    private static final String FORM = "tahsilat-formu";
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
    SaleService sales;

    Shop shop;
    MockHttpSession owner;
    MockHttpSession staff;
    /** Hasan Öztürk, 0532 111 22 33; 6.500,00 TL veresiye borcu. */
    long hasan;
    long tire;
    long service;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        staff = logins.asStaff(shop);
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        service = fixtures.createService(shop, "Balans ayarı", "150");
        hasan = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        fixtures.createSale(shop, hasan, null, CREDIT, line(tire, 2, "3250"));
    }

    // --- Veresiye listesi ---

    @Test
    void debtList_showsTotal_andDebtorsLargestFirst_withCollectAndCallButtons() throws Exception {
        long zeynep = fixtures.createCustomer(shop, "Zeynep Kara");
        fixtures.createSale(shop, zeynep, null, CREDIT, line(service, 1, "150"));
        long paidUp = fixtures.createCustomer(shop, "Borcu Kapanan");
        fixtures.createSale(shop, paidUp, null, CREDIT, line(service, 1, "150"));
        fixtures.collect(shop, paidUp, "150");

        String page = page("/veresiye", staff);

        assertThat(page).contains("Toplam alacak").contains("6.650,00 TL").containsPattern(">2</span>\\s*müşteri");
        assertThat(page.indexOf("Hasan Öztürk")).isPositive().isLessThan(page.indexOf("Zeynep Kara"));
        assertThat(page).contains("6.500,00 TL").contains("150,00 TL").doesNotContain("Borcu Kapanan");
        assertThat(page).contains("href=\"/musteriler/" + hasan + "/tahsilat?donus=veresiye\"")
                .contains("href=\"tel:+905321112233\"").contains("0532 111 22 33")
                .contains("href=\"/musteriler/" + hasan + "\"");
        // Telefonu olmayan müşteride "Ara" düğmesi yoktur.
        assertThat(page).doesNotContain("href=\"tel:+90null\"");
    }

    @Test
    void debtList_withoutDebtors_saysSo() throws Exception {
        fixtures.collect(shop, hasan, "6500");

        assertThat(page("/veresiye", staff)).contains("Borcu olan müşteri yok.").doesNotContain("Toplam alacak");
    }

    @Test
    void homeAndMenu_linkToDebts() throws Exception {
        String home = page("/", staff);

        assertThat(home).contains("href=\"/veresiye\" class=\"tile").contains("Borçlular, tahsilat");
    }

    // --- Tahsilat al ---

    @Test
    void collectForm_showsTheDebt_andCashIsTheDefault() throws Exception {
        HtmlForm form = openForm(hasan, null);

        assertThat(html).contains("Hasan Öztürk").contains("6.500,00 TL").contains("Tamamı: 6.500,00 TL")
                .contains("data-fill-value=\"6.500,00\"").contains("data-fill=\"amount\"");
        assertThat(form.get("method")).isEqualTo("CASH");
        assertThat(form.get("amount")).isEmpty();
        assertThat(form.get("requestId")).matches("[0-9a-f-]{36}");

        // Betik çalışmazsa "Tamamı" bağlantısı formu tutar dolu açar.
        assertThat(html).contains("href=\"/musteriler/" + hasan + "/tahsilat?tamami=1\"");
        HtmlForm filled = HtmlForm.of(page("/musteriler/" + hasan + "/tahsilat?tamami=1", staff), FORM);
        assertThat(filled.get("amount")).isEqualTo("6.500,00");
    }

    @Test
    void staffCollectsPartOfTheDebt_andReturnsToTheCustomerPage() throws Exception {
        HtmlForm form = openForm(hasan, null).set("amount", "1.000,50").set("method", "CARD")
                .set("note", "Oğlu getirdi");

        save(form)
                .andExpect(redirectedUrl("/musteriler/" + hasan))
                .andExpect(flash().attribute("notice", "Tahsilat alındı: 1.000,50 TL. Kalan borç: 5.499,50 TL."));

        List<Payment> collected = collectionsOf(hasan);
        assertThat(collected).hasSize(1);
        assertThat(collected.get(0).getAmount()).isEqualByComparingTo("1000.50");
        assertThat(collected.get(0).getMethod()).isEqualTo(PaymentMethod.CARD);
        assertThat(collected.get(0).getNote()).isEqualTo("Oğlu getirdi");
        assertThat(collected.get(0).getCreatedBy()).isEqualTo(shop.staffId());
        assertThat(balance()).isEqualByComparingTo("5499.50");
    }

    @Test
    void collectingTheWholeDebt_fromTheDebtList_returnsToTheDebtList() throws Exception {
        HtmlForm form = openForm(hasan, "veresiye");
        assertThat(form.get("back")).isEqualTo("veresiye");
        assertThat(html).contains("href=\"/veresiye\"")
                .contains("href=\"/musteriler/" + hasan + "/tahsilat?tamami=1&amp;donus=veresiye\"");

        save(form.set("amount", "6.500"))
                .andExpect(redirectedUrl("/veresiye"))
                .andExpect(flash().attribute("notice", "Tahsilat alındı: 6.500,00 TL. Borç kapandı."));

        assertThat(balance()).isEqualByComparingTo("0");
    }

    @ParameterizedTest
    @EnumSource(PaymentMethod.class)
    void eachMethodButton_isRecorded(PaymentMethod method) throws Exception {
        save(openForm(hasan, null).set("amount", "100").set("method", method.name()))
                .andExpect(status().is3xxRedirection());

        assertThat(collectionsOf(hasan)).extracting(Payment::getMethod).containsExactly(method);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "''         | Tutar boş olamaz",
            "yüz        | Tutarı rakamla yazın, ör. 1.000 ya da 1.000,50",
            "0          | Tutar sıfırdan büyük olmalı",
            "-5         | Tutarı rakamla yazın, ör. 1.000 ya da 1.000,50",
            "6.500,01   | Müşterinin borcu 6.500,00 TL; bundan fazla tahsilat alınamaz",
            "10,555     | Tutarı rakamla yazın, ör. 1.000 ya da 1.000,50" })
    void invalidAmount_isRefused_withAMessage(String amount, String message) throws Exception {
        HtmlForm shown = refused(openForm(hasan, null).set("amount", amount), message);

        assertThat(shown.get("requestId")).isNotEmpty();
        assertThat(collectionsOf(hasan)).isEmpty();
    }

    @Test
    void unknownMethod_andTooLongNote_areRefused() throws Exception {
        HtmlForm form = openForm(hasan, null).set("amount", "100");

        refused(form.set("method", "CREDIT"), "Ödeme yöntemini seçin: Nakit, Kart ya da Havale");
        refused(form.set("method", "CASH").set("note", "x".repeat(501)), "Not en fazla 500 karakter olabilir");

        assertThat(collectionsOf(hasan)).isEmpty();
    }

    @Test
    void customerWithoutDebt_getsNoForm() throws Exception {
        long noDebt = fixtures.createCustomer(shop, "Borçsuz Müşteri");

        String page = page("/musteriler/" + noDebt + "/tahsilat", staff);

        assertThat(page).contains("Bu müşterinin borcu yok; tahsilat alınamaz.").doesNotContain("id=\"" + FORM + "\"");
        // Elle gönderilen form da reddedilir.
        mvc.perform(post("/musteriler/" + noDebt + "/tahsilat").session(staff).with(csrf()).param("amount", "10")
                        .param("method", "CASH"))
                .andExpect(status().isOk());
        assertThat(collectionsOf(noDebt)).isEmpty();
    }

    @Test
    void submittingTheSameFormTwice_writesOneCollection() throws Exception {
        HtmlForm form = openForm(hasan, null).set("amount", "6.500");

        save(form).andExpect(redirectedUrl("/musteriler/" + hasan));
        // Borç kapandı; ikinci gönderim borç hatası değil "zaten kaydedildi" iletisi alır.
        save(form)
                .andExpect(redirectedUrl("/musteriler/" + hasan))
                .andExpect(flash().attribute("notice", "Bu tahsilat zaten kaydedilmişti; ikinci kez işlenmedi."));

        assertThat(collectionsOf(hasan)).hasSize(1);
    }

    @Test
    void sameFormSentAtTheSameMoment_writesOneCollection() throws Exception {
        HtmlForm form = openForm(hasan, null).set("amount", "1.000");

        List<Integer> statuses = runConcurrently(4, () -> save(form).andReturn().getResponse().getStatus());

        assertThat(statuses).containsOnly(302);
        assertThat(collectionsOf(hasan)).hasSize(1);
        assertThat(balance()).isEqualByComparingTo("5500.00");
    }

    @Test
    void twoFormsTogetherAboveTheDebt_secondIsRefusedWithTheCurrentDebt() throws Exception {
        HtmlForm first = openForm(hasan, null).set("amount", "4.000");
        HtmlForm second = openForm(hasan, null).set("amount", "4.000");

        save(first).andExpect(status().is3xxRedirection());
        refused(second, "Müşterinin borcu 2.500,00 TL; bundan fazla tahsilat alınamaz");

        assertThat(balance()).isEqualByComparingTo("2500.00");
    }

    @Test
    void twoFormsAboveTheDebtAtTheSameMoment_oneIsSaved_andTheOtherToldTheCurrentDebt() throws Exception {
        List<HtmlForm> forms = List.of(openForm(hasan, null).set("amount", "4.000"),
                openForm(hasan, null).set("amount", "4.000"));
        AtomicInteger next = new AtomicInteger();

        List<String> results = runConcurrently(2, () -> {
            var response = save(forms.get(next.getAndIncrement())).andReturn().getResponse();
            return response.getStatus() + (response.getStatus() == 200 ? ":" + response.getContentAsString() : "");
        });

        assertThat(results).filteredOn(result -> result.equals("302")).hasSize(1);
        assertThat(results).filteredOn(result -> result.startsWith("200:")).singleElement().asString()
                .contains("Müşterinin borcu 2.500,00 TL; bundan fazla tahsilat alınamaz");
        assertThat(balance()).isEqualByComparingTo("2500.00");
    }

    @Test
    void collect_needsLogin_andCsrfToken() throws Exception {
        mvc.perform(get("/veresiye")).andExpect(redirectedUrl("/giris"));
        mvc.perform(get("/musteriler/" + hasan + "/tahsilat")).andExpect(redirectedUrl("/giris"));

        mvc.perform(openForm(hasan, null).set("amount", "100").post("/musteriler/" + hasan + "/tahsilat")
                .session(staff)).andExpect(redirectedUrl("/giris?sure"));
        assertThat(collectionsOf(hasan)).isEmpty();
    }

    @Test
    void unknownCustomer_is404() throws Exception {
        mvc.perform(get("/musteriler/999999999/tahsilat").session(staff)).andExpect(status().isNotFound());
        mvc.perform(post("/musteriler/999999999/tahsilat").session(staff).with(csrf()).param("amount", "10"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/tahsilatlar/999999999/iptal").session(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/tahsilatlar/999999999/iptal").session(owner).with(csrf()).param("reason", "x"))
                .andExpect(status().isNotFound());
    }

    // --- Müşteri sayfası: bakiye ve ekstre ---

    @Test
    void customerPage_showsDebt_collectButton_andStatement() throws Exception {
        long saleId = inShop(() -> sales.createdBetween(Instant.EPOCH, Instant.now().plusSeconds(60)))
                .get(0).getId();
        long saleNo = inShop(() -> sales.get(saleId)).getSaleNo();
        fixtures.collect(shop, hasan, "1000", PaymentMethod.TRANSFER);

        String page = page("/musteriler/" + hasan, staff);

        assertThat(page).contains("Bakiye").contains("5.500,00 TL").contains("borçlu")
                .containsPattern("href=\"/musteriler/" + hasan + "/tahsilat\"\\s+class=\"btn-primary")
                .containsPattern("class=\"mt-4 btn-secondary\">Araç ekle");
        assertThat(page).contains("Hesap ekstresi").contains("href=\"/satislar/" + saleId + "\"")
                .contains("Satış " + saleNo).contains("+6.500,00 TL").contains("Tahsilat · Havale")
                .contains("−1.000,00 TL");
        // Yürüyen bakiye: tahsilattan sonra 5.500, satıştan sonra 6.500.
        assertThat(page.indexOf("Tahsilat · Havale")).isLessThan(page.indexOf("Satış " + saleNo + "<"));
        // Çalışan tahsilat iptal bağlantısı görmez.
        assertThat(page).doesNotContain("/tahsilatlar/").doesNotContain("Tahsilatı iptal et");
    }

    @Test
    void customerPage_withoutDebt_hasAddVehicleAsMainAction() throws Exception {
        long noDebt = fixtures.createCustomer(shop, "Borçsuz Müşteri");

        String page = page("/musteriler/" + noDebt, staff);

        assertThat(page).contains("Borcu yok").contains("Henüz satış ya da tahsilat yok.")
                .containsPattern("class=\"mt-4 btn-primary\">Araç ekle")
                .doesNotContain("/tahsilat\"");
    }

    @Test
    void customerPage_showsWhenTheShopOwesTheCustomer() throws Exception {
        fixtures.collect(shop, hasan, "6500");
        long saleId = inShop(() -> sales.createdBetween(Instant.EPOCH, Instant.now().plusSeconds(60)))
                .get(0).getId();
        inShop(() -> sales.cancel(saleId, "Lastikler iade edildi", shop.ownerId()));

        String page = page("/musteriler/" + hasan, owner);

        assertThat(page).contains("alacaklı").contains("6.500,00 TL").contains("Dükkân müşteriye bu tutarı borçlu")
                .contains("6.500,00 TL alacaklı").doesNotContain("-6.500,00")
                .contains(">iptal<").contains("İptal nedeni: Lastikler iade edildi");
    }

    @Test
    void customerPage_withLongHistory_showsCarriedBalance() throws Exception {
        for (int i = 0; i < LedgerService.STATEMENT_LIMIT; i++) {
            fixtures.collect(shop, hasan, "1");
        }

        String page = page("/musteriler/" + hasan, staff);

        // 101 hareketin en eskisi (6.500 TL'lik satış) devreden bakiyeye girer.
        assertThat(page).contains("Devreden bakiye").contains("6.500,00 TL").contains("6.400,00 TL");
        assertThat(page).doesNotContain("href=\"/satislar/");
    }

    // --- Tahsilat iptali ---

    @Test
    void ownerCancelsACollection_withAReason_andTheDebtComesBack() throws Exception {
        long paymentId = fixtures.collect(shop, hasan, "1000");
        String customerPage = page("/musteriler/" + hasan, owner);
        assertThat(customerPage).contains("href=\"/tahsilatlar/" + paymentId + "/iptal\"");

        assertThat(page("/tahsilatlar/" + paymentId + "/iptal", owner)).contains("Hasan Öztürk")
                .contains("1.000,00 TL").contains("Nakit").contains("İptal geri alınamaz");
        String refused = mvc.perform(post("/tahsilatlar/" + paymentId + "/iptal").session(owner).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(refused).contains("İptal nedeni boş olamaz");
        assertThat(balance()).isEqualByComparingTo("5500.00");

        mvc.perform(post("/tahsilatlar/" + paymentId + "/iptal").session(owner).with(csrf())
                        .param("reason", "Yanlış müşteriye girildi"))
                .andExpect(redirectedUrl("/musteriler/" + hasan))
                .andExpect(flash().attribute("notice", "Tahsilat iptal edildi; tutarı müşterinin borcuna geri eklendi."));

        assertThat(balance()).isEqualByComparingTo("6500.00");
        Payment payment = inShop(() -> payments.get(paymentId));
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(payment.getCancelledBy()).isEqualTo(shop.ownerId());
        assertThat(page("/musteriler/" + hasan, owner)).contains("İptal nedeni: Yanlış müşteriye girildi")
                .doesNotContain("href=\"/tahsilatlar/" + paymentId + "/iptal\"");

        // İkinci kez işlenmez; nedensiz gönderimde de neden hatası değil bu ileti çıkar.
        mvc.perform(post("/tahsilatlar/" + paymentId + "/iptal").session(owner).with(csrf()).param("reason", "Tekrar"))
                .andExpect(flash().attribute("notice", "Bu tahsilat zaten iptal edilmiş."));
        mvc.perform(post("/tahsilatlar/" + paymentId + "/iptal").session(owner).with(csrf()))
                .andExpect(redirectedUrl("/musteriler/" + hasan))
                .andExpect(flash().attribute("notice", "Bu tahsilat zaten iptal edilmiş."));
        mvc.perform(get("/tahsilatlar/" + paymentId + "/iptal").session(owner))
                .andExpect(redirectedUrl("/musteriler/" + hasan))
                .andExpect(flash().attribute("notice", "Bu tahsilat zaten iptal edilmiş."));
        assertThat(balance()).isEqualByComparingTo("6500.00");
    }

    @Test
    void staffCannotCancelACollection() throws Exception {
        long paymentId = fixtures.collect(shop, hasan, "1000");

        mvc.perform(get("/tahsilatlar/" + paymentId + "/iptal").session(staff)).andExpect(status().isForbidden());
        mvc.perform(post("/tahsilatlar/" + paymentId + "/iptal").session(staff).with(csrf()).param("reason", "x"))
                .andExpect(status().isForbidden());

        assertThat(inShop(() -> payments.get(paymentId)).isCancelled()).isFalse();
    }

    @Test
    void moneyTakenWithASale_isCancelledThroughTheSale() throws Exception {
        long saleId = fixtures.createSale(shop, hasan, null,
                new SalePayment.Credit(new BigDecimal("500"), PaymentMethod.CASH), line(service, 1, "600"));
        long paymentId = inShop(() -> paymentRepository.findBySaleIdOrderById(saleId)).get(0).getId();

        assertThat(page("/musteriler/" + hasan, owner)).contains("Satışta alınan · Nakit")
                .doesNotContain("href=\"/tahsilatlar/" + paymentId + "/iptal\"");
        for (var request : List.of(get("/tahsilatlar/" + paymentId + "/iptal"),
                post("/tahsilatlar/" + paymentId + "/iptal").with(csrf()).param("reason", "Deneme"))) {
            mvc.perform(request.session(owner))
                    .andExpect(redirectedUrl("/satislar/" + saleId))
                    .andExpect(flash().attribute("warning",
                            "Bu para satışla birlikte alındı; geri almak için satışı iptal edin."));
        }
        assertThat(inShop(() -> payments.get(paymentId)).isCancelled()).isFalse();
    }

    // --- Yardımcılar ---

    /** Son açılan ya da dönen sayfanın HTML'i. */
    String html;

    private HtmlForm openForm(long customerId, String back) throws Exception {
        String url = "/musteriler/" + customerId + "/tahsilat" + (back == null ? "" : "?donus=" + back);
        html = page(url, staff);
        return HtmlForm.of(html, FORM);
    }

    private ResultActions save(HtmlForm form) throws Exception {
        return mvc.perform(form.post("/musteriler/" + hasan + "/tahsilat").session(staff).with(csrf()));
    }

    private HtmlForm refused(HtmlForm form, String message) throws Exception {
        html = save(form).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains(message);
        return HtmlForm.of(html, FORM);
    }

    private String page(String url, MockHttpSession session) throws Exception {
        return mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private List<Payment> collectionsOf(long customerId) {
        return inShop(() -> paymentRepository.findAll()).stream()
                .filter(payment -> payment.isCollection() && payment.getCustomerId() == customerId)
                .toList();
    }

    private BigDecimal balance() {
        return inShop(() -> ledger.balance(hasan));
    }

    private static <T> List<T> runConcurrently(int threads, Callable<T> task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
