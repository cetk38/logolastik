package app.shop.web.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.regex.Pattern;

import app.shop.customer.Customer;
import app.shop.customer.CustomerRepository;
import app.shop.customer.CustomerType;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class CustomerFlowTest extends IntegrationTest {

    /** Telefon kartları (geniş ekran tablosu aynı müşterileri ayrıca gösterir). */
    private static final Pattern CUSTOMER_LINK = Pattern.compile("href=\"/musteriler/\\d+\" class=\"card");

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    CustomerRepository customers;

    @Autowired
    VehicleRepository vehicles;

    Shop shop;
    MockHttpSession owner;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
    }

    // --- Yeni müşteri ---

    @Test
    void newCustomer_withOnlyAName_isSaved() throws Exception {
        long id = createCustomer(newCustomer().param("fullName", "  Hasan Öztürk  "));

        Customer saved = customer(id);
        assertThat(saved.getFullName()).isEqualTo("Hasan Öztürk");
        assertThat(saved.getPhone()).isNull();
        assertThat(saved.getType()).isEqualTo(CustomerType.INDIVIDUAL);
        assertThat(saved.getTenantId()).isEqualTo(shop.tenantId());

        mvc.perform(get("/musteriler/" + id).session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hasan Öztürk")))
                .andExpect(content().string(containsString("Telefon kayıtlı değil.")))
                .andExpect(content().string(containsString("Kayıtlı araç yok.")));
    }

    @Test
    void newCustomer_withPhoneAndPlate_createsCustomerAndFirstVehicle() throws Exception {
        long id = createCustomer(newCustomer()
                .param("fullName", "Hasan Öztürk")
                .param("phone", "0532 111 22 33")
                .param("plate", "34 abc 123")
                .param("vehicleDescription", "beyaz kamyonet")
                .param("tireSize", "195/65 R15"));

        assertThat(customer(id).getPhone()).isEqualTo("5321112233");
        Vehicle vehicle = inShop(() -> vehicles.findByPlate("34ABC123").orElseThrow());
        assertThat(vehicle.getCustomerId()).isEqualTo(id);
        assertThat(vehicle.getDescription()).isEqualTo("beyaz kamyonet");

        mvc.perform(get("/musteriler/" + id).session(owner))
                .andExpect(content().string(containsString("0532 111 22 33")))
                .andExpect(content().string(containsString("href=\"tel:+905321112233\"")))
                .andExpect(content().string(containsString("34 ABC 123")))
                .andExpect(content().string(containsString("beyaz kamyonet")))
                .andExpect(content().string(containsString("195/65 R15")));
    }

    @Test
    void newCustomer_showsSavedNoticeOnce() throws Exception {
        mvc.perform(newCustomer().param("fullName", "Hasan Öztürk"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("notice", "Müşteri kaydedildi."));
    }

    @Test
    void landlinePhone_isAccepted() throws Exception {
        long id = createCustomer(newCustomer().param("fullName", "Yıldız Nakliyat").param("phone", "(0212) 555 66 77"));

        assertThat(customer(id).getPhone()).isEqualTo("2125556677");
    }

    @Test
    void invalidInput_isExplainedInTurkish_andNothingIsSaved() throws Exception {
        mvc.perform(newCustomer().param("fullName", "   "))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ad boş olamaz")));
        mvc.perform(newCustomer().param("fullName", "Hasan").param("phone", "0532 111"))
                .andExpect(content().string(containsString("Telefonu alan koduyla yazın, ör. 0532 123 45 67")));
        mvc.perform(newCustomer().param("fullName", "Hasan").param("plate", "3"))
                .andExpect(content().string(containsString("Plaka 2-10 harf ve rakamdan oluşmalı")));
        mvc.perform(newCustomer().param("fullName", "Hasan").param("tireSize", "205/55 R16"))
                .andExpect(content().string(containsString("plakayı da yazın")));
        mvc.perform(newCustomer().param("fullName", "Hasan").param("type", "COMMERCIAL").param("taxNo", "123"))
                .andExpect(content().string(containsString("Vergi no 10 ya da 11 rakam olmalı")));
        mvc.perform(newCustomer().param("fullName", "H".repeat(121)))
                .andExpect(content().string(containsString("Ad en fazla 120 karakter olabilir")));

        assertThat(customerCount()).isZero();
    }

    @Test
    void invalidInput_keepsWhatTheUserTyped() throws Exception {
        // Öznitelik değerlerinde Türkçe harf HTML varlığı olarak basılır; bu yüzden ASCII ad.
        mvc.perform(newCustomer().param("fullName", "Hasan Demir").param("phone", "0532 111").param("note", "sabah gelir"))
                .andExpect(content().string(containsString("value=\"Hasan Demir\"")))
                .andExpect(content().string(containsString("value=\"0532 111\"")))
                .andExpect(content().string(containsString("sabah gelir")));
    }

    @Test
    void plateAlreadyRegistered_isRejectedWithItsOwner_andNoCustomerIsCreated() throws Exception {
        long existing = fixtures.createCustomer(shop, "Mevcut Sahip");
        fixtures.createVehicle(shop, existing, "34 ABC 123");

        mvc.perform(newCustomer().param("fullName", "Yeni Kişi").param("plate", "34abc123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bu plaka kayıtlı: 34 ABC 123 (Mevcut Sahip)")))
                .andExpect(content().string(containsString("href=\"/musteriler/" + existing + "\"")));

        assertThat(customerCount()).isEqualTo(1);
    }

    @Test
    void commercialCustomer_keepsTaxNo_individualDoesNot() throws Exception {
        long commercial = createCustomer(newCustomer().param("fullName", "Yıldız Nakliyat Ltd. Şti.")
                .param("type", "COMMERCIAL").param("taxNo", "123 456 78 90"));
        long individual = createCustomer(newCustomer().param("fullName", "Hasan Öztürk")
                .param("type", "INDIVIDUAL").param("taxNo", "1234567890"));

        assertThat(customer(commercial).getType()).isEqualTo(CustomerType.COMMERCIAL);
        assertThat(customer(commercial).getTaxNo()).isEqualTo("1234567890");
        assertThat(customer(individual).getTaxNo()).isNull();

        mvc.perform(get("/musteriler/" + commercial).session(owner))
                .andExpect(content().string(containsString("Ticari müşteri")))
                .andExpect(content().string(containsString("1234567890")));
    }

    @Test
    void namesAreShownAsText_notAsHtml() throws Exception {
        long id = createCustomer(newCustomer().param("fullName", "<script>alert(1)</script>"));

        mvc.perform(get("/musteriler/" + id).session(owner))
                .andExpect(content().string(containsString("&lt;script&gt;alert(1)&lt;/script&gt;")))
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
        mvc.perform(get("/musteriler").session(owner))
                .andExpect(content().string(not(containsString("<script>alert(1)</script>"))));
    }

    // --- Düzenleme ---

    @Test
    void editForm_showsCurrentValues_andSavesChanges() throws Exception {
        long id = fixtures.createCustomer(shop, "Hasan Demir", "0532 111 22 33");

        mvc.perform(get("/musteriler/" + id + "/duzenle").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"Hasan Demir\"")))
                .andExpect(content().string(containsString("value=\"0532 111 22 33\"")))
                // Düzenlemede araç alanları yoktur.
                .andExpect(content().string(not(containsString("name=\"plate\""))));

        mvc.perform(post("/musteriler/" + id).session(owner).with(csrf())
                        .param("fullName", "Hasan Öztürk (oğlu)")
                        .param("phone", "0542 999 88 77")
                        .param("type", "INDIVIDUAL")
                        .param("note", "Sabah gelir"))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("notice", "Müşteri güncellendi."));

        Customer updated = customer(id);
        assertThat(updated.getFullName()).isEqualTo("Hasan Öztürk (oğlu)");
        assertThat(updated.getPhone()).isEqualTo("5429998877");
        assertThat(updated.getNote()).isEqualTo("Sabah gelir");

        // Arama yeni ada göre çalışır.
        mvc.perform(get("/musteriler").param("q", "oglu").session(owner))
                .andExpect(content().string(containsString("Hasan Öztürk (oğlu)")));
    }

    @Test
    void edit_withInvalidInput_explainsAndChangesNothing() throws Exception {
        long id = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");

        mvc.perform(post("/musteriler/" + id).session(owner).with(csrf())
                        .param("fullName", "").param("phone", "123").param("type", "INDIVIDUAL"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ad boş olamaz")))
                .andExpect(content().string(containsString("Telefonu alan koduyla yazın")));

        assertThat(customer(id).getFullName()).isEqualTo("Hasan Öztürk");
        assertThat(customer(id).getPhone()).isEqualTo("5321112233");
    }

    // --- Liste ve arama ---

    @Test
    void emptyShop_explainsHowToAddTheFirstCustomer() throws Exception {
        mvc.perform(get("/musteriler").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Henüz müşteri yok.")))
                .andExpect(content().string(containsString("href=\"/musteriler/yeni\"")));
    }

    @Test
    void list_withoutSearch_showsRecentCustomersWithPhoneAndPlates() throws Exception {
        long id = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        fixtures.createVehicle(shop, id, "34 ABC 123");
        fixtures.createVehicle(shop, id, "34 KL 4567");

        mvc.perform(get("/musteriler").session(owner))
                .andExpect(content().string(containsString("Son eklenenler")))
                .andExpect(content().string(containsString("Hasan Öztürk")))
                .andExpect(content().string(containsString("0532 111 22 33")))
                .andExpect(content().string(containsString("34 ABC 123")))
                .andExpect(content().string(containsString("34 KL 4567")));
    }

    @ParameterizedTest
    @ValueSource(strings = { "şükrü", "sukru", "ŞÜKRÜ", "SUKRU", "çağ", "CAGLAR", "ükrü ça", "  Şükrü  " })
    void search_byName_ignoresCaseAndTurkishLetters(String query) throws Exception {
        fixtures.createCustomer(shop, "Şükrü Çağlar");
        fixtures.createCustomer(shop, "Hasan Öztürk");

        mvc.perform(get("/musteriler").param("q", query).session(owner))
                .andExpect(content().string(containsString("Şükrü Çağlar")))
                .andExpect(content().string(not(containsString("Hasan Öztürk"))));
    }

    @ParameterizedTest
    @ValueSource(strings = { "0532 111 22 33", "5321112233", "0532 111", "111 22", "+90 532 111" })
    void search_byPhone_findsByAnyPartOfTheNumber(String query) throws Exception {
        fixtures.createCustomer(shop, "Aranan Müşteri", "0532 111 22 33");
        fixtures.createCustomer(shop, "Diğer Müşteri", "0542 999 88 77");

        mvc.perform(get("/musteriler").param("q", query).session(owner))
                .andExpect(content().string(containsString("Aranan Müşteri")))
                .andExpect(content().string(not(containsString("Diğer Müşteri"))));
    }

    @ParameterizedTest
    @ValueSource(strings = { "34abc123", "34 ABC 123", "34-abc-123", "34 abc", "abc 123", "ABC" })
    void search_byPlate_findsTheOwnerHoweverThePlateIsTyped(String query) throws Exception {
        long wanted = fixtures.createCustomer(shop, "Plaka Sahibi");
        fixtures.createVehicle(shop, wanted, "34 ABC 123");
        long other = fixtures.createCustomer(shop, "Diğer Müşteri");
        fixtures.createVehicle(shop, other, "06 ZZ 999");

        mvc.perform(get("/musteriler").param("q", query).session(owner))
                .andExpect(content().string(containsString("Plaka Sahibi")))
                .andExpect(content().string(not(containsString("Diğer Müşteri"))));
    }

    @Test
    void search_withNoMatch_saysSo() throws Exception {
        fixtures.createCustomer(shop, "Hasan Öztürk");

        mvc.perform(get("/musteriler").param("q", "bulunmaz").session(owner))
                .andExpect(content().string(containsString("için müşteri bulunamadı")))
                .andExpect(content().string(not(containsString("Hasan Öztürk"))));
    }

    @ParameterizedTest
    @ValueSource(strings = { "%", "_", "%%", "\\" })
    void search_treatsWildcardCharactersLiterally(String query) throws Exception {
        fixtures.createCustomer(shop, "Hasan Öztürk");

        mvc.perform(get("/musteriler").param("q", query).session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Hasan Öztürk"))));
    }

    @Test
    void search_showsAtMostFiftyCustomers_andSaysSoOnlyWhenThereAreMore() throws Exception {
        for (int i = 0; i < 50; i++) {
            fixtures.createCustomer(shop, "Toplu Müşteri %02d".formatted(i));
        }

        // Tam 50: hepsi görünür, uyarı yok (arama ve son eklenenler listesi ayrı sorgulardır).
        for (String query : new String[] { "toplu", "" }) {
            String page = mvc.perform(get("/musteriler").param("q", query).session(owner))
                    .andExpect(content().string(not(containsString("İlk 50 müşteri gösteriliyor"))))
                    .andReturn().getResponse().getContentAsString();
            assertThat(CUSTOMER_LINK.matcher(page).results().count()).as("sorgu: '%s'", query).isEqualTo(50);
        }

        fixtures.createCustomer(shop, "Toplu Müşteri 50");

        // 51: ilk 50 görünür ve uyarı çıkar.
        for (String query : new String[] { "toplu", "" }) {
            String page = mvc.perform(get("/musteriler").param("q", query).session(owner))
                    .andExpect(content().string(containsString("İlk 50 müşteri gösteriliyor")))
                    .andReturn().getResponse().getContentAsString();
            assertThat(CUSTOMER_LINK.matcher(page).results().count()).as("sorgu: '%s'", query).isEqualTo(50);
        }
    }

    @Test
    void invisibleCharacters_areRemoved_andANameOfOnlySpacesIsRejected() throws Exception {
        // Yalnızca bölünemez boşluk, geniş boşluk ve sıfır genişlikli karakter: ad boş sayılır.
        mvc.perform(newCustomer().param("fullName", "\u00A0\u2003\u200B"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Ad boş olamaz")));
        assertThat(customerCount()).isZero();

        // NUL ve sıfır genişlikli karakter kayda girmez (NUL veritabanında hata verirdi).
        long id = createCustomer(newCustomer().param("fullName", "Ha\u0000san\u200B Öztürk"));
        assertThat(customer(id).getFullName()).isEqualTo("Hasan Öztürk");

        mvc.perform(get("/musteriler").param("q", "\u0000hasan").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hasan Öztürk")));
    }

    @Test
    void forms_carryTheCsrfToken() throws Exception {
        long id = fixtures.createCustomer(shop, "Hasan Demir");

        // Testler jetonu kendisi ekler; şablon basmazsa tarayıcıda her kayıt 403 olurdu.
        mvc.perform(get("/musteriler/yeni").session(owner))
                .andExpect(content().string(containsString("action=\"/musteriler\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
        String editPage = mvc.perform(get("/musteriler/" + id + "/duzenle").session(owner))
                .andReturn().getResponse().getContentAsString();
        // Çıkış formu ve düzenleme formu: iki jeton alanı.
        assertThat(editPage.split("name=\"_csrf\"", -1)).hasSize(3);
        assertThat(editPage).contains("action=\"/musteriler/" + id + "\"");
    }

    @Test
    void searchWhileTyping_getsOnlyTheResultList() throws Exception {
        fixtures.createCustomer(shop, "Hasan Öztürk");

        // htmx isteği: yalnızca sonuç listesi döner.
        mvc.perform(get("/musteriler").param("q", "hasan").header("HX-Request", "true").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"sonuclar\"")))
                .andExpect(content().string(containsString("Hasan Öztürk")))
                .andExpect(content().string(not(containsString("<html"))))
                .andExpect(content().string(not(containsString("Yeni müşteri"))));

        // htmx geri tuşuyla sayfayı geri yüklerken tam sayfa ister.
        mvc.perform(get("/musteriler").param("q", "hasan").header("HX-Request", "true")
                        .header("HX-History-Restore-Request", "true").session(owner))
                .andExpect(content().string(containsString("<html")))
                .andExpect(content().string(containsString("Yeni müşteri")));
    }

    // --- Aynı telefon uyarısı ---

    @Test
    void samePhone_isWarnedAbout_butDoesNotBlockSaving() throws Exception {
        long existing = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");

        mvc.perform(get("/musteriler/denetim/telefon").param("phone", "532 111 22 33").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bu numarayla kayıtlı müşteri var")))
                .andExpect(content().string(containsString("Hasan Öztürk")))
                .andExpect(content().string(containsString("href=\"/musteriler/" + existing + "\"")));

        // Uyarı engel değildir: aynı numarayla ikinci müşteri açılabilir.
        createCustomer(newCustomer().param("fullName", "Hasan'ın Şirketi").param("phone", "0532 111 22 33"));
        assertThat(customerCount()).isEqualTo(2);
    }

    @Test
    void phoneHint_isSilent_forUnknownIncompleteOrOwnNumber() throws Exception {
        long existing = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");

        for (String phone : new String[] { "0542 000 00 00", "0532 111", "" }) {
            mvc.perform(get("/musteriler/denetim/telefon").param("phone", phone).session(owner))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("kayıtlı müşteri var"))));
        }
        // Düzenleme ekranında müşterinin kendi numarası uyarı vermez.
        mvc.perform(get("/musteriler/denetim/telefon").param("phone", "0532 111 22 33")
                        .param("except", Long.toString(existing)).session(owner))
                .andExpect(content().string(not(containsString("kayıtlı müşteri var"))));
    }

    // --- Yetki ve bulunamayan kayıt ---

    @Test
    void staff_canAddAndEditCustomers() throws Exception {
        MockHttpSession staff = logins.asStaff(shop);

        String location = mvc.perform(post("/musteriler").session(staff).with(csrf()).param("fullName", "Usta Ekledi"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        long id = idFrom(location);

        mvc.perform(post("/musteriler/" + id).session(staff).with(csrf())
                        .param("fullName", "Usta Düzeltti").param("type", "INDIVIDUAL"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(get("/musteriler").session(staff))
                .andExpect(content().string(containsString("Usta Düzeltti")));
    }

    @Test
    void unknownCustomer_is404() throws Exception {
        mvc.perform(get("/musteriler/999999999").session(owner)).andExpect(status().isNotFound());
        mvc.perform(get("/musteriler/999999999/duzenle").session(owner)).andExpect(status().isNotFound());
        mvc.perform(get("/musteriler/abc").session(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/musteriler/999999999").session(owner).with(csrf()).param("fullName", "X"))
                .andExpect(status().isNotFound());
    }

    @Test
    void savingWithoutCsrfToken_isRejected() throws Exception {
        // Form anahtarı (CSRF) yoksa kayıt yazılmaz; süresi dolmuş form gibi giriş sayfasına gidilir.
        mvc.perform(post("/musteriler").session(owner).param("fullName", "Hasan Öztürk"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .redirectedUrl("/giris?sure"));

        assertThat(customerCount()).isZero();
    }

    @Test
    void menu_linksToCustomers() throws Exception {
        mvc.perform(get("/").session(owner))
                .andExpect(content().string(containsString("href=\"/musteriler\"")));
    }

    // --- Yardımcılar ---

    private MockHttpServletRequestBuilder newCustomer() {
        return post("/musteriler").session(owner).with(csrf());
    }

    private long createCustomer(MockHttpServletRequestBuilder request) throws Exception {
        String location = mvc.perform(request)
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        return idFrom(location);
    }

    private static long idFrom(String location) {
        assertThat(location).matches("/musteriler/\\d+");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    private Customer customer(long id) {
        return inShop(() -> customers.findById(id).orElseThrow());
    }

    private long customerCount() {
        return inShop(customers::count);
    }

    private <T> T inShop(java.util.function.Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
