package app.shop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.shop.payment.PaymentMethod;
import app.shop.sale.SalePayment;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Menü: geniş ekranda soldaki sabit menü ve telefondaki açılır menü aynı bağlantıları taşır;
 * rolün görmemesi gereken bağlantı hiç basılmaz; bulunulan bölüm işaretlenir.
 */
class MenuTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    Shop shop;
    MockHttpSession owner;
    MockHttpSession staff;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        staff = logins.asStaff(shop);
    }

    @Test
    void owner_seesEveryShopPage_inBothMenus() throws Exception {
        String home = page("/", owner);

        assertThat(home).contains("id=\"yan-menu\"");
        for (String href : new String[] { "/", "/satislar", "/musteriler", "/veresiye", "/stok", "/lastik-oteli",
                "/rapor/gun-sonu", "/calisanlar", "/parola" }) {
            assertThat(count(home, "<a href=\"" + href + "\" class=\"nav-link\"")).as(href).isEqualTo(2);
        }
        assertThat(home).doesNotContain("href=\"/yonetim");
        // Çıkış: sayfada tek form (tek CSRF alanı), iki menüde birer düğme.
        assertThat(count(home, "action=\"/cikis\"")).isEqualTo(1);
        assertThat(count(home, "form=\"cikis-formu\"")).isEqualTo(2);
    }

    @Test
    void staff_doesNotSeeOwnerPages() throws Exception {
        String home = page("/", staff);

        assertThat(count(home, "<a href=\"/veresiye\" class=\"nav-link\"")).isEqualTo(2);
        assertThat(count(home, "<a href=\"/lastik-oteli\" class=\"nav-link\"")).isEqualTo(2);
        assertThat(home).doesNotContain("href=\"/rapor/gun-sonu\"").doesNotContain("href=\"/calisanlar\"")
                .contains("Çalışan");
    }

    @Test
    void platformAdmin_seesOnlyAdminPages() throws Exception {
        MockHttpSession admin = logins.logIn(ADMIN_PHONE, ADMIN_PASSWORD);
        String page = page("/yonetim", admin);

        assertThat(count(page, "<a href=\"/yonetim\" class=\"nav-link\" aria-current=\"page\">Dükkânlar</a>"))
                .isEqualTo(2);
        assertThat(count(page, "<a href=\"/yonetim/dukkanlar/yeni\" class=\"nav-link\"")).isEqualTo(2);
        assertThat(page).doesNotContain("href=\"/satis/yeni\"").doesNotContain("href=\"/stok\"")
                .doesNotContain("href=\"/musteriler\"");
    }

    @Test
    void currentSection_isMarked_andOnlyThatOne() throws Exception {
        long service = fixtures.createService(shop, "Balans ayarı", "150");

        String stock = page("/stok/" + service, owner);
        assertThat(count(stock, "<a href=\"/stok\" class=\"nav-link\" aria-current=\"page\">Stok</a>")).isEqualTo(2);
        assertThat(count(stock, "aria-current=\"page\"")).isEqualTo(2);

        String password = page("/parola", staff);
        assertThat(count(password, "<a href=\"/parola\" class=\"nav-link\" aria-current=\"page\">")).isEqualTo(2);
    }

    @Test
    void newSale_isTheMainActionInTheSideMenu_markedAsAWriteLink() throws Exception {
        String home = page("/", staff);

        assertThat(home).containsPattern("<aside[^>]*id=\"yan-menu\"[\\s\\S]*data-write href=\"/satis/yeni\" class=\"btn-primary\"");
    }

    /** Klasik masaüstü görünümü: pencere başlığı sayfanın adı, durum çubuğunda dükkân ve kullanıcı. */
    @Test
    void desktopShell_showsWindowTitle_statusBar_andGroupedMenu() throws Exception {
        String home = page("/", owner);

        assertThat(home).contains("class=\"shell lg:pl-64 print:pl-0\"")
                .containsPattern("class=\"window-title[^\"]*\"[^>]*>Ana ekran<")
                .containsPattern("<footer class=\"status-bar\"[\\s\\S]*" + java.util.regex.Pattern.quote(shop.name()))
                .contains("data-menu-search")
                .contains(">Satış</p>").contains(">Cari</p>").contains(">Stok ve emanet</p>").contains(">Yönetim</p>");
        // Çalışanın menüsünde Yönetim grubu yok.
        assertThat(page("/", staff)).doesNotContain(">Yönetim</p>").contains(">Satış</p>");

        String sales = page("/satislar", staff);
        assertThat(sales).contains("list-toolbar").contains("data-print");
    }

    @Test
    void loginPage_hasNoMenu() throws Exception {
        String login = mvc.perform(get("/giris")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();

        assertThat(login).doesNotContain("id=\"yan-menu\"").doesNotContain("nav-link").doesNotContain("lg:pl-64")
                .doesNotContain("window-title").doesNotContain("status-bar");
    }

    @Test
    void listPages_drawATable_forWideScreens_alongsideThePhoneCards() throws Exception {
        long service = fixtures.createService(shop, "Balans ayarı", "150");
        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH), Fixtures.line(service, 1, "150"));

        assertThat(page("/satislar", owner)).contains("class=\"data-table").contains("class=\"row-link\"")
                .contains("page-wide");
        assertThat(page("/stok", owner)).contains("class=\"data-table").contains("Balans ayarı")
                .contains("class=\"page-action\"");
        // htmx ile gelen arama sonucu da tabloyu taşır.
        String fragment = mvc.perform(get("/stok").param("q", "balans").header("HX-Request", "true").session(staff))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(fragment).contains("class=\"data-table").contains("Balans ayarı").doesNotContain("<html");
        // Çalışan yeni ürün açamaz: başlıkta da düğme yok.
        assertThat(page("/stok", staff)).doesNotContain("href=\"/stok/yeni\"");
    }

    @Test
    void customerDebtAndTireHotelLists_drawATable_includingHtmxResults() throws Exception {
        long service = fixtures.createService(shop, "Balans ayarı", "150");
        long hasan = fixtures.createCustomer(shop, "Hasan Öztürk", "05321112233");
        long car = fixtures.createVehicle(shop, hasan, fixtures.nextPlate());
        fixtures.createSale(shop, hasan, null, new SalePayment.Credit(BigDecimal.ZERO, null),
                Fixtures.line(service, 2, "150"));
        fixtures.createStorage(shop, hasan, car, "Z-9");

        assertThat(page("/musteriler", owner)).containsPattern("<table[^>]*data-table[\\s\\S]*row-link[^>]*>Hasan Öztürk<");
        assertThat(page("/veresiye", staff)).containsPattern("<table[^>]*data-table[\\s\\S]*row-link[^>]*>Hasan Öztürk<")
                .contains("300,00 TL");
        assertThat(page("/lastik-oteli", staff)).containsPattern("<table[^>]*data-table[\\s\\S]*row-link[^>]*>Z-9<")
                .contains("class=\"page-action\"");

        for (String url : new String[] { "/musteriler?q=hasan", "/lastik-oteli?q=hasan" }) {
            String fragment = mvc.perform(get(url).header("HX-Request", "true").session(owner))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(fragment).as(url).contains("class=\"data-table").contains("Hasan Öztürk").doesNotContain("<html");
        }
    }

    @Test
    void otherShopsRows_areNotInTheTables() throws Exception {
        Shop other = fixtures.createShop();
        long otherService = fixtures.createService(other, "Gizli hizmet", "9999");
        long secret = fixtures.createCustomer(other, "Gizli Müşteri");
        long secretCar = fixtures.createVehicle(other, secret, fixtures.nextPlate());
        fixtures.createSale(other, secret, null, new SalePayment.Credit(BigDecimal.ZERO, null),
                Fixtures.line(otherService, 1, "9999"));
        fixtures.createStorage(other, secret, secretCar, "GIZLI-1");

        assertThat(page("/stok", owner)).doesNotContain("Gizli hizmet");
        assertThat(page("/satislar", owner)).doesNotContain("9.999,00");
        assertThat(page("/musteriler", owner)).doesNotContain("Gizli Müşteri");
        assertThat(page("/veresiye", owner)).doesNotContain("Gizli Müşteri");
        assertThat(page("/lastik-oteli", owner)).doesNotContain("GIZLI-1");
    }

    private String page(String url, MockHttpSession session) throws Exception {
        return mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private static int count(String text, String part) {
        Matcher matcher = Pattern.compile(Pattern.quote(part)).matcher(text);
        int n = 0;
        while (matcher.find()) {
            n++;
        }
        return n;
    }

}
