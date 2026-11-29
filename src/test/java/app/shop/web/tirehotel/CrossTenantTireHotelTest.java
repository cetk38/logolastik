package app.shop.web.tirehotel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;
import app.shop.tirehotel.StorageData;
import app.shop.tirehotel.StorageStatus;
import app.shop.tirehotel.TireStorage;
import app.shop.tirehotel.TireStorageRepository;
import app.shop.tirehotel.TireStorageService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A dükkânının kullanıcısı B dükkânının emanetini göremez, düzenleyemez, teslim edemez;
 * B'nin müşterisine ya da aracına emanet açamaz. Ekranlarda (404), servislerde ve doğrudan
 * veritabanında sınanır.
 */
class CrossTenantTireHotelTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    TireStorageService storages;

    @Autowired
    TireStorageRepository repository;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop a;
    Shop b;
    MockHttpSession ownerOfA;
    long customerOfA;
    long carOfA;
    long storageOfA;
    long customerOfB;
    long carOfB;
    /** B'nin emaneti: raf GZL-1, plaka 06 GZL 06. */
    long storageOfB;
    String tokenOfB;

    @BeforeEach
    void twoShopsWithStorages() throws Exception {
        a = fixtures.createShop();
        b = fixtures.createShop();
        ownerOfA = logins.asOwner(a);
        customerOfA = fixtures.createCustomer(a, "Hasan Öztürk");
        carOfA = fixtures.createVehicle(a, customerOfA, "34 abc 123");
        storageOfA = fixtures.createStorage(a, customerOfA, carOfA, "A-1");
        customerOfB = fixtures.createCustomer(b, "Gizli Müşteri");
        carOfB = fixtures.createVehicle(b, customerOfB, "06 gzl 06");
        storageOfB = fixtures.createStorage(b, customerOfB, carOfB, "GZL-1");
        tokenOfB = inShop(b, () -> storages.get(storageOfB)).getLabelToken();
    }

    // --- Ekranlar ---

    @Test
    void otherShopsStoragePages_are404() throws Exception {
        for (String page : new String[] { "", "/etiket", "/duzenle", "/teslim" }) {
            mvc.perform(get("/lastik-oteli/" + storageOfB + page).session(ownerOfA)).andExpect(status().isNotFound());
        }
        mvc.perform(get("/lastik-oteli/e/" + tokenOfB).session(ownerOfA)).andExpect(status().isNotFound());
    }

    @Test
    void otherShopsStorage_cannotBeChangedOrReturned() throws Exception {
        // Geçersiz veriyle bile doğrulama iletisi değil 404 dönmeli.
        mvc.perform(post("/lastik-oteli/" + storageOfB).session(ownerOfA).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post("/lastik-oteli/" + storageOfB).session(ownerOfA).with(csrf()).param("shelfCode", "KAÇAK")
                .param("tireSize", "205/55 R16").param("season", "WINTER").param("quantity", "4"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/lastik-oteli/" + storageOfB + "/teslim").session(ownerOfA).with(csrf()))
                .andExpect(status().isNotFound());

        assertStorageOfBUntouched();
    }

    @Test
    void newStorage_cannotUseOtherShopsCustomerOrVehicle() throws Exception {
        mvc.perform(get("/lastik-oteli/yeni?arac=" + carOfB).session(ownerOfA)).andExpect(status().isNotFound());
        mvc.perform(get("/lastik-oteli/yeni?musteri=" + customerOfB).session(ownerOfA)).andExpect(status().isNotFound());
        for (String op : new String[] { "vehicle:" + carOfB, "customer:" + customerOfB }) {
            mvc.perform(post("/lastik-oteli/yeni/guncelle").session(ownerOfA).with(csrf()).param("op", op))
                    .andExpect(status().isNotFound());
        }
        // Gizli alanda taşınan kimlik de denetlenir (işlem düğmesi olmadan yeniden çizimde).
        mvc.perform(post("/lastik-oteli/yeni/guncelle").session(ownerOfA).with(csrf()).param("op", "recalc")
                .param("vehicleId", Long.toString(carOfB))).andExpect(status().isNotFound());
        for (String field : new String[] { "vehicleId", "customerId" }) {
            mvc.perform(post("/lastik-oteli").session(ownerOfA).with(csrf())
                            .param("requestId", UUID.randomUUID().toString()).param(field, Long.toString(
                                    field.equals("vehicleId") ? carOfB : customerOfB))
                            .param("newPlate", "35 YN 35").param("shelfCode", "A-2").param("tireSize", "205/55 R16")
                            .param("season", "WINTER").param("quantity", "4"))
                    .andExpect(status().isNotFound());
        }

        assertThat(inShop(a, () -> repository.findAll())).extracting(TireStorage::getId).containsExactly(storageOfA);
        assertStorageOfBUntouched();
    }

    @Test
    void listSearchAndShelfHint_neverShowOtherShopsStorages() throws Exception {
        for (String url : new String[] { "/lastik-oteli", "/lastik-oteli?q=gzl", "/lastik-oteli?q=06gzl",
                "/lastik-oteli?q=gizli", "/lastik-oteli?sekme=teslim" }) {
            String page = mvc.perform(get(url).session(ownerOfA)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(page).as(url).doesNotContain("GZL-1").doesNotContain("06 GZL 06").doesNotContain("Gizli");
        }
        String hint = mvc.perform(get("/lastik-oteli/denetim/raf").param("shelfCode", "GZL-1").session(ownerOfA))
                .andReturn().getResponse().getContentAsString();
        assertThat(hint).doesNotContain("Bu rafta").doesNotContain("Gizli");
    }

    // --- Servisler ---

    @Test
    void services_treatOtherShopsRecordsAsMissing() {
        StorageData data = new StorageData("A-3", "205/55 R16", null, Season.WINTER, 4, false, null, null);

        assertThatThrownBy(() -> inShop(a, () -> storages.get(storageOfB))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> storages.checkOut(storageOfB, a.ownerId())))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> {
            storages.update(storageOfB, data);
            return null;
        })).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> storages.checkIn(customerOfB, carOfB, data, null, a.ownerId())))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> storages.checkIn(customerOfA, carOfB, data, null, a.ownerId())))
                .isInstanceOf(NotFoundException.class);

        assertThat(inShop(a, () -> storages.findByLabelToken(tokenOfB))).isEmpty();
        assertThat(inShop(a, () -> storages.search(StorageStatus.STORED, "", 50))).extracting(TireStorage::getId)
                .containsExactly(storageOfA);
        assertThat(inShop(a, () -> storages.storedOnShelf("GZL-1"))).isEmpty();
        assertThat(inShop(a, () -> storages.storedForCustomer(customerOfB))).isEmpty();
        assertStorageOfBUntouched();
    }

    @Test
    void withoutShopContext_nothingIsVisible_evenToPlatform() {
        assertThat(repository.findAll()).isEmpty();
        assertThat(TenantContext.callAsPlatform(() -> repository.findAll())).isEmpty();
        assertThat(count()).isZero();
        Long seenByPlatform = TenantContext.callAsPlatform(() -> transaction.execute(status -> count()));
        assertThat(seenByPlatform).isZero();
    }

    // --- Doğrudan veritabanı ---

    @Test
    void database_limitsRawSqlToTheCurrentShop_andRefusesLinksToAnotherShop() {
        Long seenByA = inShopTx(a, this::count);
        assertThat(seenByA).isEqualTo(1);
        Integer moved = inShopTx(a, () -> jdbc.sql("update tire_storage set shelf_code = 'KAÇAK' where id = :id")
                .param("id", storageOfB).update());
        assertThat(moved).isZero();

        String insert = """
                insert into tire_storage (tenant_id, storage_no, customer_id, vehicle_id, shelf_code, tire_size,
                                          season, label_token, created_by)
                values (:tenant, 900, :customer, :vehicle, 'X-1', '205/55 R16', 'WINTER', 'AAAAAAAAAAAAAAAAAAAAAA', :user)
                """;
        // B adına: RLS reddeder.
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(insert).param("tenant", b.tenantId())
                .param("customer", customerOfB).param("vehicle", carOfB).param("user", b.ownerId()).update()))
                .hasStackTraceContaining("row-level security");
        // Kendi adıma ama B'nin müşterisi ya da aracı: bileşik yabancı anahtarlar reddeder.
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(insert).param("tenant", a.tenantId())
                .param("customer", customerOfB).param("vehicle", carOfA).param("user", a.ownerId()).update()))
                .hasStackTraceContaining("tire_storage_customer_fkey");
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql(insert).param("tenant", a.tenantId())
                .param("customer", customerOfA).param("vehicle", carOfB).param("user", a.ownerId()).update()))
                .hasStackTraceContaining("tire_storage_vehicle_fkey");

        assertStorageOfBUntouched();
    }

    // --- Yardımcılar ---

    private void assertStorageOfBUntouched() {
        TireStorage storage = inShop(b, () -> storages.get(storageOfB));
        assertThat(storage.getShelfCode()).isEqualTo("GZL-1");
        assertThat(storage.getStatus()).isEqualTo(StorageStatus.STORED);
        assertThat(inShop(b, () -> repository.count())).isEqualTo(1);
    }

    private long count() {
        return jdbc.sql("select count(*) from tire_storage").query(Long.class).single();
    }

    private <T> T inShop(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
