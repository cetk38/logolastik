package app.shop.web.tirehotel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.shop.customer.Customer;
import app.shop.customer.CustomerService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.HtmlForm;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;
import app.shop.tirehotel.StorageStatus;
import app.shop.tirehotel.TireStorage;
import app.shop.tirehotel.TireStorageRepository;
import app.shop.tirehotel.TireStorageService;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.util.HtmlUtils;

/**
 * Lastik oteli ekranları. Adım 5 kabul ölçütleri: etiket telefondan yazdırılabilir biçimde
 * açılır; QR doğru kaydı açar; başka dükkânın etiket kimliği 404 döner.
 */
class TireHotelFlowTest extends IntegrationTest {

    private static final String FORM = "emanet-formu";
    private static final Pattern QR_SVG = Pattern.compile("<svg xmlns=\"http://www.w3.org/2000/svg\".*?</svg>",
            Pattern.DOTALL);

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    TireStorageService storages;

    @Autowired
    TireStorageRepository repository;

    @Autowired
    CustomerService customers;

    @Autowired
    VehicleService vehicles;

    Shop shop;
    MockHttpSession staff;
    /** Hasan Öztürk, aracı 34 ABC 123 (kayıtlı ebadı 205/55 R16). */
    long hasan;
    long hasansCar;

