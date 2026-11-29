package app.shop.web.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.shop.product.Product;
import app.shop.product.ProductKind;
import app.shop.product.ProductRepository;
import app.shop.product.ProductService;
import app.shop.product.StockMovement;
import app.shop.product.StockMovementType;
import app.shop.product.StockService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;
import app.shop.tire.TireService;
import app.shop.tire.TireSize;
import app.shop.tire.TireSpec;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class StockFlowTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    ProductService products;

    @Autowired
    TireService tires;

    @Autowired
    StockService stock;

    Shop shop;
    MockHttpSession owner;
    MockHttpSession staff;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        staff = logins.asStaff(shop);
    }

    // --- Arama (4.4) ---

    /** Kabul ölçütü ekranda da geçerli: tarifteki dört yazım aynı ürünü bulur. */
    @ParameterizedTest
    @ValueSource(strings = { "2055516", "205 55 16", "205/55 R16", "205/55r16" })
    void searchBySize_findsTheSameTiresInAllFourSpellings(String query) throws Exception {
        fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 12);
        fixtures.createTire(shop, "Michelin", "Primacy 4", "205/55 R16", Season.SUMMER, "4100", 8);
        fixtures.createTire(shop, "Petlas", "Explero", "215/65 R16", Season.ALL_SEASON, "3600", 2);

        mvc.perform(get("/stok").param("q", query).session(staff))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lassa Snoways 4 205/55 R16 91H")))
                .andExpect(content().string(containsString("Michelin Primacy 4 205/55 R16 91H")))
                .andExpect(content().string(not(containsString("Petlas Explero"))));
    }

    @Test
    void wordsNextToTheSize_filterBySeasonAndBrand() throws Exception {
        fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 12);
        fixtures.createTire(shop, "Michelin", "Alpin 6", "205/55 R16", Season.WINTER, "4300", 4);
        fixtures.createTire(shop, "Michelin", "Primacy 4", "205/55 R16", Season.SUMMER, "4100", 8);

        mvc.perform(get("/stok").param("q", "2055516 kış").session(staff))
                .andExpect(content().string(containsString("Lassa Snoways 4")))
                .andExpect(content().string(containsString("Michelin Alpin 6")))
                .andExpect(content().string(not(containsString("Michelin Primacy 4"))));
        mvc.perform(get("/stok").param("q", "2055516 michelin").session(staff))
                .andExpect(content().string(containsString("Michelin Alpin 6")))
                .andExpect(content().string(containsString("Michelin Primacy 4")))
                .andExpect(content().string(not(containsString("Lassa Snoways 4"))));
        mvc.perform(get("/stok").param("q", "205/55 R16 MİCHELİN kışlık").session(staff))
                .andExpect(content().string(containsString("Michelin Alpin 6")))
                .andExpect(content().string(not(containsString("Michelin Primacy 4"))))
                .andExpect(content().string(not(containsString("Lassa Snoways 4"))));
    }

    @Test
    void withoutASize_searchesByNameAndBrand() throws Exception {
        fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 12);
        fixtures.createService(shop, "Balans ayarı", "150");
        fixtures.createOtherProduct(shop, "Çelik jant 16 inç", "1200", 4);

        mvc.perform(get("/stok").param("q", "balans").session(staff))
                .andExpect(content().string(containsString("Balans ayarı")))
                .andExpect(content().string(not(containsString("Lassa"))));
        mvc.perform(get("/stok").param("q", "LASSA snow").session(staff))
                .andExpect(content().string(containsString("Lassa Snoways 4")))
                .andExpect(content().string(not(containsString("Balans"))));
        mvc.perform(get("/stok").param("q", "celik jant").session(staff))
                .andExpect(content().string(containsString("Çelik jant 16 inç")));
        mvc.perform(get("/stok").param("q", "bulunmaz").session(staff))
                .andExpect(content().string(containsString("Ürün bulunamadı.")));
        // Mevsim kelimesi yalnızca tam kelimeyken süzgeçtir: "beyaz" yaz lastiği aramaz.
        fixtures.createOtherProduct(shop, "Beyaz subap kapağı", "15", 50);
        mvc.perform(get("/stok").param("q", "beyaz").session(staff))
                .andExpect(content().string(containsString("Beyaz subap kapağı")));
    }

    @Test
    void list_showsNameSeasonShelfQuantityAndPrice() throws Exception {
        createProduct(tireForm().param("shelfCode", "A3").param("openingQuantity", "12"));

        mvc.perform(get("/stok").session(staff))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lassa Snoways 4 205/55 R16 91H")))
                // Listedeki mevsim etiketi (süzgeç düğmesi değil)
                .andExpect(content().string(containsString("class=\"badge\">Kış</span>")))
                .andExpect(content().string(containsString("Raf A3")))
                .andExpect(content().string(containsString("12 adet")))
                .andExpect(content().string(containsString("3.250,00 TL")));
    }

    @Test
    void filters_narrowByKindSeasonAndLowStock() throws Exception {
        fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 12);
        fixtures.createTire(shop, "Michelin", "Primacy 4", "205/55 R16", Season.SUMMER, "4100", 8);
        fixtures.createService(shop, "Balans ayarı", "150");
        long low = createProduct(otherForm().param("name", "Subap").param("openingQuantity", "3").param("minQuantity", "5"));

        mvc.perform(get("/stok").param("tur", "SERVICE").session(staff))
                .andExpect(content().string(containsString("Balans ayarı")))
                .andExpect(content().string(not(containsString("Lassa"))))
                .andExpect(content().string(not(containsString("Subap"))));
        mvc.perform(get("/stok").param("mevsim", "SUMMER").session(staff))
                .andExpect(content().string(containsString("Michelin Primacy 4")))
                .andExpect(content().string(not(containsString("Lassa Snoways 4"))))
                .andExpect(content().string(not(containsString("Balans"))));
        mvc.perform(get("/stok").param("azalan", "1").session(staff))
                .andExpect(content().string(containsString("href=\"/stok/" + low + "\"")))
                .andExpect(content().string(containsString("azaldı")))
                .andExpect(content().string(not(containsString("Lassa Snoways 4"))))
                // Hizmette stok tutulmaz; azalanlar listesine girmez.
                .andExpect(content().string(not(containsString("Balans"))));
        // Tanınmayan süzgeç değeri yok sayılır.
        mvc.perform(get("/stok").param("tur", "UCAK").param("mevsim", "BAHAR").session(staff))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Lassa Snoways 4")));
    }

    @Test
    void lowStockLabel_appearsWhenQuantityIsAtOrBelowTheMinimum() throws Exception {
        long atMinimum = createProduct(otherForm().param("name", "Sınırda").param("openingQuantity", "4").param("minQuantity", "4"));
        long above = createProduct(otherForm().param("name", "Bol").param("openingQuantity", "5").param("minQuantity", "4"));

        mvc.perform(get("/stok/" + atMinimum).session(staff)).andExpect(content().string(containsString("azaldı")));
        mvc.perform(get("/stok/" + above).session(staff)).andExpect(content().string(not(containsString("azaldı"))));
    }

    @Test
    void searchWhileTyping_getsOnlyTheResultList() throws Exception {
        fixtures.createService(shop, "Balans ayarı", "150");

        mvc.perform(get("/stok").param("q", "balans").header("HX-Request", "true").session(staff))
                .andExpect(content().string(containsString("id=\"sonuclar\"")))
                .andExpect(content().string(containsString("Balans ayarı")))
                .andExpect(content().string(not(containsString("<html"))));
    }

    @Test
    void seasonWordWithoutASize_findsTiresOfThatSeason_andProductsNamedWithThatWord() throws Exception {
        fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 12);
        fixtures.createTire(shop, "Michelin", "Primacy 4", "205/55 R16", Season.SUMMER, "4100", 8);
        fixtures.createService(shop, "Kışlık lastik takma", "400");
        fixtures.createService(shop, "Balans ayarı", "150");

        // Mevsim kelimesi lastikleri mevsime göre getirir ama adında geçen hizmeti de dışlamaz.
        mvc.perform(get("/stok").param("q", "kışlık").session(staff))
                .andExpect(content().string(containsString("Lassa Snoways 4")))
                .andExpect(content().string(containsString("Kışlık lastik takma")))
                .andExpect(content().string(not(containsString("Michelin Primacy 4"))))
                .andExpect(content().string(not(containsString("Balans ayarı"))));
        mvc.perform(get("/stok").param("q", "kışlık lastik takma").session(staff))
                .andExpect(content().string(containsString("Kışlık lastik takma")))
                .andExpect(content().string(not(containsString("Lassa Snoways 4"))));
        // Ebat varken mevsim kelimesi kesin süzgeçtir.
        mvc.perform(get("/stok").param("q", "2055516 kışlık").session(staff))
                .andExpect(content().string(containsString("Lassa Snoways 4")))
                .andExpect(content().string(not(containsString("Kışlık lastik takma"))))
                .andExpect(content().string(not(containsString("Michelin Primacy 4"))));
    }

    @Test
    void compactSpellingWithR_findsTheTire() throws Exception {
        fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 12);

        for (String query : new String[] { "20555R16", "20555r16", "205.55.16" }) {
            mvc.perform(get("/stok").param("q", query).session(staff))
                    .andExpect(content().string(containsString("Lassa Snoways 4 205/55 R16 91H")));
        }
    }

    @Test
    void search_treatsWildcardCharactersLiterally_andShowsAtMostFifty() throws Exception {
        for (int i = 0; i < 50; i++) {
            fixtures.createService(shop, "Toplu hizmet %02d".formatted(i), "10");
        }
        // Kelimenin içindeki % ve _ joker sayılmaz: "top_u" ve "to%u", "toplu" ile eşleşmez.
        for (String query : new String[] { "top_u", "to%u", "top\\u" }) {
            mvc.perform(get("/stok").param("q", query).session(staff))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Ürün bulunamadı.")));
        }
        // Yalnızca noktalama yazılırsa arama boş sayılır.
        mvc.perform(get("/stok").param("q", "%").session(staff))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Toplu hizmet 00")));
        mvc.perform(get("/stok").param("q", "toplu").session(staff))
                .andExpect(content().string(not(containsString("İlk 50 ürün gösteriliyor"))));

        fixtures.createService(shop, "Toplu hizmet 50", "10");

        mvc.perform(get("/stok").param("q", "toplu").session(staff))
                .andExpect(content().string(containsString("İlk 50 ürün gösteriliyor")));
    }

    // --- Yeni ürün (yalnızca dükkân sahibi) ---

    @Test
    void newTire_getsItsNameFromBrandPatternAndSize_andAnOpeningMovement() throws Exception {
        long id = createProduct(tireForm()
                .param("size", "2055516")
                .param("openingQuantity", "12")
                .param("purchasePrice", "2.700")
                .param("minQuantity", "4")
                .param("shelfCode", "A3"));

        Product product = product(id);
        assertThat(product.getKind()).isEqualTo(ProductKind.TIRE);
        assertThat(product.getName()).isEqualTo("Lassa Snoways 4 205/55 R16 91H");
        assertThat(product.getBrand()).isEqualTo("Lassa");
        assertThat(product.getSalePriceGross()).isEqualByComparingTo("3250.00");
        assertThat(product.getVatRate()).isEqualByComparingTo("20");
        assertThat(product.getPurchasePriceGross()).isEqualByComparingTo("2700.00");
        assertThat(product.getQuantity()).isEqualTo(12);
        assertThat(product.getMinQuantity()).isEqualTo(4);
        assertThat(product.getTenantId()).isEqualTo(shop.tenantId());

        TireSpec tire = inShop(() -> tires.find(id).orElseThrow());
        assertThat(tire.getSize()).isEqualTo(new TireSize(205, 55, new BigDecimal("16")));
        assertThat(tire.getSeason()).isEqualTo(Season.WINTER);
        assertThat(tire.getPattern()).isEqualTo("Snoways 4");

        List<StockMovement> history = inShop(() -> stock.history(id, 10));
        assertThat(history).hasSize(1);
        assertThat(history.get(0).getType()).isEqualTo(StockMovementType.ADJUSTMENT);
        assertThat(history.get(0).getQuantity()).isEqualTo(12);
        assertThat(history.get(0).getNote()).isEqualTo("Açılış stoğu");
        assertThat(history.get(0).getCreatedBy()).isEqualTo(shop.ownerId());
    }

    @Test
    void newServiceAndOtherProduct_areSaved() throws Exception {
        long service = createProduct(post("/stok").session(owner).with(csrf())
                .param("kind", "SERVICE").param("name", "Balans ayarı").param("salePrice", "150")
                // Hizmette bu alanlar yok sayılır.
                .param("openingQuantity", "7").param("shelfCode", "X1").param("brand", "Marka"));
        long other = createProduct(otherForm().param("name", "Subap").param("brand", "Alligator")
                .param("salePrice", "25,50").param("vatRate", "10"));

        Product savedService = product(service);
        assertThat(savedService.getQuantity()).isZero();
        assertThat(savedService.getShelfCode()).isNull();
        assertThat(savedService.getBrand()).isNull();
        assertThat(inShop(() -> tires.find(service))).isEmpty();

        Product savedOther = product(other);
        assertThat(savedOther.getName()).isEqualTo("Subap");
        assertThat(savedOther.getBrand()).isEqualTo("Alligator");
        assertThat(savedOther.getSalePriceGross()).isEqualByComparingTo("25.50");
        assertThat(savedOther.getVatRate()).isEqualByComparingTo("10");
        // Marka da aranabilir.
        mvc.perform(get("/stok").param("q", "alligator").session(staff))
                .andExpect(content().string(containsString("Subap")));
    }

    @Test
    void invalidProduct_isExplainedInTurkish_andNothingIsSaved() throws Exception {
        mvc.perform(post("/stok").session(owner).with(csrf()).param("kind", "TIRE"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Marka boş olamaz")))
                .andExpect(content().string(containsString("Ebat boş olamaz")))
                .andExpect(content().string(containsString("Mevsimi seçin")))
                .andExpect(content().string(containsString("Satış fiyatı boş olamaz")));
        submit(tireForm().param("size", "195 R14C"))
                .andExpect(content().string(containsString("Ebat tanınmadı. Şöyle yazın: 205/55 R16")));
        submit(tireForm().param("salePrice", "üç bin"))
                .andExpect(content().string(containsString("Satış fiyatını rakamla yazın")));
        submit(tireForm().param("vatRate", "120"))
                .andExpect(content().string(containsString("KDV oranı 0 ile 100 arasında olmalı")));
        submit(tireForm().param("purchasePrice", "-5"))
                .andExpect(content().string(containsString("Alış fiyatını rakamla yazın")));
        submit(tireForm().param("openingQuantity", "on iki"))
                .andExpect(content().string(containsString("Adet 0 ile 100.000 arasında bir sayı olmalı")));
        submit(tireForm().param("openingQuantity", "150000"))
                .andExpect(content().string(containsString("Adet 0 ile 100.000 arasında bir sayı olmalı")));
        submit(tireForm().param("minQuantity", "-1"))
                .andExpect(content().string(containsString("Asgari adet 0 ile 100.000 arasında bir sayı olmalı")));
        mvc.perform(post("/stok").session(owner).with(csrf()).param("kind", "OTHER").param("salePrice", "10"))
                .andExpect(content().string(containsString("Ad boş olamaz")));

        assertThat(productCount()).isZero();
    }

    @Test
    void speedIndexIsStoredInUpperCase_andHiddenBrandDoesNotBlockAService() throws Exception {
        long tire = createProduct(tireForm().param("speedIndex", "h"));
        assertThat(product(tire).getName()).isEqualTo("Lassa Snoways 4 205/55 R16 91H");

        // Hizmette marka alanı gizlidir; önceki türden kalan uzun değer kaydı engellemez.
        long service = createProduct(new Form().param("kind", "SERVICE").param("name", "Balans ayarı")
                .param("salePrice", "150").param("brand", "x".repeat(80)));
        assertThat(product(service).getBrand()).isNull();
    }

    @Test
    void vatRateWithDecimals_isShownWithAComma() throws Exception {
        long id = createProduct(otherForm().param("name", "Özel oranlı ürün").param("vatRate", "18,5"));

        mvc.perform(get("/stok/" + id).session(staff)).andExpect(content().string(containsString("%18,5")));
    }

    @Test
    void productPage_saysWhenOlderMovementsAreNotListed() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        inShop(() -> {
            for (int i = 0; i < 48; i++) {
                stock.receive(id, 1, null, null, shop.staffId());
            }
            return null;
        });
        // 49 hareket: hepsi listelenir, not yok.
        mvc.perform(get("/stok/" + id).session(staff))
                .andExpect(content().string(not(containsString("Son 50 hareket gösteriliyor"))));

        inShop(() -> {
            stock.receive(id, 1, null, null, shop.staffId());
            stock.receive(id, 1, null, null, shop.staffId());
            return null;
        });
        // 51 hareket: son 50 listelenir, açılış stoğu sayfada yoktur ve bu söylenir.
        mvc.perform(get("/stok/" + id).session(staff))
                .andExpect(content().string(containsString("Son 50 hareket gösteriliyor")))
                .andExpect(content().string(not(containsString("Açılış stoğu"))))
                .andExpect(content().string(containsString("60 adet")));
    }

    // --- Ürün sayfası ve hareket geçmişi ---

    @Test
    void productPage_showsStockPriceAndHistoryWithWhoAndWhen() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        inShop(() -> {
            stock.receive(id, 4, null, "Toptancıdan geldi", shop.staffId());
            return null;
        });

        mvc.perform(get("/stok/" + id).session(staff))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("14 adet")))
                .andExpect(content().string(containsString("3.250,00 TL")))
                .andExpect(content().string(containsString("%20")))
                // Hareket satırındaki tür etiketi (sayfadaki düğme değil)
                .andExpect(content().string(containsString("<span class=\"font-semibold\">Stok girişi</span>")))
                .andExpect(content().string(containsString("<span class=\"font-semibold\">Düzeltme</span>")))
                .andExpect(content().string(containsString("+4")))
                .andExpect(content().string(containsString("Toptancıdan geldi")))
                .andExpect(content().string(containsString("Açılış stoğu")))
                .andExpect(content().string(containsString("+10")))
                // Hareketi yazanın adı
                .andExpect(content().string(containsString(shop.name() + " Çalışanı")))
                .andExpect(content().string(containsString(shop.name() + " Sahibi")))
                // Tarih gün.ay.yıl saat:dakika biçiminde
                .andExpect(content().string(org.hamcrest.Matchers.matchesPattern(
                        "(?s).*\\d{2}\\.\\d{2}\\.\\d{4} \\d{2}:\\d{2}.*")));
    }

    @Test
    void servicePage_hasNoStockActions() throws Exception {
        long service = fixtures.createService(shop, "Balans ayarı", "150");

        mvc.perform(get("/stok/" + service).session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hizmette stok tutulmaz.")))
                .andExpect(content().string(not(containsString("/giris"))))
                .andExpect(content().string(not(containsString("/duzeltme"))));
        mvc.perform(get("/stok/" + service + "/giris").session(owner)).andExpect(status().isNotFound());
        mvc.perform(get("/stok/" + service + "/duzeltme").session(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/stok/" + service + "/giris").session(owner).with(csrf()).param("quantity", "1"))
                .andExpect(status().isNotFound());
    }

    // --- Stok girişi (dükkân sahibi ve çalışan) ---

    @Test
    void stockEntry_byStaff_addsToStock() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);

        mvc.perform(get("/stok/" + id + "/giris").session(staff))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("10 adet")))
                .andExpect(content().string(containsString("name=\"quantity\"")));

        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf())
                        .param("quantity", "4").param("note", "Toptancıdan geldi"))
                .andExpect(redirectedUrl("/stok/" + id))
                .andExpect(flash().attribute("notice", "Stok girişi kaydedildi: +4 adet."));

        assertThat(product(id).getQuantity()).isEqualTo(14);
        StockMovement movement = inShop(() -> stock.history(id, 1)).get(0);
        assertThat(movement.getType()).isEqualTo(StockMovementType.PURCHASE);
        assertThat(movement.getCreatedBy()).isEqualTo(shop.staffId());
        assertThat(movement.getNote()).isEqualTo("Toptancıdan geldi");
    }

    @Test
    void stockEntry_withInvalidQuantity_isExplained_andChangesNothing() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);

        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf()))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Adet boş olamaz")));
        for (String quantity : new String[] { "0", "-4", "dört", "1,5", "1000000" }) {
            mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf()).param("quantity", quantity))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Adet 1 ile 100.000 arasında bir sayı olmalı")));
        }
        mvc.perform(post("/stok/" + id + "/giris").session(owner).with(csrf())
                        .param("quantity", "4").param("unitCost", "pahalı"))
                .andExpect(content().string(containsString("Alış fiyatını rakamla yazın")));

        assertThat(product(id).getQuantity()).isEqualTo(10);
    }

    // --- Alış fiyatı: çalışan göremez, giremez ---

    @Test
    void purchasePrice_isShownToOwner_butNeverSentToStaff() throws Exception {
        long id = createProduct(tireForm().param("purchasePrice", "2.711,11").param("openingQuantity", "10"));
        mvc.perform(post("/stok/" + id + "/giris").session(owner).with(csrf())
                        .param("quantity", "4").param("unitCost", "2.722,22"))
                .andExpect(status().is3xxRedirection());

        // Dükkân sahibi: son alış fiyatı ve harekette birim alış görünür.
        mvc.perform(get("/stok/" + id).session(owner))
                .andExpect(content().string(containsString("Son alış fiyatı")))
                .andExpect(content().string(containsString("2.722,22 TL")))
                // Hareket satırında da birim alış görünür.
                .andExpect(content().string(containsString("Birim alış: <span>2.722,22 TL</span>")));
        mvc.perform(get("/stok/" + id + "/giris").session(owner))
                .andExpect(content().string(containsString("name=\"unitCost\"")));

        // Çalışan: hiçbir sayfada alış fiyatı yok.
        for (String page : new String[] { "/stok", "/stok/" + id, "/stok/" + id + "/giris" }) {
            mvc.perform(get(page).session(staff))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("2.722"))))
                    .andExpect(content().string(not(containsString("2.711"))))
                    // ("Çalışan" sözcüğü "alış" içerir; bu yüzden tam ifadeler aranır.)
                    .andExpect(content().string(not(containsString("alış fiyatı"))))
                    .andExpect(content().string(not(containsString("Birim alış"))))
                    .andExpect(content().string(not(containsString("Alış"))))
                    .andExpect(content().string(not(containsString("unitCost"))));
        }
    }

    @Test
    void purchasePriceSentByStaff_isIgnored() throws Exception {
        long id = createProduct(tireForm().param("purchasePrice", "2.700").param("openingQuantity", "10"));

        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf())
                        .param("quantity", "4").param("unitCost", "1"))
                .andExpect(status().is3xxRedirection());

        assertThat(product(id).getQuantity()).isEqualTo(14);
        assertThat(product(id).getPurchasePriceGross()).isEqualByComparingTo("2700.00");
        assertThat(inShop(() -> stock.history(id, 1)).get(0).getUnitCostGross()).isNull();
    }

    @Test
    void invalidStockEntryByStaff_isRedrawnWithoutThePurchasePriceField() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);

        // Çalışan elle alış fiyatı gönderse bile hata sayfasına geri yazılmaz.
        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf())
                        .param("quantity", "0").param("unitCost", "7.777,77"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Adet 1 ile 100.000 arasında bir sayı olmalı")))
                .andExpect(content().string(not(containsString("unitCost"))))
                .andExpect(content().string(not(containsString("7.777"))));
    }

    // --- Tekrar koruması: aynı form iki kez gönderilirse kayıt bir kez yazılır ---

    @Test
    void sameStockEntryFormSentTwice_addsStockOnce() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        String requestId = hiddenRequestId(get("/stok/" + id + "/giris").session(staff));

        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf())
                        .param("quantity", "4").param("requestId", requestId))
                .andExpect(flash().attribute("notice", "Stok girişi kaydedildi: +4 adet."));
        // Yanıt kayboldu, kullanıcı sayfayı yeniledi: tarayıcı aynı formu yeniden gönderir.
        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf())
                        .param("quantity", "4").param("requestId", requestId))
                .andExpect(redirectedUrl("/stok/" + id))
                .andExpect(flash().attribute("notice", "Bu kayıt zaten yapılmıştı; ikinci kez işlenmedi."));

        assertThat(product(id).getQuantity()).isEqualTo(14);
        assertThat(inShop(() -> stock.history(id, 10))).hasSize(2);

        // Yeni açılan form yeni bir kimlik taşır; ikinci gerçek giriş engellenmez.
        String nextRequestId = hiddenRequestId(get("/stok/" + id + "/giris").session(staff));
        assertThat(nextRequestId).isNotEqualTo(requestId);
        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf())
                        .param("quantity", "4").param("requestId", nextRequestId))
                .andExpect(flash().attribute("notice", "Stok girişi kaydedildi: +4 adet."));
        assertThat(product(id).getQuantity()).isEqualTo(18);
    }

    @Test
    void sameNewProductFormSentTwice_createsOneProductAndOneOpeningMovement() throws Exception {
        String requestId = hiddenRequestId(get("/stok/yeni").session(owner));

        long first = createProduct(tireForm().param("openingQuantity", "12").param("requestId", requestId));
        String secondLocation = submit(tireForm().param("openingQuantity", "12").param("requestId", requestId))
                .andExpect(flash().attribute("notice", "Bu kayıt zaten yapılmıştı; ikinci kez işlenmedi."))
                .andReturn().getResponse().getRedirectedUrl();

        assertThat(secondLocation).isEqualTo("/stok/" + first);
        assertThat(productCount()).isEqualTo(1);
        assertThat(product(first).getQuantity()).isEqualTo(12);
        assertThat(inShop(() -> stock.history(first, 10))).hasSize(1);
    }

    @Test
    void formWithoutOrWithBrokenRequestId_isStillSaved() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);

        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf()).param("quantity", "1"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/stok/" + id + "/giris").session(staff).with(csrf())
                        .param("quantity", "1").param("requestId", "kimlik-degil"))
                .andExpect(status().is3xxRedirection());

        assertThat(product(id).getQuantity()).isEqualTo(12);
    }

    // --- Düzeltme (yalnızca dükkân sahibi, neden zorunlu) ---

    @Test
    void adjustment_byOwner_bringsStockToTheCountedQuantity() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);

        mvc.perform(get("/stok/" + id + "/duzeltme").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("10 adet")));

        mvc.perform(post("/stok/" + id + "/duzeltme").session(owner).with(csrf())
                        .param("countedQuantity", "8").param("reason", "Sayımda 2 eksik çıktı"))
                .andExpect(redirectedUrl("/stok/" + id))
                .andExpect(flash().attribute("notice", "Stok düzeltildi: -2 adet."));

        assertThat(product(id).getQuantity()).isEqualTo(8);
        StockMovement movement = inShop(() -> stock.history(id, 1)).get(0);
        assertThat(movement.getType()).isEqualTo(StockMovementType.ADJUSTMENT);
        assertThat(movement.getQuantity()).isEqualTo(-2);
        assertThat(movement.getNote()).isEqualTo("Sayımda 2 eksik çıktı");

        mvc.perform(post("/stok/" + id + "/duzeltme").session(owner).with(csrf())
                        .param("countedQuantity", "8").param("reason", "Yeniden sayıldı"))
                .andExpect(flash().attribute("notice", "Stok zaten 8 adet; değişiklik yapılmadı."));
        assertThat(inShop(() -> stock.history(id, 10))).hasSize(2);
    }

    @Test
    void adjustment_needsAReasonAndAValidCount() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);

        mvc.perform(post("/stok/" + id + "/duzeltme").session(owner).with(csrf()).param("countedQuantity", "8"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Neden boş olamaz")));
        mvc.perform(post("/stok/" + id + "/duzeltme").session(owner).with(csrf()).param("reason", "Sayım"))
                .andExpect(content().string(containsString("Sayılan adet boş olamaz")));
        mvc.perform(post("/stok/" + id + "/duzeltme").session(owner).with(csrf())
                        .param("countedQuantity", "-1").param("reason", "Sayım"))
                .andExpect(content().string(containsString("Sayılan adet 0 ile 100.000 arasında bir sayı olmalı")));

        assertThat(product(id).getQuantity()).isEqualTo(10);
    }

    // --- Yetki sunucuda: çalışan ürün açamaz, düzenleyemez, düzeltemez ---

    @Test
    void staff_cannotCreateEditOrAdjust() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);

        mvc.perform(get("/stok/yeni").session(staff)).andExpect(status().isForbidden());
        mvc.perform(post("/stok").session(staff).with(csrf()).param("kind", "OTHER").param("name", "Kaçak")
                .param("salePrice", "1")).andExpect(status().isForbidden());
        mvc.perform(get("/stok/" + id + "/duzenle").session(staff)).andExpect(status().isForbidden());
        mvc.perform(post("/stok/" + id).session(staff).with(csrf()).param("brand", "Lassa").param("size", "2055516")
                .param("season", "WINTER").param("salePrice", "1")).andExpect(status().isForbidden());
        mvc.perform(get("/stok/" + id + "/duzeltme").session(staff)).andExpect(status().isForbidden());
        mvc.perform(post("/stok/" + id + "/duzeltme").session(staff).with(csrf())
                .param("countedQuantity", "0").param("reason", "Kaçak")).andExpect(status().isForbidden());

        Product untouched = product(id);
        assertThat(untouched.getQuantity()).isEqualTo(10);
        assertThat(untouched.getSalePriceGross()).isEqualByComparingTo("3250");
        assertThat(productCount()).isEqualTo(1);

        // Çalışanın sayfalarında bu işlemlerin bağlantısı da yoktur.
        mvc.perform(get("/stok/" + id).session(staff))
                .andExpect(content().string(not(containsString("/duzenle"))))
                .andExpect(content().string(not(containsString("/duzeltme"))));
        mvc.perform(get("/stok").session(staff)).andExpect(content().string(not(containsString("/stok/yeni"))));
        mvc.perform(get("/stok").session(owner)).andExpect(content().string(containsString("/stok/yeni")));
    }

    // --- Düzenleme ---

    @Test
    void edit_updatesFieldsAndRegeneratesTheTireName_butNeverTheKindOrQuantity() throws Exception {
        long id = createProduct(tireForm().param("openingQuantity", "10"));

        mvc.perform(get("/stok/" + id + "/duzenle").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"205/55 R16\"")))
                .andExpect(content().string(containsString("value=\"3.250,00\"")))
                // Tür ve açılış adedi düzenlemede yoktur.
                .andExpect(content().string(not(containsString("name=\"kind\""))))
                .andExpect(content().string(not(containsString("name=\"openingQuantity\""))));

        mvc.perform(post("/stok/" + id).session(owner).with(csrf())
                        .param("kind", "SERVICE")              // yok sayılır
                        .param("openingQuantity", "500")       // yok sayılır
                        .param("brand", "Lassa").param("pattern", "Snoways 5").param("size", "215/60 R17")
                        .param("loadIndex", "96").param("speedIndex", "V").param("season", "WINTER")
                        .param("salePrice", "3.900").param("vatRate", "20").param("minQuantity", "2")
                        .param("shelfCode", "B2").param("active", "true"))
                .andExpect(redirectedUrl("/stok/" + id))
                .andExpect(flash().attribute("notice", "Ürün güncellendi."));

        Product product = product(id);
        assertThat(product.getKind()).isEqualTo(ProductKind.TIRE);
        assertThat(product.getName()).isEqualTo("Lassa Snoways 5 215/60 R17 96V");
        assertThat(product.getSalePriceGross()).isEqualByComparingTo("3900");
        assertThat(product.getQuantity()).isEqualTo(10);
        assertThat(product.getShelfCode()).isEqualTo("B2");
        assertThat(inShop(() -> tires.find(id).orElseThrow()).getSize())
                .isEqualTo(new TireSize(215, 60, new BigDecimal("17")));
        // Arama yeni ebada göre çalışır.
        mvc.perform(get("/stok").param("q", "2156017").session(staff))
                .andExpect(content().string(containsString("Lassa Snoways 5 215/60 R17 96V")));
        mvc.perform(get("/stok").param("q", "2055516").session(staff))
                .andExpect(content().string(containsString("Ürün bulunamadı.")));
    }

    @Test
    void inactiveProduct_isHiddenFromTheList_exceptWhenTheOwnerAsks() throws Exception {
        long id = fixtures.createService(shop, "Eski hizmet", "100");

        // İşaret kaldırılınca tarayıcı yalnızca onay kutusunun gizli eşini ("_active") gönderir.
        mvc.perform(post("/stok/" + id).session(owner).with(csrf())
                        .param("name", "Eski hizmet").param("salePrice", "100").param("vatRate", "20")
                        .param("_active", "on"))
                .andExpect(status().is3xxRedirection());

        assertThat(product(id).isActive()).isFalse();
        mvc.perform(get("/stok").session(owner)).andExpect(content().string(not(containsString("Eski hizmet"))));
        mvc.perform(get("/stok").param("pasif", "1").session(owner))
                .andExpect(content().string(containsString("Eski hizmet")))
                .andExpect(content().string(containsString("class=\"badge\">pasif</span>")));
        // Çalışan pasif ürünleri isteyemez.
        mvc.perform(get("/stok").param("pasif", "1").session(staff))
                .andExpect(content().string(not(containsString("Eski hizmet"))));
    }

    // --- Diğer ---

    @Test
    void forms_carryTheCsrfToken_andUnknownProductIs404() throws Exception {
        long id = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);

        for (String page : new String[] { "/stok/yeni", "/stok/" + id + "/duzenle", "/stok/" + id + "/giris",
                "/stok/" + id + "/duzeltme" }) {
            String html = mvc.perform(get(page).session(owner)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            // Çıkış formunun yanında sayfanın kendi formu da jeton taşır.
            assertThat(html.split("name=\"_csrf\"", -1)).as(page).hasSize(3);
        }
        mvc.perform(get("/stok/999999999").session(owner)).andExpect(status().isNotFound());
        mvc.perform(get("/stok/999999999/giris").session(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/stok/999999999/duzeltme").session(owner).with(csrf())
                .param("countedQuantity", "1").param("reason", "x")).andExpect(status().isNotFound());
        mvc.perform(get("/stok/abc").session(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/stok").session(owner).param("kind", "OTHER").param("name", "Jetonsuz")
                .param("salePrice", "1")).andExpect(redirectedUrl("/giris?sure"));
    }

    @Test
    void homeAndMenu_linkToStock() throws Exception {
        mvc.perform(get("/").session(staff))
                .andExpect(content().string(containsString("href=\"/stok\"")))
                .andExpect(content().string(containsString("Ürün ara, stok gir")));
    }

    // --- Yardımcılar ---

    /**
     * Yeni ürün formu. MockMvc'de aynı adla ikinci {@code param} çağrısı değeri değiştirmez,
     * ekler; burada {@code param} önceki değerin yerini alır, böylece testler geçerli bir
     * formun tek alanını değiştirebilir.
     */
    private final class Form {

        private final Map<String, String> values = new LinkedHashMap<>();

        Form param(String name, String value) {
            values.put(name, value);
            return this;
        }

        MockHttpServletRequestBuilder request() {
            MockHttpServletRequestBuilder request = post("/stok").session(owner).with(csrf());
            values.forEach(request::param);
            return request;
        }

    }

    /** Geçerli bir lastik formu. */
    private Form tireForm() {
        return new Form().param("kind", "TIRE").param("brand", "Lassa").param("pattern", "Snoways 4")
                .param("size", "205/55 R16").param("loadIndex", "91").param("speedIndex", "H")
                .param("season", "WINTER").param("salePrice", "3.250").param("vatRate", "20");
    }

    /** Lastik olmayan, stok tutulan ürün formu; ad testte verilir. */
    private Form otherForm() {
        return new Form().param("kind", "OTHER").param("salePrice", "10").param("vatRate", "20");
    }

    private ResultActions submit(Form form) throws Exception {
        return mvc.perform(form.request());
    }

    private long createProduct(Form form) throws Exception {
        return createProduct(form.request());
    }

    private long createProduct(MockHttpServletRequestBuilder request) throws Exception {
        String location = mvc.perform(request)
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();
        assertThat(location).matches("/stok/\\d+");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    /** Sayfadaki formun gizli istek kimliği. */
    private String hiddenRequestId(MockHttpServletRequestBuilder page) throws Exception {
        String html = mvc.perform(page).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Matcher matcher = Pattern.compile("name=\"requestId\" value=\"([0-9a-f-]{36})\"").matcher(html);
        assertThat(matcher.find()).as("formda gizli istek kimliği olmalı").isTrue();
        return matcher.group(1);
    }

    private long productCount() {
        return inShop(productRepository::count);
    }

    private Product product(long id) {
        return inShop(() -> products.get(id));
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
