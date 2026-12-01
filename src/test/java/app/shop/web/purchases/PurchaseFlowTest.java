package app.shop.web.purchases;

import static app.shop.support.PurchaseFixtures.item;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.function.Supplier;

import app.shop.payment.PaymentMethod;
import app.shop.product.ProductService;
import app.shop.purchase.PayablesService;
import app.shop.purchase.PurchaseService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.support.PurchaseFixtures;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Alış ve tedarikçi ekranları. Yalnızca dükkân sahibi; başka dükkânın kaydı 404. */
class PurchaseFlowTest extends IntegrationTest {

    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Europe/Istanbul"));

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    PurchaseFixtures purchaseFixtures;

    @Autowired
    Logins logins;

    @Autowired
    ProductService products;

    @Autowired
    PurchaseService purchases;

    @Autowired
    PayablesService payables;

    Shop shop;
    MockHttpSession owner;
    MockHttpSession staff;
    long tire;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        staff = logins.asStaff(shop);
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 2);
    }

    @Test
    void owner_addsSupplier_entersPurchase_paysIt_andSeesItEverywhere() throws Exception {
        String created = mvc.perform(post("/tedarikciler").session(owner).with(csrf())
                        .param("name", "Lastik Dağıtım A.Ş.").param("paymentTermDays", "60")
                        .param("phone", "0212 555 66 77"))
                .andExpect(redirectedUrlPattern("/tedarikciler/*")).andReturn().getResponse().getRedirectedUrl();
        long supplier = Long.parseLong(created.substring(created.lastIndexOf('/') + 1));

        // Satır ekle: alış fiyatı boş gelir (ürünün alış fiyatı yok); sonra kaydet.
        String form = page(post("/alis/yeni/guncelle").session(owner).with(csrf())
                .param("supplierId", Long.toString(supplier)).param("invoiceDate", TODAY.toString())
                .param("payment", "TERM").param("op", "add:" + tire));
        assertThat(form).contains("Lassa Snoways 4 205/55 R16 91H").contains("Stokta 2")
                .contains("tedarikçinin vadesi 60 gün");

        String purchaseUrl = mvc.perform(post("/alis").session(owner).with(csrf())
                        .param("requestId", UUID.randomUUID().toString())
                        .param("supplierId", Long.toString(supplier)).param("documentNo", "ABC2026000123")
                        .param("invoiceDate", TODAY.toString()).param("payment", "TERM")
                        .param("lines[0].productId", Long.toString(tire)).param("lines[0].quantity", "4")
                        .param("lines[0].unitCost", "2.500"))
                .andExpect(redirectedUrlPattern("/alislar/*")).andReturn().getResponse().getRedirectedUrl();

        assertThat(inShop(() -> products.get(tire)).getQuantity()).isEqualTo(6);
        assertThat(page(get(purchaseUrl).session(owner))).contains("ABC2026000123").contains("10.000,00 TL")
                .contains("Kalan 10.000,00 TL").contains(fmt(TODAY.plusDays(60)));
        assertThat(page(get("/alislar").session(owner))).contains("Lastik Dağıtım A.Ş.").contains("10.000,00 TL");
        assertThat(page(get("/tedarikciler").session(owner))).contains("Lastik Dağıtım A.Ş.").contains("10.000,00 TL");
        assertThat(section(page(get("/").session(owner)), "odenecekler")).contains("10.000,00 TL")
                .contains("Lastik Dağıtım A.Ş.");

        mvc.perform(post("/tedarikciler/" + supplier + "/odeme").session(owner).with(csrf())
                        .param("requestId", UUID.randomUUID().toString()).param("amount", "4.000")
                        .param("method", "CASH"))
                .andExpect(redirectedUrlPattern("/tedarikciler/*"));
        String card = page(get("/tedarikciler/" + supplier).session(owner));
        assertThat(card).contains("6.000,00 TL").contains("Ödeme (Nakit)").contains("Ödenecek alışlar");
        // Nakit ödeme gün sonunda kasadan düşer.
        assertThat(page(get("/rapor/gun-sonu").session(owner))).contains("Tedarikçi ödemeleri").contains("4.000,00 TL");
    }

    @Test
    void staff_cannotOpenPurchaseScreens_orSeeThemInTheMenu() throws Exception {
        long supplier = purchaseFixtures.createSupplier(shop, "Lastik Dağıtım A.Ş.", 30);
        long purchase = purchaseFixtures.purchaseOnTerm(shop, supplier, TODAY, null, item(tire, 1, "2500"));

        for (String url : new String[] { "/alislar", "/alislar/" + purchase, "/alis/yeni", "/tedarikciler",
                "/tedarikciler/" + supplier, "/tedarikciler/yeni", "/tedarikciler/" + supplier + "/odeme" }) {
            mvc.perform(get(url).session(staff)).andExpect(status().isForbidden());
        }
        mvc.perform(post("/alis").session(staff).with(csrf()).param("supplierId", Long.toString(supplier)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/tedarikciler/" + supplier + "/odeme").session(staff).with(csrf()).param("amount", "1"))
                .andExpect(status().isForbidden());

        String home = page(get("/").session(staff));
        assertThat(home).doesNotContain("href=\"/alislar\"").doesNotContain("href=\"/tedarikciler\"")
                .doesNotContain("id=\"odenecekler\"").doesNotContain("2.500");
    }

    @Test
    void otherShopsRecords_are404_andNeverListed() throws Exception {
        Shop other = fixtures.createShop();
        long otherSupplier = purchaseFixtures.createSupplier(other, "Gizli Toptancı", 30);
        long otherTire = fixtures.createTire(other, "Gizli", "Desen", "195/65 R15", Season.SUMMER, "2000", 0);
        long otherPurchase = purchaseFixtures.purchaseOnTerm(other, otherSupplier, TODAY, null, item(otherTire, 1, "999"));
        long otherPayment = purchaseFixtures.pay(other, otherSupplier, "100", PaymentMethod.CASH);

        for (String url : new String[] { "/alislar/" + otherPurchase, "/alislar/" + otherPurchase + "/iptal",
                "/tedarikciler/" + otherSupplier, "/tedarikciler/" + otherSupplier + "/duzenle",
                "/tedarikciler/" + otherSupplier + "/odeme", "/tedarikci-odemeleri/" + otherPayment + "/iptal",
                "/alis/yeni?tedarikci=" + otherSupplier }) {
            mvc.perform(get(url).session(owner)).andExpect(status().isNotFound());
        }
        mvc.perform(post("/alislar/" + otherPurchase + "/iptal").session(owner).with(csrf()).param("reason", "x"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/tedarikciler/" + otherSupplier).session(owner).with(csrf()).param("name", "Değişti"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/tedarikciler/" + otherSupplier + "/odeme").session(owner).with(csrf())
                .param("amount", "10").param("method", "CASH")).andExpect(status().isNotFound());
        mvc.perform(post("/tedarikci-odemeleri/" + otherPayment + "/iptal").session(owner).with(csrf())
                .param("reason", "x")).andExpect(status().isNotFound());
        mvc.perform(post("/alis").session(owner).with(csrf()).param("requestId", UUID.randomUUID().toString())
                .param("supplierId", Long.toString(otherSupplier)).param("invoiceDate", TODAY.toString())
                .param("payment", "TERM").param("lines[0].productId", Long.toString(tire))
                .param("lines[0].quantity", "1").param("lines[0].unitCost", "1")).andExpect(status().isNotFound());

        assertThat(page(get("/alislar").session(owner))).doesNotContain("Gizli");
        assertThat(page(get("/tedarikciler").session(owner))).doesNotContain("Gizli");
        assertThat(page(get("/").session(owner))).doesNotContain("Gizli");
        // Diğer dükkânın kaydı değişmedi.
        assertThat(TenantContext.callAsTenant(other.tenantId(), () -> purchases.get(otherPurchase)).isCancelled()).isFalse();
        assertThat(TenantContext.callAsTenant(other.tenantId(), () -> payables.balance(otherSupplier)))
                .isEqualByComparingTo("899.00");
    }

    @Test
    void sameFormTwice_writesOnePurchase() throws Exception {
        long supplier = purchaseFixtures.createSupplier(shop, "Lastik Dağıtım A.Ş.", 30);
        String requestId = UUID.randomUUID().toString();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post("/alis").session(owner).with(csrf()).param("requestId", requestId)
                            .param("supplierId", Long.toString(supplier)).param("invoiceDate", TODAY.toString())
                            .param("payment", "CASH").param("lines[0].productId", Long.toString(tire))
                            .param("lines[0].quantity", "2").param("lines[0].unitCost", "2500"))
                    .andExpect(redirectedUrlPattern("/alislar/*"));
        }
        assertThat(inShop(() -> purchases.recent(10))).hasSize(1);
        assertThat(inShop(() -> products.get(tire)).getQuantity()).isEqualTo(4);
        assertThat(inShop(() -> payables.balance(supplier))).isZero();
    }

    @Test
    void invalidPurchase_saysWhatToFix() throws Exception {
        long supplier = purchaseFixtures.createSupplier(shop, "Lastik Dağıtım A.Ş.", 30);
        long service = fixtures.createService(shop, "Balans ayarı", "150");

        String empty = page(post("/alis").session(owner).with(csrf()).param("requestId", UUID.randomUUID().toString())
                .param("invoiceDate", TODAY.plusDays(1).toString()).param("payment", "TERM"));
        assertThat(empty).contains("Tedarikçiyi seçin").contains("Fatura tarihi bugünden ileri olamaz")
                .contains("Alınan ürünleri ekleyin.");

        String withService = page(post("/alis/yeni/guncelle").session(owner).with(csrf())
                .param("supplierId", Long.toString(supplier)).param("invoiceDate", TODAY.toString())
                .param("op", "add:" + service));
        assertThat(withService).contains("Balans ayarı bir hizmet; alışa yalnızca stoklu ürünler girer.");

        String badCost = page(post("/alis").session(owner).with(csrf()).param("requestId", UUID.randomUUID().toString())
                .param("supplierId", Long.toString(supplier)).param("invoiceDate", TODAY.toString())
                .param("payment", "TERM").param("dueDate", TODAY.minusDays(1).toString())
                .param("lines[0].productId", Long.toString(tire)).param("lines[0].quantity", "0")
                .param("lines[0].unitCost", "abc"));
        assertThat(badCost).contains("Vade tarihi fatura tarihinden önce olamaz")
                .contains("Adet 1 ile 10.000 arasında bir sayı olmalı").contains("Alış fiyatını rakamla yazın");
        assertThat(inShop(() -> purchases.recent(10))).isEmpty();

        String overPay = page(post("/tedarikciler/" + supplier + "/odeme").session(owner).with(csrf())
                .param("requestId", UUID.randomUUID().toString()).param("amount", "10").param("method", "CASH"));
        assertThat(overPay).contains("Bu tedarikçiye borç yok");
    }

    @Test
    void cancelledPurchase_dropsStock_andPeşinPaymentIsCancelledWithIt() throws Exception {
        long supplier = purchaseFixtures.createSupplier(shop, "Lastik Dağıtım A.Ş.", 30);
        long purchase = purchaseFixtures.purchasePaid(shop, supplier, TODAY, PaymentMethod.TRANSFER, item(tire, 3, "2500"));
        long paymentId = inShop(() -> purchases.paymentWith(purchase)).orElseThrow().getId();

        // Peşin ödeme ödeme ekranından iptal edilmez; alışa yönlendirilir.
        mvc.perform(get("/tedarikci-odemeleri/" + paymentId + "/iptal").session(owner))
                .andExpect(redirectedUrlPattern("/alislar/*"));

        String noReason = page(post("/alislar/" + purchase + "/iptal").session(owner).with(csrf()));
        assertThat(noReason).contains("İptal nedeni boş olamaz");

        mvc.perform(post("/alislar/" + purchase + "/iptal").session(owner).with(csrf()).param("reason", "Yanlış girildi"))
                .andExpect(redirectedUrlPattern("/alislar/*"));
        assertThat(inShop(() -> products.get(tire)).getQuantity()).isEqualTo(2);
        assertThat(page(get("/alislar/" + purchase).session(owner))).contains("Bu alış iptal edildi")
                .contains("Yanlış girildi");
        assertThat(inShop(() -> payables.balance(supplier))).isZero();
    }

    private String page(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private static String fmt(LocalDate date) {
        return "%02d.%02d.%d".formatted(date.getDayOfMonth(), date.getMonthValue(), date.getYear());
    }

    /** Sayfadaki {@code <section id="...">} bölümü. */
    private static String section(String page, String id) {
        int start = page.indexOf("id=\"" + id + "\"");
        assertThat(start).as("bölüm: " + id).isNotNegative();
        return page.substring(start, page.indexOf("</section>", start));
    }

}