    /** Son açılan ya da dönen sayfanın HTML'i. */
    String html;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        staff = logins.asStaff(shop);
        hasan = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        hasansCar = TenantContext.callAsTenant(shop.tenantId(), () -> vehicles.add(hasan,
                new app.shop.vehicle.VehicleData("34ABC123", null, "205/55 R16", null)));
    }

    // --- Kabul: etiket ve QR ---

    @Test
    void label_isPrintable_andShowsShelfPlateCustomerSizeQuantityDateNumberAndQr() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");
        TireStorage storage = inShop(() -> storages.get(id));

        String label = page("/lastik-oteli/" + id + "/etiket");

        // Yazdırma düzeni: 10×15 cm sayfa, menü ve düğmeler yazdırmada gizli.
        assertThat(label).contains("@page { size: 100mm 150mm; margin: 0; }")
                .contains("id=\"etiket\"").contains("data-print")
                .containsPattern("<header[^>]*print:hidden")
                .containsPattern("<button type=\"button\" data-print class=\"btn-primary\">Yazdır</button>");
        assertThat(label).contains(">A-12<").contains("font-size: 26mm")
                .contains("34 ABC 123").contains("Hasan Öztürk").contains("205/55 R16").contains("Kış")
                .contains("4 adet").contains("Emanet no <span class=\"font-bold\">" + storage.getStorageNo() + "</span>")
                .contains("Giriş");
        // Uzun raf kodu küçük yazılır ki etikete sığsın.
        long longShelf = fixtures.createStorage(shop, hasan, hasansCar, "ÜST RAF 12 / SOL");
        assertThat(page("/lastik-oteli/" + longShelf + "/etiket")).contains("font-size: 7mm");
    }

    @Test
    void qrOnTheLabel_encodesTheLabelAddress_andThatAddressOpensTheRecord() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");
        String token = inShop(() -> storages.get(id)).getLabelToken();
        String expectedUrl = "http://localhost/lastik-oteli/e/" + token;

        String label = page("/lastik-oteli/" + id + "/etiket");

        // Sayfadaki QR, adresin QR'ıyla bire bir aynıdır (QR üretimi belirlenimcidir).
        Matcher svg = QR_SVG.matcher(label);
        assertThat(svg.find()).as("etikette gömülü QR olmalı").isTrue();
        String expectedSvg = QrSvg.render(expectedUrl, "Emanet " + inShop(() -> storages.get(id)).getStorageNo()
                + " QR kodu");
        assertThat(HtmlUtils.htmlUnescape(svg.group())).isEqualTo(HtmlUtils.htmlUnescape(expectedSvg));
        assertThat(QrSvg.render(expectedUrl + "x", "x")).isNotEqualTo(expectedSvg);

        // QR'daki adres giriş ister, girişten sonra kaydı açar.
        mvc.perform(get("/lastik-oteli/e/" + token)).andExpect(redirectedUrl("/giris"));
        mvc.perform(get("/lastik-oteli/e/" + token).session(staff)).andExpect(redirectedUrl("/lastik-oteli/" + id));
        assertThat(page("/lastik-oteli/" + id)).contains("A-12").contains("34 ABC 123");
    }

    @Test
    void labelAddress_ofAnotherShop_orUnknown_is404() throws Exception {
        Shop other = fixtures.createShop();
        long otherCustomer = fixtures.createCustomer(other, "Gizli Müşteri");
        long otherCar = fixtures.createVehicle(other, otherCustomer, "06 gz 06");
        long otherId = fixtures.createStorage(other, otherCustomer, otherCar, "Z-1");
        String otherToken = TenantContext.callAsTenant(other.tenantId(), () -> storages.get(otherId)).getLabelToken();

        mvc.perform(get("/lastik-oteli/e/" + otherToken).session(staff)).andExpect(status().isNotFound());
        mvc.perform(get("/lastik-oteli/e/bilinmeyen-kimlik-00000").session(staff)).andExpect(status().isNotFound());
        // Bozuk kimlik de kayıt açmaz (güvenlik süzgeci isteği reddedebilir).
        mvc.perform(get("/lastik-oteli/e/%27%20or%201%3D1").session(staff)).andExpect(status().is4xxClientError());
        // Sahibi açınca kendi kaydına gider.
        MockHttpSession otherOwner = logins.asOwner(other);
        mvc.perform(get("/lastik-oteli/e/" + otherToken).session(otherOwner))
                .andExpect(redirectedUrl("/lastik-oteli/" + otherId));
    }

    // --- Yeni emanet ---

    @Test
    void checkIn_forARegisteredVehicle_fromSearchToLabel() throws Exception {
        HtmlForm form = open();
        assertThat(html).contains("Müşteri").doesNotContain("(isteğe bağlı)</span></h2>");
        assertThat(form.get("quantity")).isEqualTo("4");

        String hits = mvc.perform(get("/lastik-oteli/yeni/musteriler").param("customerQuery", "34abc")
                        .header("HX-Request", "true").session(staff))
                .andReturn().getResponse().getContentAsString();
        assertThat(HtmlForm.buttons(hits)).contains("vehicle:" + hasansCar);
        assertThat(hits).contains("formaction=\"/lastik-oteli/yeni/guncelle\"");

        form = update(form, "vehicle:" + hasansCar);
        assertThat(form.get("vehicleId")).isEqualTo(Long.toString(hasansCar));
        assertThat(form.get("tireSize")).as("ebat araçtan gelir").isEqualTo("205/55 R16");
        form.set("shelfCode", "a-12").set("season", "WINTER").set("brand", "Lassa").set("withRims", "true")
                .set("treadDepth", "6,5").set("note", "Sağ ön jantta çizik");

        String location = save(form)
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("notice", "Emanet kaydedildi. Etiketi yazdırıp takıma yapıştırın."))
                .andReturn().getResponse().getRedirectedUrl();
        long id = Long.parseLong(location.substring("/lastik-oteli/".length()));

        TireStorage storage = inShop(() -> storages.get(id));
        assertThat(storage.getCustomerId()).isEqualTo(hasan);
        assertThat(storage.getVehicleId()).isEqualTo(hasansCar);
        assertThat(storage.getShelfCode()).isEqualTo("A-12");
        assertThat(storage.getTireSize()).isEqualTo("205/55 R16");
        assertThat(storage.getSeason()).isEqualTo(Season.WINTER);
        assertThat(storage.getQuantity()).isEqualTo(4);
        assertThat(storage.isWithRims()).isTrue();
        assertThat(storage.getTreadDepthMm()).isEqualByComparingTo("6.5");
        assertThat(storage.getCreatedBy()).isEqualTo(shop.staffId());

        // Kayıttan hemen sonraki açılışta ana düğme "Etiket yazdır", sonrakilerde "Teslim et"tir.
        assertThat(page(location)).containsPattern("href=\"/lastik-oteli/" + id + "/etiket\"\\s+class=\"btn-primary\"");
        assertThat(page(location)).containsPattern("href=\"/lastik-oteli/" + id + "/teslim\"\\s+class=\"btn-primary\"")
                .contains("6,5 mm").contains("Sağ ön jantta çizik").contains("Rafta");
    }

    @Test
    void checkIn_forANewCustomer_opensCustomerAndVehicleWithTheStorage() throws Exception {
        HtmlForm form = open().set("customerQuery", "35 zk 4567");
        form = update(form, "new-customer");
        assertThat(form.get("newPlate")).isEqualTo("35 ZK 4567");
        form.set("newCustomerName", "Zeynep Kara").set("newCustomerPhone", "0535 987 65 43")
                .set("shelfCode", "B-3").set("tireSize", "2156017").set("season", "SUMMER").set("quantity", "2");

        long id = saved(form);

        TireStorage storage = inShop(() -> storages.get(id));
        Vehicle vehicle = inShop(() -> vehicles.findByPlate("35ZK4567")).orElseThrow();
        Customer customer = inShop(() -> customers.get(vehicle.getCustomerId()));
        assertThat(customer.getFullName()).isEqualTo("Zeynep Kara");
        assertThat(storage.getCustomerId()).isEqualTo(customer.getId());
        assertThat(storage.getVehicleId()).isEqualTo(vehicle.getId());
        assertThat(storage.getTireSize()).as("tanınan ebat biçimlenir").isEqualTo("215/60 R17");
        assertThat(vehicle.getTireSize()).as("yeni aracın ebadı emanetteki ebattır").isEqualTo("215/60 R17");
        assertThat(storage.getQuantity()).isEqualTo(2);
    }

    @Test
    void checkIn_forACustomerWithoutVehicle_asksForThePlate_andAddsTheVehicle() throws Exception {
        long zeynep = fixtures.createCustomer(shop, "Zeynep Kara");
        HtmlForm form = update(open(), "customer:" + zeynep);
        assertThat(html).contains("Araç plakası");
        form.set("shelfCode", "C-1").set("tireSize", "195 R14C").set("season", "ALL_SEASON");

        refused(form, "Araç plakası boş olamaz; emanet araca göre tutulur");
        refused(form.set("newPlate", "!!"), "Plaka 2-10 harf ve rakamdan oluşmalı, ör. 34 ABC 123");
        refused(form.set("newPlate", "34 ABC 123"),
                "Bu plaka kayıtlı: 34 ABC 123 (Hasan Öztürk). Müşteri kutusunda plakayı arayıp o aracı seçin.");
        assertThat(inShop(() -> repository.count())).isZero();

        long id = saved(form.set("newPlate", "06 zk 1"));

        TireStorage storage = inShop(() -> storages.get(id));
        assertThat(storage.getCustomerId()).isEqualTo(zeynep);
        assertThat(inShop(() -> vehicles.get(storage.getVehicleId())).getPlate()).isEqualTo("06ZK1");
        assertThat(storage.getTireSize()).as("tanınmayan ebat yazıldığı gibi kalır").isEqualTo("195 R14C");
    }

    @Test
    void checkIn_needsACustomerAndVehicle_andValidDetails() throws Exception {
        HtmlForm form = open();

        HtmlForm shown = refused(form, "Müşteri ve aracı seçin: plakayı yazıp aracı seçin ya da yeni müşteri girin.");
        assertThat(html).contains("Raf kodu boş olamaz").contains("Ebat boş olamaz")
                .contains("Mevsimi seçin: Yaz, Kış ya da 4 Mevsim");
        assertThat(shown.get("requestId")).isEqualTo(form.get("requestId"));

        form = update(open(), "new-customer").set("shelfCode", "A-1").set("tireSize", "205/55 R16").set("season", "WINTER");
        refused(form, "Müşterinin adı boş olamaz");
        refused(form.set("newCustomerName", "Zeynep"), "Plaka boş olamaz; emanet araca göre tutulur");
        assertThat(inShop(() -> repository.count())).isZero();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "shelfCode  | A_12            | Raf kodu en çok 20 karakter olabilir; harf, rakam, boşluk ve - / . kullanın, ör. A-12",
            "shelfCode  | 123456789012345678901 | Raf kodu en çok 20 karakter olabilir",
            "quantity   | 0               | Adet 1 ile 10 arasında bir sayı olmalı",
            "quantity   | 11              | Adet 1 ile 10 arasında bir sayı olmalı",
            "quantity   | dört            | Adet 1 ile 10 arasında bir sayı olmalı",
            "treadDepth | 6,55            | Diş derinliğini milimetre olarak yazın, ör. 6,5",
            "treadDepth | 31              | Diş derinliğini milimetre olarak yazın, ör. 6,5",
            "season     | SPRING          | Mevsimi seçin: Yaz, Kış ya da 4 Mevsim",
            "tireSize   | 1234567890123456789012345678901 | Ebat en çok 30 karakter olabilir" })
    void invalidDetails_areRefused(String field, String value, String message) throws Exception {
        HtmlForm form = validForm().set(field, value);

        refused(form, message);

        assertThat(inShop(() -> repository.count())).isZero();
    }

    @Test
    void sameFormSentTwice_writesOneStorage() throws Exception {
        HtmlForm form = validForm();

        long id = saved(form);
        save(form).andExpect(redirectedUrl("/lastik-oteli/" + id))
                .andExpect(flash().attribute("notice", "Bu emanet zaten kaydedilmişti; ikinci kez işlenmedi."));

        assertThat(inShop(() -> repository.count())).isEqualTo(1);
    }

    @Test
    void newStorage_canBeOpenedForAVehicleOrACustomer() throws Exception {
        HtmlForm forVehicle = HtmlForm.of(page("/lastik-oteli/yeni?arac=" + hasansCar), FORM);
        assertThat(forVehicle.get("vehicleId")).isEqualTo(Long.toString(hasansCar));
        assertThat(forVehicle.get("tireSize")).isEqualTo("205/55 R16");

        // Tek aracı olan müşteride emanet o araca alınır.
        HtmlForm forCustomer = HtmlForm.of(page("/lastik-oteli/yeni?musteri=" + hasan), FORM);
        assertThat(forCustomer.get("customerId")).isEqualTo(Long.toString(hasan));
        assertThat(forCustomer.get("vehicleId")).isEqualTo(Long.toString(hasansCar));
        assertThat(forCustomer.get("tireSize")).isEqualTo("205/55 R16");

        // Aracı olmayan müşteride plaka sorulur.
        long noCar = fixtures.createCustomer(shop, "Araçsız Müşteri");
        HtmlForm withoutCar = HtmlForm.of(page("/lastik-oteli/yeni?musteri=" + noCar), FORM);
        assertThat(withoutCar.get("vehicleId")).isEmpty();
        assertThat(html).contains("Araç plakası").doesNotContain("Kayıtlı araçları");

        mvc.perform(get("/lastik-oteli/yeni?arac=999999999").session(staff)).andExpect(status().isNotFound());
    }

    @Test
    void customerWithSeveralVehicles_offersThemAsButtons_andATypedOwnPlateUsesTheExistingVehicle() throws Exception {
        long secondCar = TenantContext.callAsTenant(shop.tenantId(), () -> vehicles.add(hasan,
                new app.shop.vehicle.VehicleData("34XYZ99", null, "225/45 R17", null)));

        HtmlForm form = HtmlForm.of(page("/lastik-oteli/yeni?musteri=" + hasan), FORM);
        assertThat(form.get("vehicleId")).isEmpty();
        assertThat(html).contains("Kayıtlı araçları").contains("Ya da yeni aracın plakası");
        assertThat(form.buttons()).contains("vehicle:" + hasansCar, "vehicle:" + secondCar);

        // Araç seçilince ebat o aracın ebadı olur; araç değişince ebat da değişir.
        form = update(form, "vehicle:" + hasansCar);
        assertThat(form.get("tireSize")).isEqualTo("205/55 R16");
        form = update(update(form, "clear-customer"), "vehicle:" + secondCar);
        assertThat(form.get("tireSize")).isEqualTo("225/45 R17");

        // Plakayı elle yazsa da (kendi aracı) yeni araç açılmaz, kayıtlı araç kullanılır.
        HtmlForm typed = HtmlForm.of(page("/lastik-oteli/yeni?musteri=" + hasan), FORM)
                .set("newPlate", "34 abc 123").set("shelfCode", "A-1").set("tireSize", "205/55 R16")
                .set("season", "WINTER");
        long id = saved(typed);
        assertThat(inShop(() -> storages.get(id)).getVehicleId()).isEqualTo(hasansCar);
        assertThat(inShop(() -> vehicles.listForCustomer(hasan))).hasSize(2);
    }

    @Test
    void saleAfterReturn_isForTheStorageCustomer_evenIfTheVehicleWasTransferred() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");
        long zeynep = fixtures.createCustomer(shop, "Zeynep Kara");
        TenantContext.runAsTenant(shop.tenantId(), () -> vehicles.transfer(hasansCar, zeynep));
        fixtures.returnStorage(shop, id);

        String detail = page("/lastik-oteli/" + id);

        assertThat(detail).contains("href=\"/satis/yeni?musteri=" + hasan + "\"")
                .doesNotContain("/satis/yeni?arac=");
    }

    @Test
    void qrAddress_afterLogin_returnsToTheRecord() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");
        String token = inShop(() -> storages.get(id)).getLabelToken();
        MockHttpSession fresh = new MockHttpSession();

        mvc.perform(get("/lastik-oteli/e/" + token).session(fresh)).andExpect(redirectedUrl("/giris"));
        String afterLogin = mvc.perform(post("/giris").session(fresh).with(csrf())
                        .param("phone", shop.staffPhone()).param("password", Fixtures.PASSWORD))
                .andReturn().getResponse().getRedirectedUrl();

        assertThat(afterLogin).isEqualTo("http://localhost/lastik-oteli/e/" + token);
    }

    @Test
    void concurrentCheckOuts_returnTheSetOnce() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");

        List<Object> notices = runConcurrently(4, () -> mvc.perform(post("/lastik-oteli/" + id + "/teslim")
                .session(staff).with(csrf())).andReturn().getFlashMap().get("notice"));

        assertThat(notices).filteredOn(java.util.Objects::nonNull).containsExactly("Emanet teslim edildi.");
        assertThat(inShop(() -> storages.get(id)).isReturned()).isTrue();
    }

    @Test
    void sameFormWithANewVehicleSentAtTheSameMoment_writesOneStorage() throws Exception {
        HtmlForm form = update(open().set("customerQuery", "35 zk 4567"), "new-customer");
        form.set("newCustomerName", "Zeynep Kara").set("shelfCode", "B-3").set("tireSize", "205/55 R16")
                .set("season", "SUMMER");
        HtmlForm ready = form;

        List<String> locations = runConcurrently(4, () -> save(ready).andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl());

        assertThat(locations).containsOnly(locations.get(0));
        assertThat(inShop(() -> repository.count())).isEqualTo(1);
    }

    @Test
    void shelfHint_warnsAboutAnotherSetOnTheSameShelf() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");

        String hint = mvc.perform(get("/lastik-oteli/denetim/raf").param("shelfCode", "a-12").session(staff))
                .andReturn().getResponse().getContentAsString();
        assertThat(hint).contains("Bu rafta başka emanet duruyor").contains("34 ABC 123").contains("Hasan Öztürk");

        // Düzenlenen kaydın kendisi sayılmaz; boş ya da başka raf uyarı vermez.
        for (String query : new String[] { "?shelfCode=A-12&except=" + id, "?shelfCode=A-13", "?shelfCode=", "" }) {
            String quiet = mvc.perform(get("/lastik-oteli/denetim/raf" + query).session(staff))
                    .andReturn().getResponse().getContentAsString();
            assertThat(quiet).as(query).contains("id=\"raf-uyarisi\"").doesNotContain("Bu rafta");
        }
        // Teslim edilen takım rafı boşaltır.
        fixtures.returnStorage(shop, id);
        assertThat(mvc.perform(get("/lastik-oteli/denetim/raf").param("shelfCode", "A-12").session(staff))
                .andReturn().getResponse().getContentAsString()).doesNotContain("Bu rafta");
    }

    // --- Liste ---

    @Test
    void list_showsStoredSets_searchesThem_andHasAReturnedTab() throws Exception {
        long stored = fixtures.createStorage(shop, hasan, hasansCar, "A-12");
        long returned = fixtures.createStorage(shop, hasan, hasansCar, "R-9");
        fixtures.returnStorage(shop, returned);

        String list = page("/lastik-oteli");
        assertThat(list).contains("href=\"/lastik-oteli/" + stored + "\"").doesNotContain("href=\"/lastik-oteli/" + returned + "\"")
                .contains(">A-12<").contains("34 ABC 123").contains("Hasan Öztürk").contains("href=\"/lastik-oteli/yeni\"");
        for (String query : new String[] { "34abc", "hasan", "a-12" }) {
            String found = mvc.perform(get("/lastik-oteli").param("q", query).header("HX-Request", "true").session(staff))
                    .andReturn().getResponse().getContentAsString();
            assertThat(found).as(query).contains("href=\"/lastik-oteli/" + stored + "\"").doesNotContain("<html");
        }
        assertThat(page("/lastik-oteli?q=bulunmaz")).contains("Emanet bulunamadı.");

        String returnedTab = page("/lastik-oteli?sekme=teslim");
        assertThat(returnedTab).contains("href=\"/lastik-oteli/" + returned + "\"").contains("Teslim ")
                .doesNotContain("href=\"/lastik-oteli/" + stored + "\"").contains("name=\"sekme\" value=\"teslim\"");
        assertThat(page("/lastik-oteli?sekme=teslim&q=a-12")).contains("Emanet bulunamadı.");
    }

    @Test
    void emptyList_saysSo_andHomeAndCustomerPageLinkToTheHotel() throws Exception {
        assertThat(page("/lastik-oteli")).contains("Rafta emanet lastik yok.");
        assertThat(page("/lastik-oteli?sekme=teslim")).contains("Henüz teslim edilen emanet yok.");
        assertThat(page("/")).contains("href=\"/lastik-oteli\" class=\"tile").contains("Emanet al, etiket, teslim");

        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");
        String customerPage = page("/musteriler/" + hasan);
        assertThat(customerPage).contains("Raftaki emanet lastikler").contains("href=\"/lastik-oteli/" + id + "\"")
                .contains("href=\"/lastik-oteli/yeni?musteri=" + hasan + "\"");
        fixtures.returnStorage(shop, id);
        assertThat(page("/musteriler/" + hasan)).contains("Rafta emanet lastiği yok.")
                .doesNotContain("href=\"/lastik-oteli/" + id + "\"");
    }

    // --- Düzenleme ve teslim ---

    @Test
    void storedSet_canBeEdited_byStaff() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");
        HtmlForm form = HtmlForm.of(page("/lastik-oteli/" + id + "/duzenle"), "duzenle-formu");
        assertThat(form.get("shelfCode")).isEqualTo("A-12");
        assertThat(form.get("season")).isEqualTo("WINTER");

        refused(mvc.perform(form.set("shelfCode", "").post("/lastik-oteli/" + id).session(staff).with(csrf())),
                "Raf kodu boş olamaz");
        mvc.perform(form.set("shelfCode", "c-7").set("quantity", "2").post("/lastik-oteli/" + id).session(staff).with(csrf()))
                .andExpect(redirectedUrl("/lastik-oteli/" + id))
                .andExpect(flash().attribute("notice",
                        "Emanet güncellendi. Raf kodu değişti; etiketi yeniden yazdırıp takıma yapıştırın."));
        mvc.perform(form.set("quantity", "3").post("/lastik-oteli/" + id).session(staff).with(csrf()))
                .andExpect(flash().attribute("notice", "Emanet güncellendi."));

        TireStorage storage = inShop(() -> storages.get(id));
        assertThat(storage.getShelfCode()).isEqualTo("C-7");
        assertThat(storage.getQuantity()).isEqualTo(3);
        assertThat(storage.getCustomerId()).isEqualTo(hasan);
    }

    @Test
    void checkOut_isConfirmed_final_andOffersASale() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");

        assertThat(page("/lastik-oteli/" + id + "/teslim")).contains("A-12").contains("34 ABC 123")
                .contains("bir daha değiştirilemez");
        mvc.perform(post("/lastik-oteli/" + id + "/teslim").session(staff).with(csrf()))
                .andExpect(redirectedUrl("/lastik-oteli/" + id))
                .andExpect(flash().attribute("notice", "Emanet teslim edildi."));

        TireStorage storage = inShop(() -> storages.get(id));
        assertThat(storage.getStatus()).isEqualTo(StorageStatus.RETURNED);
        assertThat(storage.getReturnedBy()).isEqualTo(shop.staffId());
        String detail = page("/lastik-oteli/" + id);
        assertThat(detail).contains("Teslim edildi").contains("href=\"/satis/yeni?arac=" + hasansCar + "\"")
                .contains("Bu teslimle satış başlat").doesNotContain("/duzenle\"").doesNotContain("/teslim\"");
        // Satış ekranı müşteri ve araç dolu açılır.
        HtmlForm sale = HtmlForm.of(page("/satis/yeni?arac=" + hasansCar), "satis-formu");
        assertThat(sale.get("vehicleId")).isEqualTo(Long.toString(hasansCar));
        assertThat(sale.get("customerId")).isEqualTo(Long.toString(hasan));

        // İkinci kez işlenmez; teslim edilen kayıt düzenlenemez.
        for (ResultActions again : List.of(
                mvc.perform(post("/lastik-oteli/" + id + "/teslim").session(staff).with(csrf())),
                mvc.perform(get("/lastik-oteli/" + id + "/teslim").session(staff)))) {
            again.andExpect(redirectedUrl("/lastik-oteli/" + id))
                    .andExpect(flash().attribute("warning", "Bu emanet zaten teslim edilmiş."));
        }
        mvc.perform(get("/lastik-oteli/" + id + "/duzenle").session(staff))
                .andExpect(flash().attribute("warning", "Teslim edilen emanet değiştirilemez."));
        mvc.perform(post("/lastik-oteli/" + id).session(staff).with(csrf()).param("shelfCode", "Z-9"))
                .andExpect(flash().attribute("warning", "Teslim edilen emanet değiştirilemez."));
        assertThat(inShop(() -> storages.get(id)).getShelfCode()).isEqualTo("A-12");
    }

    @Test
    void pages_needLogin_andWritesNeedCsrf() throws Exception {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-12");

        for (String url : new String[] { "/lastik-oteli", "/lastik-oteli/yeni", "/lastik-oteli/" + id,
                "/lastik-oteli/" + id + "/etiket" }) {
            mvc.perform(get(url)).andExpect(redirectedUrl("/giris"));
        }
        mvc.perform(post("/lastik-oteli/" + id + "/teslim").session(staff)).andExpect(redirectedUrl("/giris?sure"));
        assertThat(inShop(() -> storages.get(id)).isReturned()).isFalse();
    }

    @Test
    void shelfWarning_isShownAgain_whenTheFormIsRedrawn() throws Exception {
        fixtures.createStorage(shop, hasan, hasansCar, "A-12");

        // Kayıt hatasıyla yeniden çizilen formda (betik olmadan da) uyarı görünür.
        refused(open().set("shelfCode", "a-12"), "Bu rafta başka emanet duruyor");
    }

    // --- Yardımcılar ---

    private static <T> List<T> runConcurrently(int threads, java.util.concurrent.Callable<T> task) throws Exception {
        java.util.concurrent.ExecutorService executor = java.util.concurrent.Executors.newFixedThreadPool(threads);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<T>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new java.util.ArrayList<>();
            for (java.util.concurrent.Future<T> future : futures) {
                results.add(future.get(60, java.util.concurrent.TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
        }
    }

    /** Kayıtlı araçla, geçerli bilgilerle doldurulmuş form. */
    private HtmlForm validForm() throws Exception {
        return update(open(), "vehicle:" + hasansCar).set("shelfCode", "A-1").set("season", "WINTER");
    }

    private HtmlForm open() throws Exception {
        html = page("/lastik-oteli/yeni");
        return HtmlForm.of(html, FORM);
    }

    private HtmlForm update(HtmlForm form, String op) throws Exception {
        html = mvc.perform(form.post("/lastik-oteli/yeni/guncelle").param("op", op).session(staff).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return HtmlForm.of(html, FORM);
    }

    private ResultActions save(HtmlForm form) throws Exception {
        return mvc.perform(form.post("/lastik-oteli").session(staff).with(csrf()));
    }

    private long saved(HtmlForm form) throws Exception {
        String location = save(form).andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(location).matches("/lastik-oteli/\\d+");
        return Long.parseLong(location.substring("/lastik-oteli/".length()));
    }

    private HtmlForm refused(HtmlForm form, String message) throws Exception {
        refused(save(form), message);
        return HtmlForm.of(html, FORM);
    }

    private void refused(ResultActions result, String message) throws Exception {
        html = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains(message);
    }

    private String page(String url) throws Exception {
        html = mvc.perform(get(url).session(staff)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return html;
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
