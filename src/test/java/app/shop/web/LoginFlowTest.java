package app.shop.web;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

class LoginFlowTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Test
    void usersOfTwoShops_logInAndEachSeesOnlyTheirOwnShop() throws Exception {
        Shop a = fixtures.createShop();
        Shop b = fixtures.createShop();

        MockHttpSession ownerOfA = logIn(a.ownerPhone(), Fixtures.PASSWORD);
        MockHttpSession staffOfB = logIn(b.staffPhone(), Fixtures.PASSWORD);

        mvc.perform(get("/").session(ownerOfA))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(a.name())))
                .andExpect(content().string(containsString("Dükkân sahibi")))
                .andExpect(content().string(not(containsString(b.name()))));
        mvc.perform(get("/").session(staffOfB))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(b.name())))
                .andExpect(content().string(containsString("Çalışan")))
                .andExpect(content().string(not(containsString(a.name()))));
    }

    @ParameterizedTest
    @ValueSource(strings = { "0%s", "90%s", "+90%s", "0090%s", " 0 (%s) " })
    void phoneIsAcceptedInCommonSpellings(String format) throws Exception {
        Shop shop = fixtures.createShop();
        String phone = shop.ownerPhone();
        String spaced = phone.substring(0, 3) + " " + phone.substring(3, 6) + " " + phone.substring(6, 8) + "-"
                + phone.substring(8);

        attemptLogin(format.formatted(spaced), Fixtures.PASSWORD)
                .andExpect(authenticated().withUsername(phone));
    }

    @Test
    void wrongPassword_unknownPhone_andInactiveUser_allGetTheSameAnswer() throws Exception {
        Shop shop = fixtures.createShop();
        fixtures.deactivateUser(shop.staffId());

        // Hangi alanın yanlış olduğu, hesabın var ya da pasif olduğu belli edilmez.
        attemptLogin(shop.ownerPhone(), "yanlis-parola")
                .andExpect(unauthenticated()).andExpect(redirectedUrl("/giris?hata"));
        attemptLogin(fixtures.nextPhone(), Fixtures.PASSWORD)
                .andExpect(unauthenticated()).andExpect(redirectedUrl("/giris?hata"));
        attemptLogin("telefon degil", Fixtures.PASSWORD)
                .andExpect(unauthenticated()).andExpect(redirectedUrl("/giris?hata"));
        attemptLogin(shop.staffPhone(), Fixtures.PASSWORD)
                .andExpect(unauthenticated()).andExpect(redirectedUrl("/giris?hata"));
    }

    @Test
    void loginPage_showsFormAndGenericErrorMessage() throws Exception {
        mvc.perform(get("/giris"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(PRODUCT_NAME)))
                .andExpect(content().string(containsString("name=\"phone\"")))
                .andExpect(content().string(containsString("name=\"password\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(not(containsString("hatalı"))));

        mvc.perform(get("/giris?hata"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Telefon ya da parola hatalı")));
    }

    @Test
    void anonymousVisitor_isSentToLogin() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/giris"));
        mvc.perform(get("/yonetim")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/giris"));
    }

    @Test
    void anonymousHtmxRequest_isSentBackToItsPage_insteadOfGettingTheLoginPageAsAFragment() throws Exception {
        // Sayfası bilinmiyorsa giriş sayfasına
        mvc.perform(get("/musteriler").param("q", "a").header("HX-Request", "true"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("HX-Redirect", "/giris"))
                .andExpect(content().string(""));
        // Sayfası biliniyorsa o sayfaya (sayfa da girişe yönlendirir, girişten sonra oraya dönülür)
        mvc.perform(get("/musteriler/denetim/telefon").param("phone", "0532").header("HX-Request", "true")
                        .header("HX-Current-URL", "http://localhost/musteriler/yeni"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("HX-Redirect", "/musteriler/yeni"));
        // Başka bir siteye yönlendirme yapılamaz
        mvc.perform(get("/musteriler").header("HX-Request", "true")
                        .header("HX-Current-URL", "http://kotu.example//kotu.example/sayfa"))
                .andExpect(header().string("HX-Redirect", "/giris"));
    }

    @Test
    void afterLogin_userReturnsToThePageTheyAskedFor() throws Exception {
        Shop shop = fixtures.createShop();
        MockHttpSession session = new MockHttpSession();

        mvc.perform(get("/musteriler?q=ahmet").session(session)).andExpect(redirectedUrl("/giris"));

        // Saklanan adres tam adres olarak döner.
        logInWith(session, shop).andExpect(redirectedUrl("http://localhost/musteriler?q=ahmet"));
    }

    @Test
    void afterLogin_userIsNotSentToAFragmentOrAFormSubmission() throws Exception {
        Shop shop = fixtures.createShop();

        // Oturum bitmişken gelen htmx parçası isteği saklanmaz.
        MockHttpSession afterHtmx = new MockHttpSession();
        mvc.perform(get("/musteriler/denetim/telefon").param("phone", "0532").header("HX-Request", "true")
                .session(afterHtmx)).andExpect(status().isUnauthorized());
        logInWith(afterHtmx, shop).andExpect(redirectedUrl("/"));

        // Form gönderimi de saklanmaz.
        MockHttpSession afterPost = new MockHttpSession();
        mvc.perform(post("/musteriler").param("fullName", "Hasan").with(csrf()).session(afterPost))
                .andExpect(redirectedUrl("/giris"));
        logInWith(afterPost, shop).andExpect(redirectedUrl("/"));
    }

    @Test
    void faviconRequest_doesNotBecomeThePageToReturnTo() throws Exception {
        Shop shop = fixtures.createShop();
        MockHttpSession session = new MockHttpSession();

        // Tarayıcı bunu kendiliğinden ister; girişe yönlenmez, 404 döner.
        mvc.perform(get("/favicon.ico").session(session)).andExpect(status().isNotFound());

        logInWith(session, shop).andExpect(redirectedUrl("/"));
    }

    @Test
    void loggedInUser_openingLoginPage_isSentHome() throws Exception {
        MockHttpSession session = logIn(fixtures.createShop().ownerPhone(), Fixtures.PASSWORD);

        mvc.perform(get("/giris").session(session)).andExpect(redirectedUrl("/"));
    }

    @Test
    void logout_needsPostWithCsrf_andEndsTheSession() throws Exception {
        MockHttpSession session = logIn(fixtures.createShop().ownerPhone(), Fixtures.PASSWORD);

        // Form anahtarı (CSRF) olmadan çıkış yapılmaz: süresi dolmuş form gibi karşılanır.
        mvc.perform(post("/cikis").session(session)).andExpect(redirectedUrl("/giris?sure"));
        mvc.perform(get("/").session(session)).andExpect(status().isOk());

        mvc.perform(post("/cikis").session(session).with(csrf())).andExpect(redirectedUrl("/giris?cikis"));
        mvc.perform(get("/").session(session)).andExpect(redirectedUrl("/giris"));
    }

    @Test
    void loginWithoutCsrfToken_isRejected() throws Exception {
        Shop shop = fixtures.createShop();

        // Reddedilir ama 403 hata sayfası yerine giriş sayfası açıklamayla açılır.
        mvc.perform(post("/giris").param("phone", shop.ownerPhone()).param("password", Fixtures.PASSWORD))
                .andExpect(redirectedUrl("/giris?sure"))
                .andExpect(org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers
                        .unauthenticated());
    }

    @Test
    void platformAdmin_landsOnPlatformPage_andCannotOpenShopScreens() throws Exception {
        MockHttpSession admin = logIn(ADMIN_PHONE, ADMIN_PASSWORD);

        mvc.perform(get("/").session(admin)).andExpect(redirectedUrl("/yonetim"));
        mvc.perform(get("/yonetim").session(admin))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Platform yönetimi")))
                .andExpect(content().string(containsString(ADMIN_NAME)));
        // Dükkân ekranı adresi (henüz yok): yönetici için 404 değil 403, yani yetki önce denetlenir.
        mvc.perform(get("/musteriler").session(admin)).andExpect(status().isForbidden());
    }

    @Test
    void shopUsers_cannotOpenPlatformPage() throws Exception {
        Shop shop = fixtures.createShop();

        mvc.perform(get("/yonetim").session(logIn(shop.ownerPhone(), Fixtures.PASSWORD)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/yonetim").session(logIn(shop.staffPhone(), Fixtures.PASSWORD)))
                .andExpect(status().isForbidden());
    }

    @Test
    void shopUser_openingUnknownPage_gets404() throws Exception {
        MockHttpSession session = logIn(fixtures.createShop().ownerPhone(), Fixtures.PASSWORD);

        mvc.perform(get("/boyle-bir-sayfa-yok").session(session)).andExpect(status().isNotFound());
    }

    private ResultActions logInWith(MockHttpSession session, Shop shop) throws Exception {
        return mvc.perform(post("/giris").session(session).with(csrf())
                .param("phone", shop.ownerPhone()).param("password", Fixtures.PASSWORD));
    }

    private MockHttpSession logIn(String phone, String password) throws Exception {
        return (MockHttpSession) attemptLogin(phone, password)
                .andExpect(authenticated())
                .andExpect(redirectedUrl("/"))
                .andReturn().getRequest().getSession(false);
    }

    private ResultActions attemptLogin(String phone, String password) throws Exception {
        return mvc.perform(formLogin("/giris").userParameter("phone").user(phone).password(password));
    }

}
