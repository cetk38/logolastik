package app.shop.web.customers;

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

import java.util.List;
import java.util.function.Supplier;

import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

class VehicleFlowTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    VehicleRepository vehicles;

    Shop shop;
    MockHttpSession owner;
    long customerId;

    @BeforeEach
    void logIn() throws Exception {
        shop = fixtures.createShop();
        owner = logins.asOwner(shop);
        customerId = fixtures.createCustomer(shop, "Hasan Öztürk");
    }

    // --- Araç ekleme ---

    @Test
    void addVehicle_storesPlateWithoutSpaces_andShowsItWithSpaces() throws Exception {
        mvc.perform(get("/musteriler/" + customerId + "/araclar/yeni").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Hasan Öztürk")))
                .andExpect(content().string(containsString("name=\"plate\"")));

        mvc.perform(post("/musteriler/" + customerId + "/araclar").session(owner).with(csrf())
                        .param("plate", " 34 abc-123 ")
                        .param("description", "beyaz kamyonet")
                        .param("tireSize", "195/65 R15")
                        .param("note", "Jantlar çelik"))
                .andExpect(redirectedUrl("/musteriler/" + customerId))
                .andExpect(flash().attribute("notice", "Araç kaydedildi."));

        Vehicle vehicle = onlyVehicleOf(customerId);
        assertThat(vehicle.getPlate()).isEqualTo("34ABC123");
        assertThat(vehicle.getDescription()).isEqualTo("beyaz kamyonet");
        assertThat(vehicle.getTireSize()).isEqualTo("195/65 R15");
        assertThat(vehicle.getNote()).isEqualTo("Jantlar çelik");
        assertThat(vehicle.getTenantId()).isEqualTo(shop.tenantId());

        mvc.perform(get("/musteriler/" + customerId).session(owner))
                .andExpect(content().string(containsString("34 ABC 123")))
                .andExpect(content().string(containsString("beyaz kamyonet")));
    }

    @Test
    void addVehicle_withoutOrWithInvalidPlate_isExplained() throws Exception {
        mvc.perform(post("/musteriler/" + customerId + "/araclar").session(owner).with(csrf()).param("plate", ""))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Plaka boş olamaz")));
        mvc.perform(post("/musteriler/" + customerId + "/araclar").session(owner).with(csrf()).param("plate", "!"))
                .andExpect(content().string(containsString("Plaka 2-10 harf ve rakamdan oluşmalı")));
        mvc.perform(post("/musteriler/" + customerId + "/araclar").session(owner).with(csrf())
                        .param("plate", "34 ABC 123 4567 89"))
                .andExpect(content().string(containsString("Plaka 2-10 harf ve rakamdan oluşmalı")));

        assertThat(vehiclesOf(customerId)).isEmpty();
    }

    @Test
    void plateRegisteredToAnotherCustomer_isRejectedWithItsOwner() throws Exception {
        long other = fixtures.createCustomer(shop, "Şükrü Çağlar");
        fixtures.createVehicle(shop, other, "34 ABC 123");

        mvc.perform(post("/musteriler/" + customerId + "/araclar").session(owner).with(csrf())
                        .param("plate", "34-abc-123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bu plaka kayıtlı: 34 ABC 123 (Şükrü Çağlar)")))
                .andExpect(content().string(containsString("href=\"/musteriler/" + other + "\"")));

        assertThat(vehiclesOf(customerId)).isEmpty();
    }

    @Test
    void plateRegisteredToAnotherCustomer_canBeTransferredWithOneTap() throws Exception {
        long previousOwner = fixtures.createCustomer(shop, "Şükrü Çağlar");
        long vehicleId = fixtures.createVehicle(shop, previousOwner, "34 ABC 123");

        // Araç eklerken çakışma: "bu müşteriye aktar" düğmesi çıkar.
        mvc.perform(post("/musteriler/" + customerId + "/araclar").session(owner).with(csrf())
                        .param("plate", "34 abc 123"))
                .andExpect(content().string(containsString("Araç el değiştirdiyse yeni sahibine aktarın.")))
                .andExpect(content().string(containsString("formaction=\"/araclar/" + vehicleId + "/aktar\"")))
                .andExpect(content().string(containsString("name=\"customerId\" value=\"" + customerId + "\"")))
                .andExpect(content().string(containsString("Aracı bu müşteriye aktar")));

        // Düğme formun tüm alanlarını aktarma adresine gönderir; yalnızca customerId kullanılır.
        mvc.perform(post("/araclar/" + vehicleId + "/aktar").session(owner).with(csrf())
                        .param("plate", "34 abc 123").param("description", "").param("customerId", Long.toString(customerId)))
                .andExpect(redirectedUrl("/musteriler/" + customerId));

        assertThat(onlyVehicleOf(customerId).getId()).isEqualTo(vehicleId);
        assertThat(vehiclesOf(previousOwner)).isEmpty();
    }

    @Test
    void editingToATakenPlate_doesNotOfferTransfer() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");
        long other = fixtures.createCustomer(shop, "Şükrü Çağlar");
        fixtures.createVehicle(shop, other, "34 KL 4567");

        mvc.perform(post("/araclar/" + vehicleId).session(owner).with(csrf()).param("plate", "34 kl 4567"))
                .andExpect(content().string(containsString("Bu plaka kayıtlı")))
                .andExpect(content().string(not(containsString("Aracı bu müşteriye aktar"))));
    }

    @Test
    void forms_carryTheCsrfToken() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");
        fixtures.createCustomer(shop, "Yeni Sahip");

        for (String page : new String[] { "/musteriler/" + customerId + "/araclar/yeni",
                "/araclar/" + vehicleId + "/duzenle", "/araclar/" + vehicleId + "/aktar" }) {
            String html = mvc.perform(get(page).session(owner)).andReturn().getResponse().getContentAsString();
            // Çıkış formunun yanında en az bir form daha jeton taşır.
            assertThat(html.split("name=\"_csrf\"", -1)).as(page).hasSizeGreaterThanOrEqualTo(3);
        }
        // Yazdıkça aramada dönen aday listesi parçası da jeton taşır.
        mvc.perform(get("/araclar/" + vehicleId + "/aktar").param("q", "yeni").header("HX-Request", "true")
                        .session(owner))
                .andExpect(content().string(containsString("name=\"_csrf\"")));
    }

    @Test
    void transferPage_saysWhenThereAreMoreCustomersThanShown() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");
        for (int i = 0; i < 49; i++) {
            fixtures.createCustomer(shop, "Aday %02d".formatted(i));
        }
        // Sahibiyle birlikte 50 müşteri: uyarı yok.
        mvc.perform(get("/araclar/" + vehicleId + "/aktar").session(owner))
                .andExpect(content().string(not(containsString("İlk 50 müşteri gösteriliyor"))));

        fixtures.createCustomer(shop, "Aday 49");

        mvc.perform(get("/araclar/" + vehicleId + "/aktar").session(owner))
                .andExpect(content().string(containsString("İlk 50 müşteri gösteriliyor")));
    }

    // --- Düzenleme ---

    @Test
    void editVehicle_showsCurrentValues_andSavesChanges() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");

        mvc.perform(get("/araclar/" + vehicleId + "/duzenle").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("value=\"34 ABC 123\"")))
                .andExpect(content().string(containsString("başka müşteriye aktarın")));

        mvc.perform(post("/araclar/" + vehicleId).session(owner).with(csrf())
                        .param("plate", "34 abd 124").param("tireSize", "205/55 R16"))
                .andExpect(redirectedUrl("/musteriler/" + customerId))
                .andExpect(flash().attribute("notice", "Araç güncellendi."));

        Vehicle vehicle = onlyVehicleOf(customerId);
        assertThat(vehicle.getPlate()).isEqualTo("34ABD124");
        assertThat(vehicle.getTireSize()).isEqualTo("205/55 R16");
    }

    @Test
    void editVehicle_keepingItsOwnPlate_isNotAConflict() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");

        mvc.perform(post("/araclar/" + vehicleId).session(owner).with(csrf())
                        .param("plate", "34abc123").param("description", "gri sedan"))
                .andExpect(status().is3xxRedirection());

        assertThat(onlyVehicleOf(customerId).getDescription()).isEqualTo("gri sedan");
    }

    @Test
    void editVehicle_toAPlateOfAnotherVehicle_isRejected() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");
        long other = fixtures.createCustomer(shop, "Şükrü Çağlar");
        fixtures.createVehicle(shop, other, "34 KL 4567");

        mvc.perform(post("/araclar/" + vehicleId).session(owner).with(csrf()).param("plate", "34 kl 4567"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bu plaka kayıtlı: 34 KL 4567 (Şükrü Çağlar)")));

        assertThat(onlyVehicleOf(customerId).getPlate()).isEqualTo("34ABC123");
    }

    // --- Plaka uyarısı ---

    @Test
    void plateHint_showsOwnerOfARegisteredPlate() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");

        mvc.perform(get("/musteriler/denetim/plaka").param("plate", "34 abc 123").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Bu plaka kayıtlı")))
                .andExpect(content().string(containsString("Hasan Öztürk")))
                .andExpect(content().string(containsString("href=\"/musteriler/" + customerId + "\"")));

        for (String plate : new String[] { "34 ZZ 999", "34 ab", "" }) {
            mvc.perform(get("/musteriler/denetim/plaka").param("plate", plate).session(owner))
                    .andExpect(content().string(not(containsString("Bu plaka kayıtlı"))));
        }
        // Aracın kendi plakası düzenleme ekranında uyarı vermez.
        mvc.perform(get("/musteriler/denetim/plaka").param("plate", "34 abc 123")
                        .param("except", Long.toString(vehicleId)).session(owner))
                .andExpect(content().string(not(containsString("Bu plaka kayıtlı"))));
    }

    // --- Başka müşteriye aktarma ---

    @Test
    void transfer_movesTheVehicleToItsNewOwner() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");
        long newOwner = fixtures.createCustomer(shop, "Yeni Sahip");

        mvc.perform(post("/araclar/" + vehicleId + "/aktar").session(owner).with(csrf())
                        .param("customerId", Long.toString(newOwner)))
                .andExpect(redirectedUrl("/musteriler/" + newOwner))
                .andExpect(flash().attribute("notice", "Araç bu müşteriye aktarıldı."));

        assertThat(vehiclesOf(customerId)).isEmpty();
        assertThat(onlyVehicleOf(newOwner).getId()).isEqualTo(vehicleId);

        // Plakayla arayınca artık yeni sahibi bulunur.
        mvc.perform(get("/musteriler").param("q", "34 abc 123").session(owner))
                .andExpect(content().string(containsString("Yeni Sahip")))
                .andExpect(content().string(not(containsString("Hasan Öztürk"))));
    }

    @Test
    void transferPage_offersOtherCustomers_butNotTheCurrentOwner() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");
        long candidate = fixtures.createCustomer(shop, "Yeni Sahip", "0542 999 88 77");

        String page = mvc.perform(get("/araclar/" + vehicleId + "/aktar").session(owner))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("34 ABC 123")))
                .andExpect(content().string(containsString("Yeni Sahip")))
                .andExpect(content().string(containsString("0542 999 88 77")))
                .andReturn().getResponse().getContentAsString();
        assertThat(page).contains("name=\"customerId\" value=\"" + candidate + "\"");
        assertThat(page).doesNotContain("name=\"customerId\" value=\"" + customerId + "\"");

        // Yazdıkça arama: yalnızca aday listesi döner.
        mvc.perform(get("/araclar/" + vehicleId + "/aktar").param("q", "yeni").header("HX-Request", "true")
                        .session(owner))
                .andExpect(content().string(containsString("id=\"adaylar\"")))
                .andExpect(content().string(containsString("Yeni Sahip")))
                .andExpect(content().string(not(containsString("<html"))));
        mvc.perform(get("/araclar/" + vehicleId + "/aktar").param("q", "bulunmaz").session(owner))
                .andExpect(content().string(containsString("Müşteri bulunamadı.")));
    }

    // --- Yetki ve bulunamayan kayıt ---

    @Test
    void staff_canAddEditAndTransferVehicles() throws Exception {
        MockHttpSession staff = logins.asStaff(shop);
        long newOwner = fixtures.createCustomer(shop, "Yeni Sahip");

        mvc.perform(post("/musteriler/" + customerId + "/araclar").session(staff).with(csrf())
                        .param("plate", "34 ABC 123"))
                .andExpect(status().is3xxRedirection());
        long vehicleId = onlyVehicleOf(customerId).getId();
        mvc.perform(post("/araclar/" + vehicleId).session(staff).with(csrf())
                        .param("plate", "34 ABC 123").param("description", "usta düzeltti"))
                .andExpect(status().is3xxRedirection());
        mvc.perform(post("/araclar/" + vehicleId + "/aktar").session(staff).with(csrf())
                        .param("customerId", Long.toString(newOwner)))
                .andExpect(status().is3xxRedirection());

        assertThat(onlyVehicleOf(newOwner).getDescription()).isEqualTo("usta düzeltti");
    }

    @Test
    void unknownVehicleOrCustomer_is404() throws Exception {
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABC 123");

        mvc.perform(get("/araclar/999999999/duzenle").session(owner)).andExpect(status().isNotFound());
        mvc.perform(get("/araclar/999999999/aktar").session(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/araclar/999999999").session(owner).with(csrf()).param("plate", "34 ZZ 999"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/musteriler/999999999/araclar/yeni").session(owner)).andExpect(status().isNotFound());
        mvc.perform(post("/musteriler/999999999/araclar").session(owner).with(csrf()).param("plate", "34 ZZ 999"))
                .andExpect(status().isNotFound());
        // Var olmayan müşteriye aktarma
        mvc.perform(post("/araclar/" + vehicleId + "/aktar").session(owner).with(csrf())
                        .param("customerId", "999999999"))
                .andExpect(status().isNotFound());

        assertThat(onlyVehicleOf(customerId).getId()).isEqualTo(vehicleId);
    }

    // --- Yardımcılar ---

    private List<Vehicle> vehiclesOf(long customer) {
        return inShop(() -> vehicles.findByCustomerIdOrderByPlate(customer));
    }

    private Vehicle onlyVehicleOf(long customer) {
        List<Vehicle> found = vehiclesOf(customer);
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

}
