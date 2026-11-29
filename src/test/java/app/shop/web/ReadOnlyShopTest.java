package app.shop.web;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import app.shop.customer.CustomerRepository;
import app.shop.ledger.LedgerService;
import app.shop.product.ProductService;
import app.shop.sale.SalePayment;
import app.shop.sale.SaleRepository;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.TenantService;
import app.shop.tenant.TenantStatus;
import app.shop.tire.Season;
import app.shop.user.UserService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Adım 6 kabul ölçütü: süresi geçmiş (ya da askıdaki) dükkânda kayıt girişleri engellenir,
 * görüntüleme çalışır. Engel sunucudadır; her kayıt adresi doğrudan istekle sınanır.
 */
class ReadOnlyShopTest extends IntegrationTest {

    private static final String REFUSED = "Kayıt girilemez";

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    TenantService tenants;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    SaleRepository saleRepository;

    @Autowired
    ProductService products;

    @Autowired
    LedgerService ledger;

    @Autowired
    UserService users;

    @Autowired
    @org.springframework.beans.factory.annotation.Qualifier("requestMappingHandlerMapping")
    org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping handlerMapping;

    Shop shop;
    MockHttpSession owner;
    MockHttpSession staff;
    long customer;
    long car;
    long tire;
    long saleId;
    long storageId;

