package app.shop.web.reports;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.LocalDate;

import app.shop.payment.PaymentMethod;
import app.shop.report.DailyReportService;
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

/** Gün sonu ekranı (yalnızca sahip) ve ana ekrandaki bugünün özeti (sahip ve çalışan). */
class DayEndFlowTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    Shop shop;
    MockHttpSession owner;
    MockHttpSession staff;
    long service;
    long hasan;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        staff = logins.asStaff(shop);
        service = fixtures.createService(shop, "Balans ayarı", "150");
        hasan = fixtures.createCustomer(shop, "Hasan Öztürk");
    }

    @Test
    void dayEnd_showsTodaysTill_sales_payments_credit_andCancellations() throws Exception {
        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH), line(service, 4, "150"));
        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CARD), line(service, 1, "150"));
        fixtures.createSale(shop, hasan, null, new SalePayment.Credit(new BigDecimal("100"), PaymentMethod.TRANSFER),
                line(service, 2, "150"));
        fixtures.collect(shop, hasan, "50", PaymentMethod.CASH);

        String page = page("/rapor/gun-sonu", owner);

        // Kasa: nakit 600 + 50, kart 150, havale 100; toplam 900. Satış 3 adet, 1.050; veresiye 200.
        assertThat(page).contains("Gün sonu").contains("Bugün").contains("Kasa")
                .contains("650,00 TL").contains("150,00 TL").contains("100,00 TL").contains("900,00 TL")
                .containsPattern(">3</span> satış").contains("1.050,00 TL").contains("Açılan veresiye")
                .contains("200,00 TL").contains("Borç tahsilatı").contains("50,00 TL")
                .contains("Bu gün iptal yok.").contains("data-print")
                .contains("href=\"/satislar?gun=" + LocalDate.now(DailyReportService.ISTANBUL) + "\"");
        // Bugünden ileri gidilmez.
        assertThat(page).doesNotContain("Sonraki ›</a>");
    }

    @Test
    void dayEnd_isForTheOwnerOnly() throws Exception {
        mvc.perform(get("/rapor/gun-sonu").session(staff)).andExpect(status().isForbidden());
        mvc.perform(get("/rapor/gun-sonu")).andExpect(redirectedUrl("/giris"));

        assertThat(page("/", owner)).contains("href=\"/rapor/gun-sonu\"");
        assertThat(page("/", staff)).doesNotContain("href=\"/rapor/gun-sonu\"");
    }

    @Test
    void dayNavigation_andInvalidDays() throws Exception {
        LocalDate today = LocalDate.now(DailyReportService.ISTANBUL);

        String yesterday = page("/rapor/gun-sonu?gun=" + today.minusDays(1), owner);
        assertThat(yesterday).contains("Bu gün için kayıtlı satış, tahsilat ya da iptal yok.")
                .contains("href=\"/rapor/gun-sonu?gun=" + today + "\"")
                .contains("href=\"/rapor/gun-sonu?gun=" + today.minusDays(2) + "\"")
                .doesNotContain(">Bugün<");

        for (String day : new String[] { "bozuk", today.plusDays(2).toString(), "1999-12-31", "-5000-01-01" }) {
            assertThat(page("/rapor/gun-sonu?gun=" + day, owner)).as(day).contains("Bugün");
        }
    }

    @Test
    void homeSummary_isShownToOwnerAndStaff() throws Exception {
        fixtures.createSale(shop, null, null, new SalePayment.Paid(PaymentMethod.CASH), line(service, 2, "150"));
        fixtures.createSale(shop, hasan, null, new SalePayment.Credit(BigDecimal.ZERO, null), line(service, 1, "150"));

        for (MockHttpSession session : new MockHttpSession[] { owner, staff }) {
            String home = page("/", session);
            assertThat(home).contains("Bugün").contains("450,00 TL").contains("(2)")
                    .containsPattern("Nakit</dt>\\s*<dd[^>]*>300,00 TL")
                    .containsPattern("Veresiye</dt>\\s*<dd[^>]*>150,00 TL");
        }
    }

    @Test
    void otherShopsDay_isNotShown() throws Exception {
        Shop other = fixtures.createShop();
        long otherService = fixtures.createService(other, "Gizli hizmet", "9999");
        fixtures.createSale(other, null, null, new SalePayment.Paid(PaymentMethod.CASH), line(otherService, 1, "9999"));

        assertThat(page("/rapor/gun-sonu", owner)).contains("Bu gün için kayıtlı satış, tahsilat ya da iptal yok.")
                .doesNotContain("9.999,00");
        assertThat(page("/", staff)).doesNotContain("9.999,00");
    }

    private String page(String url, MockHttpSession session) throws Exception {
        return mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

}
