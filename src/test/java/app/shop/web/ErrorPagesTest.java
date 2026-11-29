package app.shop.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;

import jakarta.servlet.RequestDispatcher;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Hata sayfaları Türkçe ve yol gösterir; iç ayrıntı (ileti, sınıf adı, yığın) göstermez.
 * MockMvc sunucunun hata yönlendirmesini yapmadığı için hata sayfası /error'a durum bilgisiyle
 * istek atılarak sınanır (Spring Boot'un yaptığı gibi).
 */
class ErrorPagesTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Test
    void errorPages_sayWhatToDo_andNeverShowInternals() throws Exception {
        MockHttpSession session = logins.asStaff(fixtures.createShop());
        String[][] cases = {
                { "400", "İstek anlaşılamadı.", "Sayfayı yenileyip yeniden deneyin" },
                { "403", "Bu sayfayı açma yetkiniz yok.", "Farklı bir hesapla giriş yapmanız gerekebilir" },
                { "404", "Aradığınız sayfa bulunamadı.", "Adresi kontrol edin" },
                { "405", "Bu işlem bu adreste yapılamaz.", "menüden yeniden başlatın" },
                { "429", "Çok fazla deneme yapıldı.", "Biraz bekleyip" },
                { "500", "Bir sorun oluştu.", "bize bildirin" } };

        for (String[] errorCase : cases) {
            String page = mvc.perform(get("/error").session(session).accept(MediaType.TEXT_HTML)
                            .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, Integer.parseInt(errorCase[0]))
                            .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/musteriler/1")
                            .requestAttr(RequestDispatcher.ERROR_EXCEPTION,
                                    new IllegalStateException("gizli iç ayrıntı")))
                    .andReturn().getResponse().getContentAsString();
            assertThat(page).as(errorCase[0]).contains(errorCase[1]).contains(errorCase[2])
                    .contains("Ana ekrana dön").doesNotContain("gizli iç ayrıntı")
                    .doesNotContain("IllegalStateException").doesNotContain("at app.shop");
        }
    }

    @Test
    void errorPage_withoutLogin_hasNoMenu() throws Exception {
        String page = mvc.perform(get("/error").accept(MediaType.TEXT_HTML)
                        .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404))
                .andReturn().getResponse().getContentAsString();

        assertThat(page).contains("Aradığınız sayfa bulunamadı.").doesNotContain("Çıkış").doesNotContain("Müşteriler");
    }

    @Test
    void unsupportedMethod_is405_andUnknownPage_is404() throws Exception {
        Shop shop = fixtures.createShop();
        MockHttpSession session = logins.asStaff(shop);

        mvc.perform(put("/musteriler").session(session).with(csrf())).andExpect(status().isMethodNotAllowed());
        mvc.perform(get("/olmayan-sayfa").session(session)).andExpect(status().isNotFound());
    }

    @Test
    void everyPage_carriesTheHtmxErrorNotice() throws Exception {
        MockHttpSession session = logins.asStaff(fixtures.createShop());

        assertThat(mvc.perform(get("/").session(session)).andReturn().getResponse().getContentAsString())
                .contains("id=\"istek-hatasi\"").contains("Bir sorun oluştu; işlem tamamlanmadı.");
    }

}