    @BeforeEach
    void shopWithRecords() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        staff = logins.asStaff(shop);
        customer = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        car = fixtures.createVehicle(shop, customer, "34 abc 123");
        tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        saleId = fixtures.createSale(shop, customer, car, new SalePayment.Credit(BigDecimal.ZERO, null),
                line(tire, 2, "3250"));
        storageId = fixtures.createStorage(shop, customer, car, "A-12");
    }

    // --- Kabul ---

    @Test
    void expiredShop_showsEveryPage_withTheBanner() throws Exception {
        LocalDate yesterday = TenantService.today().minusDays(1);
        endSubscriptionOn(yesterday);

        for (MockHttpSession session : List.of(owner, staff)) {
            for (String url : pages()) {
                String page = mvc.perform(get(url).session(session)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString();
                assertThat(page).as(url)
                        .contains("Aboneliğiniz " + yesterday.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) + " tarihinde sona erdi.")
                        .contains("yeni kayıt giremezsiniz")
                        .containsPattern("<body[^>]*read-only");
            }
        }
    }

    @Test
    void expiredShop_refusesEveryWrite_andNothingIsWritten() throws Exception {
        endSubscriptionOn(TenantService.today().minusDays(1));
        long customersBefore = inShop(() -> customerRepository.count());
        long salesBefore = inShop(() -> saleRepository.count());

        for (MockHttpServletRequestBuilder write : writes()) {
            String page = mvc.perform(write.session(owner).with(csrf())).andExpect(status().isForbidden())
                    .andReturn().getResponse().getContentAsString();
            assertThat(page).contains(REFUSED);
        }
        // Çalışan da aynı engelle karşılaşır.
        mvc.perform(newCustomer().session(staff).with(csrf())).andExpect(status().isForbidden());

        assertThat(inShop(() -> customerRepository.count())).isEqualTo(customersBefore);
        assertThat(inShop(() -> saleRepository.count())).isEqualTo(salesBefore);
        assertThat(inShop(() -> ledger.balance(customer))).isEqualByComparingTo("6500.00");
        assertThat(inShop(() -> products.get(tire)).getQuantity()).isEqualTo(8);
    }

    /**
     * Uygulamanın bütün kayıt uçları (GET dışı bütün eşlemeler) uygulamadan toplanır; yeni bir uç
     * eklendiğinde de bu test onu kapsar. İzinli olanlar: kendi parolası ve çalışanı pasife alma.
     */
    @Test
    void everyWriteEndpointOfTheApplication_isRefused() throws Exception {
        endSubscriptionOn(TenantService.today().minusDays(1));
        List<String> checked = new java.util.ArrayList<>();

        for (var entry : handlerMapping.getHandlerMethods().entrySet()) {
            var info = entry.getKey();
            if (!entry.getValue().getBeanType().getPackageName().startsWith("app.shop")) {
                continue;
            }
            for (var method : info.getMethodsCondition().getMethods()) {
                if (method == org.springframework.web.bind.annotation.RequestMethod.GET) {
                    continue;
                }
                for (String pattern : info.getPatternValues()) {
                    String url = pattern.replaceAll("\\{[^}]*\\}", "1");
                    if (url.equals("/parola") || url.matches("/calisanlar/1/pasif")) {
                        continue;
                    }
                    int status = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .request(org.springframework.http.HttpMethod.valueOf(method.name()), url)
                            .session(owner).with(csrf())).andReturn().getResponse().getStatus();
                    assertThat(status).as("%s %s", method, url).isEqualTo(403);
                    checked.add(method + " " + url);
                }
            }
        }
        assertThat(checked).as("denetlenen kayıt uçları").hasSizeGreaterThan(25)
                .contains("POST /tahsilatlar/1/iptal", "POST /araclar/1/aktar", "POST /stok/1",
                        "POST /lastik-oteli/yeni/guncelle", "POST /calisanlar/1/etkin");
    }

    @Test
    void ownerOnlyPages_areShownToo_andDepartingStaffCanStillBeDeactivated() throws Exception {
        endSubscriptionOn(TenantService.today().minusDays(1));

        for (String url : new String[] { "/calisanlar", "/rapor/gun-sonu" }) {
            assertThat(mvc.perform(get(url).session(owner)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString()).as(url).contains("sona erdi");
        }
        // Ayrılan çalışan pasife alınabilir; yoksa abonelik yenilenene kadar veriyi görmeye devam eder.
        mvc.perform(post("/calisanlar/" + shop.staffId() + "/pasif").session(owner).with(csrf()))
                .andExpect(redirectedUrl("/calisanlar"));
        mvc.perform(get("/musteriler").session(staff)).andExpect(redirectedUrl("/giris?kapandi"));
        // Yeniden etkinleştirmek ise bir kayıt işlemidir: reddedilir.
        mvc.perform(post("/calisanlar/" + shop.staffId() + "/etkin").session(owner).with(csrf()))
                .andExpect(status().isForbidden());
    }

    @Test
    void htmxWrite_inAReadOnlyShop_reloadsThePage() throws Exception {
        endSubscriptionOn(TenantService.today().minusDays(1));

        mvc.perform(post("/satis/yeni/guncelle").session(staff).with(csrf()).param("op", "recalc")
                        .header("HX-Request", "true").header("HX-Current-URL", "http://localhost/satis/yeni"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("HX-Redirect", "/satis/yeni"));
    }

    @Test
    void readOnlyShop_canStillLogOut_andChangeOwnPassword() throws Exception {
        endSubscriptionOn(TenantService.today().minusDays(1));

        mvc.perform(post("/parola").session(staff).with(csrf()).param("currentPassword", Fixtures.PASSWORD)
                        .param("newPassword", "yeni-parola-1").param("newPasswordAgain", "yeni-parola-1"))
                .andExpect(redirectedUrl("/"));
        mvc.perform(post("/cikis").session(owner).with(csrf())).andExpect(redirectedUrl("/giris?cikis"));
    }

    @Test
    void endDay_isIncluded_andExtendingTheSubscriptionAllowsWritesAgain() throws Exception {
        endSubscriptionOn(TenantService.today());
        mvc.perform(newCustomer().session(owner).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(mvc.perform(get("/").session(owner)).andReturn().getResponse().getContentAsString())
                .doesNotContain("sona erdi").doesNotContain("read-only");

        endSubscriptionOn(TenantService.today().minusDays(1));
        mvc.perform(newCustomer().session(owner).with(csrf())).andExpect(status().isForbidden());

        endSubscriptionOn(TenantService.today().plusMonths(1));
        mvc.perform(newCustomer().session(owner).with(csrf())).andExpect(status().is3xxRedirection());
    }

    @Test
    void suspendedShop_isReadOnly_untilActivatedAgain() throws Exception {
        TenantContext.runAsPlatform(() -> tenants.setStatus(shop.tenantId(), TenantStatus.SUSPENDED));

        assertThat(mvc.perform(get("/").session(staff)).andReturn().getResponse().getContentAsString())
                .contains("Dükkânınız askıya alındı.");
        mvc.perform(newCustomer().session(owner).with(csrf())).andExpect(status().isForbidden());

        TenantContext.runAsPlatform(() -> tenants.setStatus(shop.tenantId(), TenantStatus.ACTIVE));
        mvc.perform(newCustomer().session(owner).with(csrf())).andExpect(status().is3xxRedirection());
    }

    @Test
    void otherShops_areNotAffected() throws Exception {
        Shop other = fixtures.createShop();
        endSubscriptionOn(TenantService.today().minusDays(1));

        mvc.perform(post("/musteriler").session(logins.asOwner(other)).with(csrf()).param("fullName", "Başka Müşteri"))
                .andExpect(status().is3xxRedirection());
    }

    // --- Yardımcılar ---

    private void endSubscriptionOn(LocalDate day) {
        TenantContext.runAsPlatform(() -> tenants.changeSubscriptionEnd(shop.tenantId(), day));
    }

    /** Görüntüleme sayfaları: hepsi salt okunurda da açılır. */
    private List<String> pages() {
        return List.of("/", "/musteriler", "/musteriler/" + customer, "/musteriler/" + customer + "/tahsilat",
                "/satislar", "/satislar/" + saleId, "/satis/yeni", "/stok", "/stok/" + tire, "/veresiye",
                "/lastik-oteli", "/lastik-oteli/" + storageId, "/lastik-oteli/" + storageId + "/etiket",
                "/lastik-oteli/yeni", "/parola");
    }

    private MockHttpServletRequestBuilder newCustomer() {
        return post("/musteriler").param("fullName", "Yeni Müşteri " + UUID.randomUUID().toString().substring(0, 6))
                .param("type", "INDIVIDUAL");
    }

    /** Her ekranın kayıt isteği; geçerli verilerle (kural olmasa kayıt yazılırdı). */
    private List<MockHttpServletRequestBuilder> writes() {
        String requestId = UUID.randomUUID().toString();
        return List.of(
                newCustomer(),
                post("/musteriler/" + customer).param("fullName", "Değişen Ad").param("type", "INDIVIDUAL"),
                post("/musteriler/" + customer + "/araclar").param("plate", "35 YN 35"),
                post("/araclar/" + car).param("plate", "34 ABC 124"),
                post("/satis").param("requestId", requestId).param("payment", "CASH")
                        .param("lines[0].productId", Long.toString(tire)).param("lines[0].quantity", "1")
                        .param("lines[0].unitPrice", "3.250"),
                post("/satis/yeni/guncelle").param("op", "add:" + tire),
                post("/satislar/" + saleId + "/iptal").param("reason", "Deneme"),
                post("/musteriler/" + customer + "/tahsilat").param("requestId", requestId).param("amount", "100")
                        .param("method", "CASH"),
                post("/stok").param("kind", "OTHER").param("name", "Subap").param("salePrice", "10")
                        .param("vatRate", "20"),
                post("/stok/" + tire + "/giris").param("quantity", "5").param("requestId", requestId),
                post("/stok/" + tire + "/duzeltme").param("countedQuantity", "0").param("reason", "Sayım"),
                post("/lastik-oteli").param("requestId", requestId).param("vehicleId", Long.toString(car))
                        .param("shelfCode", "B-1").param("tireSize", "205/55 R16").param("season", "WINTER")
                        .param("quantity", "4"),
                post("/lastik-oteli/" + storageId).param("shelfCode", "Z-9").param("tireSize", "205/55 R16")
                        .param("season", "WINTER").param("quantity", "4"),
                post("/lastik-oteli/" + storageId + "/teslim"),
                post("/calisanlar").param("fullName", "Yeni Çalışan").param("phone", fixtures.nextPhone()),
                post("/calisanlar/" + shop.staffId() + "/parola"));
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
