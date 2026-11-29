package app.shop.web;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;

import app.shop.payment.PaymentMethod;
import app.shop.sale.SalePayment;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tire.Season;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/** Ana ekrandaki genel bakış: sahip her şeyi, çalışan aylık rakamlar dışındakileri görür. */
class HomeOverviewTest extends IntegrationTest {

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
    void owner_seesTheMonth_theChart_andEverythingElse() throws Exception {
        long tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 20);
        long hasan = fixtures.createCustomer(shop, "Hasan Öztürk");
        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 4, "3250"));
        fixtures.createSale(shop, hasan, null, new SalePayment.Credit(BigDecimal.ZERO, null), line(tire, 1, "3250"));

        String home = page(owner);

        // Bu ay: 16.250 satış (2), tahsilat 13.000 (veresiye satışta para alınmadı).
        assertThat(section(home, "bu-ay")).contains("16.250,00 TL").contains("(2)").contains("13.000,00 TL")
                .contains("Brüt kâr")
                // Lastiğin alış fiyatı girilmemiş: iki satır kâra katılmadı.
                .contains("Alış fiyatı bilinmeyen 2 satış satırı hesaba katılmadı.");
        assertThat(section(home, "aylik-grafik")).contains("Son 12 ay satış").contains("16.250,00 TL")
                .contains("height: 100%").contains("data-chart-bar").contains("data-chart-readout")
                .containsPattern("data-label=\"[^\"]*16.250,00 TL\"");
        assertThat(section(home, "veresiye-ozeti")).contains("Hasan Öztürk").contains("3.250,00 TL")
                .contains("1 müşteri").contains("href=\"/veresiye\"");
        assertThat(section(home, "cok-satanlar")).contains("5 adet").contains("href=\"/stok/" + tire + "\"");
        assertThat(section(home, "azalan-stok")).contains("Azalan ürün yok.");
        assertThat(section(home, "otel-ozeti")).contains("0 takım").contains("Rafta emanet lastik yok.");
    }

    @Test
    void staff_doesNotGetTheMonthlyFigures_evenInTheModel() throws Exception {
        long tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 20);
        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH), line(tire, 3, "3250"));

        String home = mvc.perform(get("/").session(staff)).andExpect(status().isOk())
                .andExpect(model().attributeDoesNotExist("sales", "chart"))
                .andExpect(model().attributeExists("today", "debts", "lowStock", "topProducts", "storedTires"))
                .andReturn().getResponse().getContentAsString();

        assertThat(home).doesNotContain("id=\"bu-ay\"").doesNotContain("id=\"aylik-grafik\"")
                .doesNotContain("Brüt kâr")
                .doesNotContain("Son 12 ay").contains("id=\"cok-satanlar\"").contains("3 adet");
    }

    @Test
    void emptyShop_saysWhatIsMissing() throws Exception {
        String home = page(owner);

        assertThat(home).contains("Bu ay henüz satış yok.").contains("Son 12 ayda satış yok.")
                .contains("Veresiye borcu olan müşteri yok.").contains("Bu ay henüz ürün satılmadı.")
                .contains("Azalan ürün yok.").contains("Rafta emanet lastik yok.");
    }

    @Test
    void lowStock_listsAtMostFive_andLinksToTheFilter() throws Exception {
        for (int i = 1; i <= 6; i++) {
            long product = fixtures.createOtherProduct(shop, "Azalan ürün " + i, "10", 0);
            assertThat(product).isPositive();
        }

        String low = section(page(staff), "azalan-stok");

        assertThat(low.split("href=\"/stok/\\d+\"", -1)).hasSize(6);
        assertThat(low).contains("href=\"/stok?azalan=1\"").contains("Tümünü gör (6)");
    }

    @Test
    void storedTires_areCountedBySeason() throws Exception {
        long hasan = fixtures.createCustomer(shop, "Hasan Öztürk");
        long car = fixtures.createVehicle(shop, hasan, fixtures.nextPlate());
        fixtures.createStorage(shop, hasan, car, "A-1");
        fixtures.createStorage(shop, hasan, car, "A-2");

        assertThat(section(page(staff), "otel-ozeti")).contains("2 takım").contains("Yaz").contains("Kış")
                .contains("4 Mevsim");
    }

    @Test
    void otherShopsData_isNotShown() throws Exception {
        Shop other = fixtures.createShop();
        long secret = fixtures.createCustomer(other, "Gizli Müşteri");
        long otherTire = fixtures.createTire(other, "Gizli", "Desen", "195/65 R15", Season.SUMMER, "9999", 0);
        fixtures.createSale(other, secret, null, new SalePayment.Credit(BigDecimal.ZERO, null), line(otherTire, 2, "9999"));
        long secretCar = fixtures.createVehicle(other, secret, fixtures.nextPlate());
        fixtures.createStorage(other, secret, secretCar, "GIZLI-1");

        String home = page(owner);

        assertThat(home).doesNotContain("Gizli").doesNotContain("19.998").contains("Bu ay henüz satış yok.")
                .contains("0 takım");
    }

    private String page(MockHttpSession session) throws Exception {
        return mvc.perform(get("/").session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    /** Sayfadaki {@code <section id="...">} bölümü. */
    private static String section(String page, String id) {
        int start = page.indexOf("id=\"" + id + "\"");
        assertThat(start).as("bölüm: " + id).isNotNegative();
        return page.substring(start, page.indexOf("</section>", start));
    }

}
