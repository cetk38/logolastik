package app.shop.web.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;

import app.shop.auth.Role;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantService;
import app.shop.tenant.TenantStatus;
import app.shop.user.AppUser;
import app.shop.user.UserService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

/** Platform yönetimi: dükkân listesi, yeni dükkân ve sahibi, abonelik, askıya alma. */
class PlatformFlowTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    TenantService tenants;

    @Autowired
    UserService users;

    MockHttpSession admin;
    Shop shop;

    @BeforeEach
    void logIn() throws Exception {
        admin = logins.logIn(ADMIN_PHONE, ADMIN_PASSWORD);
        shop = fixtures.createShop();
    }

    @Test
    void resettingTheOwnersPassword_endsTheirOpenSessions() throws Exception {
        MockHttpSession stolen = logins.asOwner(shop);
        mvc.perform(get("/musteriler").session(stolen)).andExpect(status().isOk());

        mvc.perform(post("/yonetim/dukkanlar/" + shop.tenantId() + "/kullanicilar/" + shop.ownerId() + "/parola")
                .session(admin).with(csrf()));

        mvc.perform(get("/musteriler").session(stolen)).andExpect(redirectedUrl("/giris?kapandi"));
    }

    @Test
    void list_showsShopsWithSubscriptionStatusAndLastLogin() throws Exception {
        Shop expired = fixtures.createShop();
        TenantContext.runAsPlatform(() -> tenants.changeSubscriptionEnd(expired.tenantId(),
                TenantService.today().minusDays(1)));
        Shop suspended = fixtures.createShop();
        TenantContext.runAsPlatform(() -> tenants.setStatus(suspended.tenantId(), TenantStatus.SUSPENDED));
        logins.asStaff(shop);

        String page = page("/yonetim");

        assertThat(page).contains("Platform yönetimi").contains(shop.name()).contains(expired.name())
                .contains(suspended.name()).contains("Süresi geçti").contains("Askıda").contains("Etkin")
                .contains("Son giriş").contains("href=\"/yonetim/dukkanlar/" + shop.tenantId() + "\"")
                .contains("href=\"/yonetim/dukkanlar/yeni\"");
        // İş verisi yok: müşteri, satış, stok bağlantısı ya da tutarı görünmez.
        assertThat(page).doesNotContain("href=\"/musteriler").doesNotContain("href=\"/satislar")
                .doesNotContain(" TL<");
    }

    @Test
    void newShopAndOwner_areOpenedTogether_andTheOwnerCanLogIn() throws Exception {
        String ownerPhone = fixtures.nextPhone();
        String form = page("/yonetim/dukkanlar/yeni");
        assertThat(form).contains("value=\"" + TenantService.today().plusYears(1) + "\"");

        var created = mvc.perform(post("/yonetim/dukkanlar").session(admin).with(csrf())
                        .param("name", "Yeni Lastikçi").param("city", "Bursa").param("phone", "0224 555 66 77")
                        .param("subscriptionEndsOn", "2027-12-31").param("ownerName", "Kemal Usta")
                        .param("ownerPhone", "0" + ownerPhone))
                .andExpect(status().is3xxRedirection())
                .andExpect(flash().attribute("notice", "Dükkân ve sahibi açıldı."))
                .andReturn();
        String location = created.getResponse().getRedirectedUrl();
        UserService.Issued issued = (UserService.Issued) created.getFlashMap().get("issued");
        long tenantId = Long.parseLong(location.substring("/yonetim/dukkanlar/".length()));

        Tenant tenant = TenantContext.callAsPlatform(() -> tenants.get(tenantId));
        assertThat(tenant.getName()).isEqualTo("Yeni Lastikçi");
        assertThat(tenant.getCity()).isEqualTo("Bursa");
        assertThat(tenant.getPhone()).isEqualTo("2245556677");
        assertThat(tenant.getSubscriptionEndsOn()).isEqualTo(LocalDate.of(2027, 12, 31));
        AppUser owner = TenantContext.callAsPlatform(() -> users.listForShop(tenantId)).get(0);
        assertThat(owner.getRole()).isEqualTo(Role.OWNER);
        assertThat(owner.getPhone()).isEqualTo(ownerPhone);

        // Geçici parola dükkân sayfasında bir kez gösterilir; sayfa yeniden açılınca yoktur.
        assertThat(page(location)).contains("Kemal Usta</span> için geçici parola").contains(issued.temporaryPassword());
        assertThat(page(location)).contains("Kemal Usta").contains("Sahip").doesNotContain(issued.temporaryPassword());
        // Sahip bu parolayla giriş yapar ve kendi dükkânını görür.
        MockHttpSession ownerSession = logins.logIn(ownerPhone, issued.temporaryPassword());
        assertThat(mvc.perform(get("/").session(ownerSession)).andReturn().getResponse().getContentAsString())
                .contains("Yeni Lastikçi");
    }

    @Test
    void newShop_showsTheOwnersTemporaryPasswordOnce_andItWorks() throws Exception {
        String ownerPhone = fixtures.nextPhone();

        UserService.Issued issued = (UserService.Issued) mvc.perform(post("/yonetim/dukkanlar").session(admin)
                        .with(csrf()).param("name", "Bir Dükkân").param("subscriptionEndsOn", "2027-01-31")
                        .param("ownerName", "Sahip Bey").param("ownerPhone", "0" + ownerPhone))
                .andReturn().getFlashMap().get("issued");

        MockHttpSession owner = logins.logIn(ownerPhone, issued.temporaryPassword());
        assertThat(mvc.perform(get("/").session(owner)).andReturn().getResponse().getContentAsString())
                .contains("Bir Dükkân");
    }

    @Test
    void newShop_validatesFields_andRefusesAnOwnerPhoneInUse_withoutOpeningTheShop() throws Exception {
        long shopsBefore = TenantContext.callAsPlatform(() -> tenants.listAll()).size();

        String empty = refused(post("/yonetim/dukkanlar").param("subscriptionEndsOn", "").param("name", ""));
        assertThat(empty).contains("Dükkân adı boş olamaz").contains("Abonelik bitiş tarihini seçin")
                .contains("Sahibin adı boş olamaz").contains("Sahibin cep telefonu boş olamaz");
        assertThat(refused(post("/yonetim/dukkanlar").param("name", "X").param("subscriptionEndsOn", "2027-01-01")
                .param("ownerName", "Y").param("ownerPhone", "0212 555 66 77")))
                .contains("Cep telefonunu 05xx xxx xx xx biçiminde yazın");
        assertThat(refused(post("/yonetim/dukkanlar").param("name", "X").param("subscriptionEndsOn", "1999-01-01")
                .param("ownerName", "Y").param("ownerPhone", "0" + fixtures.nextPhone())))
                .contains("Abonelik bitiş tarihini seçin");

        String taken = refused(post("/yonetim/dukkanlar").param("name", "Çakışan Dükkân")
                .param("subscriptionEndsOn", "2027-01-01").param("ownerName", "Y")
                .param("ownerPhone", "0" + shop.staffPhone()));
        assertThat(taken).contains("Bu telefon numarası başka bir hesapta kullanılıyor; başka bir numara girin");

        assertThat(TenantContext.callAsPlatform(() -> tenants.listAll())).hasSize((int) shopsBefore);
    }

    @Test
    void changingTheSubscriptionDate_andSuspending_makeTheShopReadOnly() throws Exception {
        MockHttpSession owner = logins.asOwner(shop);
        String url = "/yonetim/dukkanlar/" + shop.tenantId();

        mvc.perform(post(url + "/abonelik").session(admin).with(csrf())
                        .param("subscriptionEndsOn", TenantService.today().minusDays(1).toString()))
                .andExpect(redirectedUrl(url))
                .andExpect(flash().attribute("notice", "Abonelik bitiş tarihi değiştirildi."));
        assertThat(page(url)).contains("Süresi geçti");
        mvc.perform(post("/musteriler").session(owner).with(csrf()).param("fullName", "X"))
                .andExpect(status().isForbidden());

        mvc.perform(post(url + "/abonelik").session(admin).with(csrf()).param("subscriptionEndsOn", "bozuk"))
                .andExpect(flash().attribute("warning", "Abonelik bitiş tarihini seçin; tarih değiştirilmedi."));
        mvc.perform(post(url + "/abonelik").session(admin).with(csrf())
                .param("subscriptionEndsOn", TenantService.today().plusYears(1).toString()));
        mvc.perform(post("/musteriler").session(owner).with(csrf()).param("fullName", "Y"))
                .andExpect(status().is3xxRedirection());

        mvc.perform(post(url + "/askiya-al").session(admin).with(csrf())).andExpect(redirectedUrl(url));
        assertThat(page(url)).contains("Askıda").contains("Etkinleştir");
        mvc.perform(post("/musteriler").session(owner).with(csrf()).param("fullName", "Z"))
                .andExpect(status().isForbidden());
        mvc.perform(post(url + "/etkinlestir").session(admin).with(csrf())).andExpect(redirectedUrl(url));
        mvc.perform(post("/musteriler").session(owner).with(csrf()).param("fullName", "W"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void resetOwnerPassword_givesANewTemporaryPassword_onlyForThatShopsOwner() throws Exception {
        String url = "/yonetim/dukkanlar/" + shop.tenantId();
        assertThat(page(url)).contains("Sahibin parolasını sıfırla");

        UserService.Issued issued = (UserService.Issued) mvc.perform(post(url + "/kullanicilar/" + shop.ownerId()
                        + "/parola").session(admin).with(csrf()))
                .andExpect(flash().attribute("notice", "Sahibin parolası sıfırlandı."))
                .andReturn().getFlashMap().get("issued");
        mvc.perform(formLogin("/giris").userParameter("phone").user(shop.ownerPhone()).password(Fixtures.PASSWORD))
                .andExpect(unauthenticated());
        logins.logIn(shop.ownerPhone(), issued.temporaryPassword());
        assertThat(issued.toString()).doesNotContain(issued.temporaryPassword());

        // Çalışanın parolası buradan sıfırlanmaz; başka dükkânın sahibi bu adresten sıfırlanamaz.
        mvc.perform(post(url + "/kullanicilar/" + shop.staffId() + "/parola").session(admin).with(csrf()))
                .andExpect(status().isNotFound());
        Shop other = fixtures.createShop();
        mvc.perform(post(url + "/kullanicilar/" + other.ownerId() + "/parola").session(admin).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/yonetim/dukkanlar/999999999").session(admin)).andExpect(status().isNotFound());
    }

    @Test
    void shopUsers_cannotUsePlatformScreens() throws Exception {
        for (MockHttpSession session : new MockHttpSession[] { logins.asOwner(shop), logins.asStaff(shop) }) {
            mvc.perform(get("/yonetim/dukkanlar/" + shop.tenantId()).session(session)).andExpect(status().isForbidden());
            mvc.perform(post("/yonetim/dukkanlar/" + shop.tenantId() + "/abonelik").session(session).with(csrf())
                    .param("subscriptionEndsOn", "2099-01-01")).andExpect(status().isForbidden());
            mvc.perform(post("/yonetim/dukkanlar/" + shop.tenantId() + "/etkinlestir").session(session).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        // Platform yöneticisi dükkân ekranlarını açamaz (iş verisini görmez).
        mvc.perform(get("/rapor/gun-sonu").session(admin)).andExpect(status().isForbidden());
        mvc.perform(get("/calisanlar").session(admin)).andExpect(status().isForbidden());
    }

    private String refused(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mvc.perform(request.session(admin).with(csrf())).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String page(String url) throws Exception {
        return mvc.perform(get(url).session(admin)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

}
