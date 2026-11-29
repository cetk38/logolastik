package app.shop.web.staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import app.shop.auth.Role;
import app.shop.auth.TemporaryPasswords;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.user.AppUser;
import app.shop.user.UserService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/** Çalışanlar ve Parolamı değiştir. */
class StaffFlowTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    UserService users;

    Shop shop;
    MockHttpSession owner;
    MockHttpSession staff;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        staff = logins.asStaff(shop);
    }

    // --- Çalışan ekleme ---

    @Test
    void ownerAddsStaff_seesTheTemporaryPasswordOnce_andTheStaffCanLogIn() throws Exception {
        String phone = fixtures.nextPhone();

        UserService.Issued issued = (UserService.Issued) mvc.perform(post("/calisanlar").session(owner).with(csrf())
                        .param("fullName", "Yeni Usta").param("phone", "0" + phone))
                .andExpect(redirectedUrl("/calisanlar"))
                .andExpect(flash().attribute("notice", "Çalışan eklendi."))
                .andReturn().getFlashMap().get("issued");

        assertThat(issued.fullName()).isEqualTo("Yeni Usta");
        assertThat(issued.phone()).isEqualTo(phone);
        assertThat(issued.temporaryPassword()).matches("[a-z2-9]{" + TemporaryPasswords.LENGTH + "}")
                .doesNotContainPattern("[01ilo]");
        AppUser created = inShop(() -> users.get(issued.userId()));
        assertThat(created.getRole()).isEqualTo(Role.STAFF);
        assertThat(created.getTenantId()).isEqualTo(shop.tenantId());
        assertThat(created.getPasswordHash()).doesNotContain(issued.temporaryPassword()).startsWith("$2");

        // Parola sayfada bir kez gösterilir; sonraki açılışta yoktur.
        String shown = page("/calisanlar", owner);
        assertThat(shown).contains(issued.temporaryPassword()).contains("bir daha gösterilmez");
        assertThat(page("/calisanlar", owner)).doesNotContain(issued.temporaryPassword()).contains("Yeni Usta")
                .contains("Henüz giriş yapmadı");

        logins.logIn(phone, issued.temporaryPassword());
        assertThat(page("/calisanlar", owner)).contains("Son giriş");
    }

    @Test
    void addStaff_validatesNameAndPhone_andRefusesAPhoneUsedAnywhere() throws Exception {
        assertThat(refused(post("/calisanlar").param("fullName", "").param("phone", "")))
                .contains("Ad soyad boş olamaz").contains("Cep telefonu boş olamaz");
        assertThat(refused(post("/calisanlar").param("fullName", "Usta").param("phone", "0212 555 66 77")))
                .contains("Cep telefonunu 05xx xxx xx xx biçiminde yazın");

        // Başka dükkânın sahibinin telefonu: hangi dükkânda olduğu söylenmez.
        Shop other = fixtures.createShop();
        String page = refused(post("/calisanlar").param("fullName", "Usta").param("phone", "0" + other.ownerPhone()));
        assertThat(page).contains("Bu telefon numarası başka bir hesapta kullanılıyor; başka bir numara girin")
                .doesNotContain(other.name());
        assertThat(inShop(() -> users.listForShop(shop.tenantId()))).hasSize(2);
    }

    // --- Pasife alma, etkinleştirme, sıfırlama ---

    @Test
    void deactivatedStaff_cannotLogIn_andTheirOpenSessionEnds() throws Exception {
        MockHttpSession second = logins.asStaff(shop);
        mvc.perform(post("/calisanlar/" + shop.staffId() + "/pasif").session(owner).with(csrf()))
                .andExpect(redirectedUrl("/calisanlar"));

        // Açık oturumlar bir sonraki istekte kapanır (htmx isteğinde tarayıcı giriş sayfasına gönderilir).
        mvc.perform(get("/stok").session(second).header("HX-Request", "true"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("HX-Redirect", "/giris?kapandi"));
        mvc.perform(get("/musteriler").session(staff)).andExpect(redirectedUrl("/giris?kapandi"));
        assertThat(mvc.perform(get("/giris?kapandi")).andReturn().getResponse().getContentAsString())
                .contains("Oturumunuz kapatıldı.");
        mvc.perform(get("/musteriler").session(staff)).andExpect(redirectedUrl("/giris"));
        // Yeni giriş de olmaz.
        mvc.perform(formLogin("/giris").userParameter("phone").user(shop.staffPhone()).password(Fixtures.PASSWORD))
                .andExpect(unauthenticated());
        assertThat(page("/calisanlar", owner)).contains("Pasif").contains("Etkinleştir");

        mvc.perform(post("/calisanlar/" + shop.staffId() + "/etkin").session(owner).with(csrf()))
                .andExpect(redirectedUrl("/calisanlar"));
        mvc.perform(formLogin("/giris").userParameter("phone").user(shop.staffPhone()).password(Fixtures.PASSWORD))
                .andExpect(authenticated());
    }

    @Test
    void resetPassword_replacesTheOldOne() throws Exception {
        UserService.Issued issued = (UserService.Issued) mvc.perform(post("/calisanlar/" + shop.staffId() + "/parola")
                        .session(owner).with(csrf()))
                .andExpect(flash().attribute("notice", "Parola sıfırlandı."))
                .andReturn().getFlashMap().get("issued");

        mvc.perform(formLogin("/giris").userParameter("phone").user(shop.staffPhone()).password(Fixtures.PASSWORD))
                .andExpect(unauthenticated());
        logins.logIn(shop.staffPhone(), issued.temporaryPassword());
    }

    @Test
    void ownerCannotManageThemselves_andStaffCannotOpenTheScreen() throws Exception {
        for (String action : new String[] { "pasif", "etkin", "parola" }) {
            mvc.perform(post("/calisanlar/" + shop.ownerId() + "/" + action).session(owner).with(csrf()))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(get("/calisanlar").session(staff)).andExpect(status().isForbidden());
        mvc.perform(get("/calisanlar/yeni").session(staff)).andExpect(status().isForbidden());
        mvc.perform(post("/calisanlar").session(staff).with(csrf()).param("fullName", "X")
                .param("phone", "0" + fixtures.nextPhone())).andExpect(status().isForbidden());
        mvc.perform(post("/calisanlar/" + shop.staffId() + "/pasif").session(staff).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(page("/", staff)).doesNotContain("href=\"/calisanlar\"").doesNotContain("href=\"/rapor/gun-sonu\"");
        assertThat(page("/", owner)).contains("href=\"/calisanlar\"").contains("href=\"/rapor/gun-sonu\"");
    }

    @Test
    void otherShopsStaff_isNotFound() throws Exception {
        Shop other = fixtures.createShop();

        for (String action : new String[] { "pasif", "etkin", "parola" }) {
            mvc.perform(post("/calisanlar/" + other.staffId() + "/" + action).session(owner).with(csrf()))
                    .andExpect(status().isNotFound());
        }
        assertThat(page("/calisanlar", owner)).doesNotContain(other.name());
        logins.asStaff(other);
    }

    @Test
    void phoneOfAnAccountInThisShop_getsAHelpfulMessage() throws Exception {
        assertThat(refused(post("/calisanlar").param("fullName", "Usta").param("phone", "0" + shop.staffPhone())))
                .contains("Bu numara dükkânınızdaki " + shop.name() + " Çalışanı hesabında kayıtlı");
        fixtures.deactivateUser(shop.staffId());
        assertThat(refused(post("/calisanlar").param("fullName", "Usta").param("phone", "0" + shop.staffPhone())))
                .contains("hesap pasif, listeden Etkinleştir");
    }

    @Test
    void resetPassword_endsTheStaffsOpenSession() throws Exception {
        mvc.perform(post("/calisanlar/" + shop.staffId() + "/parola").session(owner).with(csrf()));

        mvc.perform(get("/musteriler").session(staff)).andExpect(redirectedUrl("/giris?kapandi"));
    }

    // --- Parolamı değiştir ---

    @Test
    void changingOwnPassword_keepsThisSession_butEndsOtherSessions() throws Exception {
        MockHttpSession otherDevice = logins.asStaff(shop);

        mvc.perform(post("/parola").session(staff).with(csrf()).param("currentPassword", Fixtures.PASSWORD)
                        .param("newPassword", "yeni-parola-1").param("newPasswordAgain", "yeni-parola-1"))
                .andExpect(flash().attribute("notice",
                        "Parolanız değiştirildi. Başka cihazlardaki oturumlarınız kapatıldı."));

        mvc.perform(get("/musteriler").session(staff)).andExpect(status().isOk());
        mvc.perform(get("/musteriler").session(otherDevice)).andExpect(redirectedUrl("/giris?kapandi"));
    }

    @Test
    void passwordIsKeptExactlyAsTyped_includingSpaces() throws Exception {
        mvc.perform(post("/parola").session(staff).with(csrf()).param("currentPassword", Fixtures.PASSWORD)
                        .param("newPassword", " boşluklu parola ").param("newPasswordAgain", " boşluklu parola "))
                .andExpect(redirectedUrl("/"));

        logins.logIn(shop.staffPhone(), " boşluklu parola ");
        mvc.perform(formLogin("/giris").userParameter("phone").user(shop.staffPhone()).password("boşluklu parola"))
                .andExpect(unauthenticated());
    }

    @Test
    void tooLongPassword_inBytes_isRefused_withoutServerError() throws Exception {
        // 40 Türkçe harf: 40 karakter ama 80 bayt (BCrypt en çok 72 bayt alır).
        String turkish = "ş".repeat(40);

        assertThat(changePassword(Fixtures.PASSWORD, turkish, turkish))
                .contains("Yeni parola çok uzun; daha kısa bir parola seçin");
        logins.asStaff(shop);
    }

    @Test
    void platformAdmin_seesTheConfirmationAfterChangingThePassword() throws Exception {
        MockHttpSession admin = logins.logIn(ADMIN_PHONE, ADMIN_PASSWORD);

        mvc.perform(post("/parola").session(admin).with(csrf()).param("currentPassword", ADMIN_PASSWORD)
                        .param("newPassword", ADMIN_PASSWORD + "-x").param("newPasswordAgain", ADMIN_PASSWORD + "-x"))
                .andExpect(redirectedUrl("/yonetim"));
        // Sonraki testler için eski parola geri konur.
        mvc.perform(post("/parola").session(admin).with(csrf()).param("currentPassword", ADMIN_PASSWORD + "-x")
                        .param("newPassword", ADMIN_PASSWORD).param("newPasswordAgain", ADMIN_PASSWORD))
                .andExpect(redirectedUrl("/yonetim"));
        logins.logIn(ADMIN_PHONE, ADMIN_PASSWORD);
    }

    @Test
    void anyoneCanChangeTheirOwnPassword() throws Exception {
        assertThat(page("/parola", staff)).contains("Şu anki parola");

        mvc.perform(post("/parola").session(staff).with(csrf()).param("currentPassword", Fixtures.PASSWORD)
                        .param("newPassword", "yeni-parola-1").param("newPasswordAgain", "yeni-parola-1"))
                .andExpect(redirectedUrl("/"))
                .andExpect(flash().attribute("notice",
                        "Parolanız değiştirildi. Başka cihazlardaki oturumlarınız kapatıldı."));

        mvc.perform(formLogin("/giris").userParameter("phone").user(shop.staffPhone()).password(Fixtures.PASSWORD))
                .andExpect(unauthenticated());
        logins.logIn(shop.staffPhone(), "yeni-parola-1");

        // Platform yöneticisi de değiştirebilir (kendi parolasını burada geri koyuyoruz).
        MockHttpSession admin = logins.logIn(ADMIN_PHONE, ADMIN_PASSWORD);
        assertThat(page("/parola", admin)).contains("Parolamı değiştir");
    }

    @Test
    void passwordChange_explainsWhatIsWrong_andNeverEchoesPasswords() throws Exception {
        String wrong = changePassword("yanlis-parola", "yeni-parola-1", "yeni-parola-1");
        assertThat(wrong).contains("Şu anki parola hatalı; yeniden yazın").doesNotContain("yanlis-parola");
        assertThat(changePassword(Fixtures.PASSWORD, "kisa", "kisa")).contains("Yeni parola en az 8 karakter olmalı");
        assertThat(changePassword(Fixtures.PASSWORD, "yeni-parola-1", "yeni-parola-2"))
                .contains("İki yeni parola aynı değil; yeniden yazın").doesNotContain("yeni-parola-1");
        assertThat(changePassword("", "", "")).contains("Şu anki parolanızı yazın").contains("Yeni parola boş olamaz");

        logins.asStaff(shop);
    }

    // --- Yardımcılar ---

    private String changePassword(String current, String next, String again) throws Exception {
        return mvc.perform(post("/parola").session(staff).with(csrf()).param("currentPassword", current)
                        .param("newPassword", next).param("newPasswordAgain", again))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String refused(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mvc.perform(request.session(owner).with(csrf())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String page(String url, MockHttpSession session) throws Exception {
        return mvc.perform(get(url).session(session)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private <T> T inShop(java.util.function.Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
