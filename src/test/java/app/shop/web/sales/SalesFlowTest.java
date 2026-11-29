package app.shop.web.sales;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.shop.payment.Payment;
import app.shop.payment.PaymentMethod;
import app.shop.payment.PaymentRepository;
import app.shop.payment.PaymentStatus;
import app.shop.product.ProductService;
import app.shop.sale.Sale;
import app.shop.sale.SalePayment;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.HtmlUtils;

/** Fiş sayfası, satış listesi ve satış iptali. */
class SalesFlowTest extends IntegrationTest {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final SalePayment CASH = new SalePayment.Paid(PaymentMethod.CASH);
    private static final Pattern WHATSAPP_LINK = Pattern.compile("href=\"(https://wa\\.me/[^\"]*)\"");

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    SaleService sales;

    @Autowired
    PaymentRepository paymentRepository;

    @Autowired
    ProductService products;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop shop;
    MockHttpSession owner;
    MockHttpSession staff;
    /** Lastik: stokta 10 adet, 3.250,00 TL. */
    long tire;
    /** Hizmet: 150,00 TL. */
    long service;
    /** Hasan Öztürk, 0532 111 22 33, aracı 34 ABC 123. */
    long customerId;
    long vehicleId;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        staff = logins.asStaff(shop);
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        service = fixtures.createService(shop, "Balans ayarı", "150");
        customerId = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        vehicleId = fixtures.createVehicle(shop, customerId, "34 abc 123");
    }

    // --- Fiş ---

    @Test
    void receipt_showsShopLinesTotalsPaymentAndCustomer() throws Exception {
        long saleId = fixtures.createSale(shop, customerId, vehicleId, CASH, line(tire, 2, "3250"), line(service, 1, "150"));

        String page = page("/satislar/" + saleId, staff);

        assertThat(page).contains(shop.name()).contains("Satış no:")
                .contains("Lassa Snoways 4 205/55 R16 91H").contains("3.250,00 TL").contains("6.500,00 TL")
                .contains("Balans ayarı").contains("150,00 TL")
                .contains("6.650,00 TL").contains("1.108,33 TL")
                .contains(">Nakit<")
                .contains("Hasan Öztürk").contains("34 ABC 123")
                .contains("href=\"/musteriler/" + customerId + "\"")
                .contains("Bilgi fişidir, mali belge değildir.")
                .contains(shop.name() + " Çalışanı")
                .contains("data-print").contains("href=\"/satis/yeni\"");
        assertThat(page).doesNotContain(">Kalan<").doesNotContain(">Alınan<")
                .doesNotContain("Bu satış iptal edildi").doesNotContain("İPTAL EDİLDİ");
    }

    @Test
    void receipt_ofCreditSale_showsWhatWasPaidAndWhatRemains() throws Exception {
        long partial = fixtures.createSale(shop, customerId, null,
                new SalePayment.Credit(new BigDecimal("1000"), PaymentMethod.CARD), line(tire, 2, "3250"));
        long unpaid = fixtures.createSale(shop, customerId, null, new SalePayment.Credit(BigDecimal.ZERO, null),
                line(service, 1, "150"));

        assertThat(page("/satislar/" + partial, staff)).contains(">Veresiye<")
                .contains(">Alınan<").contains("1.000,00 TL").contains(">Kalan<").contains("5.500,00 TL");
        assertThat(page("/satislar/" + unpaid, staff)).contains(">Veresiye<").contains(">Kalan<")
                .doesNotContain(">Alınan<");
    }

    @Test
    void whatsappLink_goesToTheCustomersMobile_andCarriesTheReceipt() throws Exception {
        long saleId = fixtures.createSale(shop, customerId, vehicleId, CASH, line(tire, 2, "3250"), line(service, 1, "150"));

        String link = whatsappLink(page("/satislar/" + saleId, staff));

        assertThat(link).startsWith("https://wa.me/905321112233?text=");
        String text = URLDecoder.decode(link.substring(link.indexOf("?text=") + 6), StandardCharsets.UTF_8);
        assertThat(text).contains(shop.name()).contains("Lassa Snoways 4 205/55 R16 91H").contains("6.650,00 TL")
                .contains("34 ABC 123").contains("Nakit");
    }

    @Test
    void whatsappLink_hasNoNumber_withoutACustomerMobile() throws Exception {
        long retail = fixtures.createSale(shop, null, null, CASH, line(service, 1, "150"));
        long landlineCustomer = fixtures.createCustomer(shop, "Sabit Hatlı", "0212 555 44 33");
        long landline = fixtures.createSale(shop, landlineCustomer, null, CASH, line(service, 1, "150"));

        String retailPage = page("/satislar/" + retail, staff);
        assertThat(whatsappLink(retailPage)).startsWith("https://wa.me/?text=");
        assertThat(retailPage).doesNotContain("Müşteri:");
        assertThat(whatsappLink(page("/satislar/" + landline, staff))).startsWith("https://wa.me/?text=");
    }

    @Test
    void unknownSale_is404() throws Exception {
        mvc.perform(get("/satislar/999999999").session(owner)).andExpect(status().isNotFound());
        mvc.perform(get("/satislar/999999999/iptal").session(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/satislar/999999999/iptal").session(owner).with(csrf()).param("reason", "Deneme"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/satislar/abc").session(owner)).andExpect(status().isNotFound());
    }

    // --- İptal ---

    @Test
    void cancel_isForTheOwnerOnly() throws Exception {
        long saleId = fixtures.createSale(shop, null, null, CASH, line(tire, 2, "3250"));

        assertThat(page("/satislar/" + saleId, owner)).contains("href=\"/satislar/" + saleId + "/iptal\"");
        assertThat(page("/satislar/" + saleId, staff)).doesNotContain("/iptal").doesNotContain("Satışı iptal et");

        mvc.perform(get("/satislar/" + saleId + "/iptal").session(staff)).andExpect(status().isForbidden());
        mvc.perform(post("/satislar/" + saleId + "/iptal").session(staff).with(csrf()).param("reason", "Yetkisiz"))
                .andExpect(status().isForbidden());

        assertThat(inShop(() -> sales.get(saleId)).getStatus()).isEqualTo(SaleStatus.COMPLETED);
        assertThat(quantityOf(tire)).isEqualTo(8);
    }

    @Test
    void ownerCancelsWithAReason_stockAndPaymentAreReversed_andTheReceiptSaysSo() throws Exception {
        long saleId = fixtures.createSale(shop, customerId, vehicleId, CASH, line(tire, 2, "3250"), line(service, 1, "150"));

        assertThat(page("/satislar/" + saleId + "/iptal", owner)).contains("İptal nedeni").contains("6.650,00 TL")
                .contains("İptal geri alınamaz");

        // Neden yazılmadan iptal edilmez.
        String refused = mvc.perform(post("/satislar/" + saleId + "/iptal").session(owner).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(refused).contains("İptal nedeni boş olamaz");
        mvc.perform(post("/satislar/" + saleId + "/iptal").session(owner).with(csrf()).param("reason", "x".repeat(501)))
                .andExpect(status().isOk());
        assertThat(inShop(() -> sales.get(saleId)).getStatus()).isEqualTo(SaleStatus.COMPLETED);
        assertThat(quantityOf(tire)).isEqualTo(8);

        mvc.perform(post("/satislar/" + saleId + "/iptal").session(owner).with(csrf())
                        .param("reason", "Müşteri vazgeçti"))
                .andExpect(redirectedUrl("/satislar/" + saleId))
                .andExpect(flash().attribute("notice",
                        "Satış iptal edildi. Stok geri eklendi, bu satışta alınan tahsilat iptal edildi."));

        Sale sale = inShop(() -> sales.get(saleId));
        assertThat(sale.getStatus()).isEqualTo(SaleStatus.CANCELLED);
        assertThat(sale.getCancelledBy()).isEqualTo(shop.ownerId());
        assertThat(sale.getCancelReason()).isEqualTo("Müşteri vazgeçti");
        assertThat(quantityOf(tire)).isEqualTo(10);
        assertThat(paymentsOf(saleId)).extracting(Payment::getStatus).containsExactly(PaymentStatus.CANCELLED);

        String receipt = page("/satislar/" + saleId, owner);
        assertThat(receipt).contains("Bu satış iptal edildi.").contains("Neden: Müşteri vazgeçti")
                .contains(shop.name() + " Sahibi").contains("İPTAL EDİLDİ")
                // Satışın nasıl ödendiği ve tutarı fişte kalır.
                .contains("6.650,00 TL").contains(">Nakit<");
        assertThat(receipt).doesNotContain("Satışı iptal et");
        String shared = URLDecoder.decode(whatsappLink(receipt), StandardCharsets.UTF_8);
        assertThat(shared).contains("*İPTAL EDİLDİ*");
    }

    @Test
    void cancellingTwice_doesNothingTheSecondTime() throws Exception {
        long saleId = fixtures.createSale(shop, null, null, CASH, line(tire, 2, "3250"));
        mvc.perform(post("/satislar/" + saleId + "/iptal").session(owner).with(csrf()).param("reason", "İlk"))
                .andExpect(redirectedUrl("/satislar/" + saleId));

        mvc.perform(post("/satislar/" + saleId + "/iptal").session(owner).with(csrf()).param("reason", "İkinci"))
                .andExpect(redirectedUrl("/satislar/" + saleId))
                .andExpect(flash().attribute("notice", "Bu satış zaten iptal edilmiş."));
        mvc.perform(get("/satislar/" + saleId + "/iptal").session(owner))
                .andExpect(redirectedUrl("/satislar/" + saleId))
                .andExpect(flash().attribute("notice", "Bu satış zaten iptal edilmiş."));

        assertThat(quantityOf(tire)).isEqualTo(10);
        assertThat(inShop(() -> sales.get(saleId)).getCancelReason()).isEqualTo("İlk");
    }

    @Test
    void cancel_needsCsrfToken() throws Exception {
        long saleId = fixtures.createSale(shop, null, null, CASH, line(tire, 2, "3250"));

        mvc.perform(post("/satislar/" + saleId + "/iptal").session(owner).param("reason", "Deneme"))
                .andExpect(redirectedUrl("/giris?sure"));

        assertThat(inShop(() -> sales.get(saleId)).getStatus()).isEqualTo(SaleStatus.COMPLETED);
    }

    // --- Satış listesi ---

    @Test
    void list_showsTodaysSalesNewestFirst_andTotalsLeaveOutCancelledOnes() throws Exception {
        long cash = fixtures.createSale(shop, null, null, CASH, line(service, 1, "150"));
        long credit = fixtures.createSale(shop, customerId, vehicleId, new SalePayment.Credit(BigDecimal.ZERO, null),
                line(tire, 1, "3250"));
        long cancelled = fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CARD),
                line(service, 2, "150"));
        inShop(() -> sales.cancel(cancelled, "Yanlış girildi", shop.ownerId()));

        String page = page("/satislar", staff);

        assertThat(page).contains("Bugün");
        assertThat(page.indexOf(link(cancelled))).isPositive().isLessThan(page.indexOf(link(credit)));
        assertThat(page.indexOf(link(credit))).isLessThan(page.indexOf(link(cash)));
        // Özet: iptal edilen satış sayılmaz (150 + 3.250).
        assertThat(page).containsPattern(">2</span>\\s*satış").contains("3.400,00 TL");
        assertThat(page).contains(">iptal<").contains(">Veresiye<").contains(">Nakit<").contains(">Kart<")
                .contains("Hasan Öztürk").contains("34 ABC 123").contains("300,00 TL");
        assertThat(page).doesNotContain("Bu gün için kayıtlı satış yok");
    }

    @Test
    void list_ofAnotherDay_isEmpty_andOnlyPastDaysCanBeBrowsed() throws Exception {
        fixtures.createSale(shop, null, null, CASH, line(service, 1, "150"));
        LocalDate today = LocalDate.now(ISTANBUL);

        String yesterday = page("/satislar?gun=" + today.minusDays(1), staff);
        assertThat(yesterday).contains("Bu gün için kayıtlı satış yok.")
                .contains("href=\"/satislar?gun=" + today + "\"")
                .contains("href=\"/satislar?gun=" + today.minusDays(2) + "\"");
        assertThat(yesterday).doesNotContain("150,00 TL");

        // Bugünden ileri gidilmez; tanınmayan ya da gelecekteki gün bugünü gösterir.
        for (String url : new String[] { "/satislar", "/satislar?gun=bozuk", "/satislar?gun=" + today.plusDays(3),
                "/satislar?gun=-5000-01-01", "/satislar?gun=-999999999-01-01", "/satislar?gun=1999-12-31" }) {
            String shown = page(url, staff);
            assertThat(shown).as(url).contains("Bugün").contains("150,00 TL")
                    .doesNotContain("href=\"/satislar?gun=" + today.plusDays(1) + "\"");
        }
    }

    @Test
    void list_usesIstanbulDayBoundaries() throws Exception {
        // 10 Ocak 21:30 UTC, İstanbul'da 11 Ocak 00:30'dur.
        Long saleId = inShopTx(() -> jdbc.sql("""
                insert into sale (tenant_id, sale_no, total_gross, total_vat, created_by, created_at)
                values (:tenant, app_next_counter('SALE_NO'), 100, 16.67, :user, :createdAt)
                returning id
                """).param("tenant", shop.tenantId()).param("user", shop.staffId())
                .param("createdAt", OffsetDateTime.parse("2026-01-10T21:30:00Z"))
                .query(Long.class).single());

        assertThat(page("/satislar?gun=2026-01-11", staff)).contains(link(saleId)).contains("00:30");
        assertThat(page("/satislar?gun=2026-01-10", staff)).doesNotContain(link(saleId));
        assertThat(page("/satislar/" + saleId, staff)).contains("11.01.2026 00:30");
    }

    @Test
    void salesPages_needLogin() throws Exception {
        long saleId = fixtures.createSale(shop, null, null, CASH, line(service, 1, "150"));

        for (String url : new String[] { "/satislar", "/satislar/" + saleId, "/satislar/" + saleId + "/iptal" }) {
            mvc.perform(get(url)).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/giris"));
        }
    }

    // --- Yardımcılar ---

    private String page(String url, MockHttpSession session) throws Exception {
        return mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** Satış listesindeki satırın bağlantısı. */
    private static String link(long saleId) {
        return "href=\"/satislar/" + saleId + "\"";
    }

    private static String whatsappLink(String page) {
        Matcher link = WHATSAPP_LINK.matcher(page);
        assertThat(link.find()).as("sayfada WhatsApp bağlantısı olmalı").isTrue();
        return HtmlUtils.htmlUnescape(link.group(1));
    }

    private List<Payment> paymentsOf(long saleId) {
        return inShop(() -> paymentRepository.findBySaleIdOrderById(saleId));
    }

    private int quantityOf(long productId) {
        return inShop(() -> products.get(productId).getQuantity());
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
