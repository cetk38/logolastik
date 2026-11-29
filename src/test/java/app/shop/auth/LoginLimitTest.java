package app.shop.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Giriş denemesi sınırı (telefon başına 15 dakikada 5, IP başına 20 hata → 15 dakika kilit),
 * Parolamı değiştir sınırı ve süresi dolmuş form (CSRF). Her test kendi IP'sini kullanır ve
 * sayaçlar her testten sonra sıfırlanır; saat elle ilerletilir.
 */
class LoginLimitTest extends IntegrationTest {

    private static final String WRONG = "yanlis-parola";
    private static final String LOCKED_MESSAGE = "Çok fazla hatalı deneme. 15 dakika sonra yeniden deneyin.";

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    LoginAttempts attempts;

    MovableClock clock;
    Shop shop;

    @BeforeEach
    void freshCounters() {
        clock = new MovableClock(Instant.parse("2026-11-29T10:00:00Z"));
        attempts.useClock(clock);
        attempts.clear();
        shop = fixtures.createShop();
    }

    @AfterEach
    void restoreClock() {
        attempts.useClock(Clock.systemUTC());
        attempts.clear();
    }

    // --- Telefon başına ---

    /**
     * Sınır adres eşleşmesine değil kimlik doğrulamaya bağlıdır: adresi kodlanmış harfle yazmak
     * (Spring Security yine giriş sayar) kilidi atlatmaz.
     */
    @Test
    void encodedLoginAddress_cannotBypassTheLock() throws Exception {
        String ip = "198.51.100.200";
        failFiveTimes(shop.ownerPhone(), ip);

        mvc.perform(post("/g%69ris").with(csrf()).param("phone", shop.ownerPhone())
                        .param("password", Fixtures.PASSWORD)
                        .with(request -> {
                            request.setRemoteAddr(ip);
                            return request;
                        }))
                .andExpect(unauthenticated());
    }

    @Test
    void fourFailuresStillAllowLogin_theFifthLocks_evenTheRightPassword() throws Exception {
        String ip = "10.0.1.1";
        for (int i = 0; i < 4; i++) {
            login(shop.ownerPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }
        login(shop.staffPhone(), Fixtures.PASSWORD, ip).andExpect(authenticated());
        // Dört hatadan sonra doğru parolayla girilebilir (başka telefonun girişi sayacı sıfırlamaz).
        login(shop.ownerPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?kilit")).andExpect(unauthenticated());

        login(shop.ownerPhone(), Fixtures.PASSWORD, ip)
                .andExpect(redirectedUrl("/giris?kilit")).andExpect(unauthenticated());
        // Başka IP'den de kilitli: kilit telefona aittir.
        login(shop.ownerPhone(), Fixtures.PASSWORD, "10.0.1.2")
                .andExpect(redirectedUrl("/giris?kilit")).andExpect(unauthenticated());
        assertThat(mvc.perform(get("/giris?kilit")).andReturn().getResponse().getContentAsString()
                .replaceAll("<[^>]+>", "")).contains(LOCKED_MESSAGE).doesNotContain("Telefon ya da parola hatalı");
    }

    @Test
    void fourFailures_thenTheRightPassword_logsIn() throws Exception {
        String ip = "10.0.2.1";
        for (int i = 0; i < 4; i++) {
            login(shop.ownerPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }

        login(shop.ownerPhone(), Fixtures.PASSWORD, ip).andExpect(authenticated());
    }

    @Test
    void lockEndsAfterFifteenMinutes() throws Exception {
        String ip = "10.0.3.1";
        failFiveTimes(shop.ownerPhone(), ip);

        clock.advance(Duration.ofMinutes(15).minusSeconds(1));
        login(shop.ownerPhone(), Fixtures.PASSWORD, ip).andExpect(redirectedUrl("/giris?kilit"));

        clock.advance(Duration.ofSeconds(1));
        login(shop.ownerPhone(), Fixtures.PASSWORD, ip).andExpect(authenticated());
    }

    @Test
    void failuresOlderThanFifteenMinutes_doNotCount() throws Exception {
        String ip = "10.0.4.1";
        for (int i = 0; i < 4; i++) {
            login(shop.ownerPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }
        clock.advance(Duration.ofMinutes(16));
        for (int i = 0; i < 4; i++) {
            login(shop.ownerPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }

        login(shop.ownerPhone(), Fixtures.PASSWORD, ip).andExpect(authenticated());
    }

    @Test
    void differentSpellingsOfAPhone_countAsTheSamePhone() throws Exception {
        String ip = "10.0.5.1";
        String phone = shop.ownerPhone();
        String[] spellings = { phone, "0" + phone, "+90 " + phone, "0" + phone.substring(0, 3) + " "
                + phone.substring(3, 6) + " " + phone.substring(6, 8) + " " + phone.substring(8), "90" + phone };

        for (int i = 0; i < 4; i++) {
            login(spellings[i], WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }
        login(spellings[4], WRONG, ip).andExpect(redirectedUrl("/giris?kilit"));

        login(phone, Fixtures.PASSWORD, ip).andExpect(redirectedUrl("/giris?kilit"));
    }

    @Test
    void unknownPhone_isLockedToo_withTheSameMessage() throws Exception {
        String ip = "10.0.6.1";
        String unknown = fixtures.nextPhone();

        for (int i = 0; i < 4; i++) {
            login(unknown, WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }
        login(unknown, WRONG, ip).andExpect(redirectedUrl("/giris?kilit"));
        login(unknown, WRONG, ip).andExpect(redirectedUrl("/giris?kilit"));
    }

    @Test
    void successfulLogin_resetsThePhoneCounter() throws Exception {
        String ip = "10.0.7.1";
        for (int i = 0; i < 4; i++) {
            login(shop.ownerPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }
        login(shop.ownerPhone(), Fixtures.PASSWORD, ip).andExpect(authenticated());

        for (int i = 0; i < 4; i++) {
            login(shop.ownerPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }
        login(shop.ownerPhone(), Fixtures.PASSWORD, ip).andExpect(authenticated());
    }

    // --- IP başına ---

    @Test
    void twentyFailuresFromOneAddress_blockThatAddress_only() throws Exception {
        String ip = "10.0.8.1";
        for (int i = 0; i < 19; i++) {
            login(fixtures.nextPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }
        login(fixtures.nextPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?kilit"));

        // 21. istek: kayıtlı bir kullanıcı doğru parolayla bile bu adresten giremez.
        login(shop.ownerPhone(), Fixtures.PASSWORD, ip).andExpect(redirectedUrl("/giris?kilit"))
                .andExpect(unauthenticated());
        // Başka adres etkilenmez.
        login(shop.ownerPhone(), Fixtures.PASSWORD, "10.0.8.2").andExpect(authenticated());

        clock.advance(Duration.ofMinutes(15));
        login(shop.staffPhone(), Fixtures.PASSWORD, ip).andExpect(authenticated());
    }

    @Test
    void successfulLogin_doesNotResetTheAddressCounter() throws Exception {
        String ip = "10.0.9.1";
        for (int i = 0; i < 19; i++) {
            login(fixtures.nextPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?hata"));
        }
        login(shop.ownerPhone(), Fixtures.PASSWORD, ip).andExpect(authenticated());

        login(fixtures.nextPhone(), WRONG, ip).andExpect(redirectedUrl("/giris?kilit"));
    }

    // --- Parolamı değiştir ---

    @Test
    void passwordChange_isLimitedPerUser() throws Exception {
        MockHttpSession staff = logins.asStaff(shop);

        for (int i = 0; i < 4; i++) {
            assertThat(changePassword(staff, WRONG)).contains("Şu anki parola hatalı; yeniden yazın");
        }
        assertThat(changePassword(staff, WRONG)).contains(LOCKED_MESSAGE);
        // Kilitliyken doğru parola da denenmez; parola değişmez.
        assertThat(changePassword(staff, Fixtures.PASSWORD)).contains(LOCKED_MESSAGE);
        login(shop.staffPhone(), Fixtures.PASSWORD, "10.0.10.1").andExpect(authenticated());

        clock.advance(Duration.ofMinutes(15));
        mvc.perform(post("/parola").session(staff).with(csrf()).param("currentPassword", Fixtures.PASSWORD)
                        .param("newPassword", "yeni-parola-1").param("newPasswordAgain", "yeni-parola-1"))
                .andExpect(status().is3xxRedirection());
        login(shop.staffPhone(), "yeni-parola-1", "10.0.10.1").andExpect(authenticated());
    }

    @Test
    void passwordChangeLock_isPerUser() throws Exception {
        MockHttpSession staff = logins.asStaff(shop);
        MockHttpSession owner = logins.asOwner(shop);
        for (int i = 0; i < 5; i++) {
            changePassword(staff, WRONG);
        }

        assertThat(changePassword(owner, WRONG)).contains("Şu anki parola hatalı; yeniden yazın");
    }

    // --- Süresi dolmuş form (CSRF) ---

    @Test
    void postWithoutAValidFormKey_goesToTheLoginPage_withAnExplanation() throws Exception {
        mvc.perform(post("/musteriler").param("fullName", "Yeni Müşteri")).andExpect(redirectedUrl("/giris?sure"));
        mvc.perform(post("/cikis").with(csrf().useInvalidToken())).andExpect(redirectedUrl("/giris?sure"));
        mvc.perform(post("/giris").param("phone", shop.ownerPhone()).param("password", Fixtures.PASSWORD))
                .andExpect(redirectedUrl("/giris?sure")).andExpect(unauthenticated());

        assertThat(mvc.perform(get("/giris?sure")).andReturn().getResponse().getContentAsString())
                .contains("Oturumunuzun süresi doldu. Yeniden giriş yapın; son işleminiz kaydedilmedi.");
    }

    @Test
    void htmxPostWithoutAValidFormKey_reloadsThePage() throws Exception {
        mvc.perform(post("/satis/yeni/guncelle").param("op", "recalc").header("HX-Request", "true")
                        .header("HX-Current-URL", "http://localhost/satis/yeni"))
                .andExpect(status().isForbidden())
                .andExpect(header().string("HX-Redirect", "/satis/yeni"));
    }

    @Test
    void loggedInUser_withABrokenFormKey_isToldOnTheHomeScreen() throws Exception {
        MockHttpSession owner = logins.asOwner(shop);

        mvc.perform(post("/musteriler").session(owner).with(csrf().useInvalidToken()).param("fullName", "X"))
                .andExpect(redirectedUrl("/giris?sure"));
        mvc.perform(get("/giris?sure").session(owner))
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attribute("warning",
                        "Sayfanın süresi dolmuştu; son işleminiz kaydedilmedi. Sayfayı yenileyip yeniden deneyin."));
        // Oturum açık kalır.
        mvc.perform(get("/musteriler").session(owner)).andExpect(status().isOk());

        MockHttpSession admin = logins.logIn(ADMIN_PHONE, ADMIN_PASSWORD);
        mvc.perform(get("/giris?sure").session(admin)).andExpect(redirectedUrl("/yonetim"));
    }

    @Test
    void roleDenial_isStillAForbiddenPage() throws Exception {
        MockHttpSession staff = logins.asStaff(shop);

        mvc.perform(get("/calisanlar").session(staff)).andExpect(status().isForbidden());
        mvc.perform(post("/calisanlar").session(staff).with(csrf()).param("fullName", "X"))
                .andExpect(status().isForbidden());
    }

    // --- Yardımcılar ---

    private ResultActions login(String phone, String password, String ip) throws Exception {
        return mvc.perform(post("/giris").param("phone", phone).param("password", password).with(csrf())
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                }));
    }

    private void failFiveTimes(String phone, String ip) throws Exception {
        for (int i = 0; i < 5; i++) {
            login(phone, WRONG, ip);
        }
        login(phone, Fixtures.PASSWORD, ip).andExpect(redirectedUrl("/giris?kilit"));
    }

    private String changePassword(MockHttpSession session, String current) throws Exception {
        return mvc.perform(post("/parola").session(session).with(csrf()).param("currentPassword", current)
                        .param("newPassword", "yeni-parola-1").param("newPasswordAgain", "yeni-parola-1"))
                .andReturn().getResponse().getContentAsString();
    }

    /** Elle ilerletilen saat. */
    private static final class MovableClock extends Clock {

        private volatile Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

    }

}
