package app.shop.web.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.customer.Customer;
import app.shop.customer.CustomerData;
import app.shop.customer.CustomerRepository;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleRepository;
import app.shop.vehicle.VehicleService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A dükkânının kullanıcısı B dükkânının müşterisini ve aracını göremez, değiştiremez.
 * Üç katmanda sınanır: ekranlar (404), servisler ve doğrudan veritabanı (RLS).
 */
class CrossTenantCustomerVehicleTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    VehicleRepository vehicleRepository;

    @Autowired
    CustomerService customerService;

    @Autowired
    VehicleService vehicleService;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop a;
    Shop b;
    MockHttpSession userOfA;
    long customerOfA;
    long vehicleOfA;
    long customerOfB;
    long vehicleOfB;

    @BeforeEach
    void twoShops() throws Exception {
        a = fixtures.createShop();
        b = fixtures.createShop();
        userOfA = logins.asOwner(a);
        customerOfA = fixtures.createCustomer(a, "A Müşterisi", "0532 111 22 33");
        vehicleOfA = fixtures.createVehicle(a, customerOfA, "34 AAA 111");
        customerOfB = fixtures.createCustomer(b, "Gizli B Müşterisi", "0542 999 88 77");
        vehicleOfB = fixtures.createVehicle(b, customerOfB, "06 BBB 222");
    }

    // --- Ekranlar ---

    @Test
    void otherShopsCustomerAndVehiclePages_are404() throws Exception {
        mvc.perform(get("/musteriler/" + customerOfB).session(userOfA)).andExpect(status().isNotFound());
        mvc.perform(get("/musteriler/" + customerOfB + "/duzenle").session(userOfA)).andExpect(status().isNotFound());
        mvc.perform(get("/musteriler/" + customerOfB + "/araclar/yeni").session(userOfA))
                .andExpect(status().isNotFound());
        mvc.perform(get("/araclar/" + vehicleOfB + "/duzenle").session(userOfA)).andExpect(status().isNotFound());
        mvc.perform(get("/araclar/" + vehicleOfB + "/aktar").session(userOfA)).andExpect(status().isNotFound());
    }

    @Test
    void otherShopsCustomer_cannotBeChanged() throws Exception {
        // Geçersiz veriyle bile doğrulama iletisi değil 404 dönmeli (kaydın varlığı sızmasın).
        mvc.perform(post("/musteriler/" + customerOfB).session(userOfA).with(csrf()).param("fullName", ""))
                .andExpect(status().isNotFound());
        mvc.perform(post("/musteriler/" + customerOfB).session(userOfA).with(csrf())
                        .param("fullName", "Ele Geçirildi").param("type", "INDIVIDUAL"))
                .andExpect(status().isNotFound());

        assertThat(inShop(b, () -> customerRepository.findById(customerOfB).orElseThrow().getFullName()))
                .isEqualTo("Gizli B Müşterisi");
    }

    @Test
    void vehicleCannotBeAddedToOtherShopsCustomer() throws Exception {
        mvc.perform(post("/musteriler/" + customerOfB + "/araclar").session(userOfA).with(csrf())
                        .param("plate", "34 ZZ 999"))
                .andExpect(status().isNotFound());

        assertThat(inShop(b, () -> vehicleRepository.findByCustomerIdOrderByPlate(customerOfB))).hasSize(1);
        assertThat(inShop(a, () -> vehicleRepository.findByPlate("34ZZ999"))).isEmpty();
    }

    @Test
    void otherShopsVehicle_cannotBeChangedOrTakenOver() throws Exception {
        mvc.perform(post("/araclar/" + vehicleOfB).session(userOfA).with(csrf()).param("plate", "34 ZZ 999"))
                .andExpect(status().isNotFound());
        // B'nin aracını kendi müşterime aktarma
        mvc.perform(post("/araclar/" + vehicleOfB + "/aktar").session(userOfA).with(csrf())
                        .param("customerId", Long.toString(customerOfA)))
                .andExpect(status().isNotFound());

        Vehicle untouched = inShop(b, () -> vehicleRepository.findById(vehicleOfB).orElseThrow());
        assertThat(untouched.getPlate()).isEqualTo("06BBB222");
        assertThat(untouched.getCustomerId()).isEqualTo(customerOfB);
    }

    @Test
    void ownVehicle_cannotBeTransferredToOtherShopsCustomer() throws Exception {
        mvc.perform(post("/araclar/" + vehicleOfA + "/aktar").session(userOfA).with(csrf())
                        .param("customerId", Long.toString(customerOfB)))
                .andExpect(status().isNotFound());

        assertThat(inShop(a, () -> vehicleRepository.findById(vehicleOfA).orElseThrow().getCustomerId()))
                .isEqualTo(customerOfA);
    }

    @Test
    void listAndSearch_neverShowOtherShopsCustomers() throws Exception {
        mvc.perform(get("/musteriler").session(userOfA))
                .andExpect(content().string(containsString("A Müşterisi")))
                .andExpect(content().string(not(containsString("Gizli B Müşterisi"))));

        for (String query : new String[] { "gizli", "müşterisi", "0542 999 88 77", "06 BBB 222", "bbb" }) {
            // Arama metni sayfada yankılandığı için metne değil kayda giden bağlantıya bakılır.
            mvc.perform(get("/musteriler").param("q", query).session(userOfA))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("Gizli B Müşterisi"))))
                    .andExpect(content().string(not(containsString("href=\"/musteriler/" + customerOfB + "\""))));
        }
        // Aktarma ekranındaki aday listesi de yalnızca kendi müşterilerini gösterir.
        mvc.perform(get("/araclar/" + vehicleOfA + "/aktar").param("q", "gizli").session(userOfA))
                .andExpect(content().string(not(containsString("Gizli B Müşterisi"))));
    }

    @Test
    void hints_doNotRevealOtherShopsPhoneOrPlate() throws Exception {
        mvc.perform(get("/musteriler/denetim/telefon").param("phone", "0542 999 88 77").session(userOfA))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("kayıtlı"))));
        mvc.perform(get("/musteriler/denetim/plaka").param("plate", "06 BBB 222").session(userOfA))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("kayıtlı"))));
    }

    @Test
    void samePlate_canBeRegisteredInTwoShops() throws Exception {
        // B'de kayıtlı plaka A'da "kayıtlı" hatası vermez; iki dükkân birbirini etkilemez.
        mvc.perform(post("/musteriler/" + customerOfA + "/araclar").session(userOfA).with(csrf())
                        .param("plate", "06 BBB 222"))
                .andExpect(status().is3xxRedirection());

        assertThat(inShop(a, () -> vehicleRepository.findByPlate("06BBB222")).map(Vehicle::getCustomerId))
                .contains(customerOfA);
        assertThat(inShop(b, () -> vehicleRepository.findByPlate("06BBB222")).map(Vehicle::getCustomerId))
                .contains(customerOfB);
    }

    // --- Servisler ve depolar ---

    @Test
    void services_treatOtherShopsRecordsAsMissing() {
        assertThatThrownBy(() -> inShop(a, () -> customerService.get(customerOfB)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> vehicleService.get(vehicleOfB)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> {
            customerService.update(customerOfB, new CustomerData("Ele Geçirildi", null, CustomerType.INDIVIDUAL, null, null));
            return null;
        })).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> vehicleService.add(customerOfB, new VehicleData("34ZZ999", null, null, null))))
                .isInstanceOf(NotFoundException.class);

        assertThat(inShop(a, () -> vehicleService.findByPlate("06 BBB 222"))).isEmpty();
        assertThat(inShop(a, () -> customerService.findByPhone("5429998877"))).isEmpty();
        assertThat(inShop(a, () -> customerRepository.findAll())).extracting(Customer::getId).containsExactly(customerOfA);
        assertThat(inShop(a, () -> vehicleRepository.findAll())).extracting(Vehicle::getId).containsExactly(vehicleOfA);
    }

    @Test
    void withoutShopContext_repositoriesSeeNothing_andCannotSave() {
        assertThat(customerRepository.findAll()).isEmpty();
        assertThat(vehicleRepository.findAll()).isEmpty();
        assertThat(customerRepository.findById(customerOfA)).isEmpty();

        // Platform yöneticisi de iş verisini göremez.
        assertThat(TenantContext.callAsPlatform(() -> customerRepository.findAll())).isEmpty();
        assertThat(TenantContext.callAsPlatform(() -> vehicleRepository.findAll())).isEmpty();

        assertThatThrownBy(() -> customerRepository.saveAndFlush(new Customer("Bağlamsız Kayıt")))
                .hasStackTraceContaining("row-level security");
    }

    // --- Doğrudan veritabanı (RLS ve bütünlük kuralları) ---

    @Test
    void database_showsNoBusinessRowsWithoutContext_evenToPlatform() {
        assertThat(count("customer")).isZero();
        assertThat(count("vehicle")).isZero();
        Long customersSeenByPlatform = TenantContext.callAsPlatform(() -> transaction.execute(s -> count("customer")));
        Long vehiclesSeenByPlatform = TenantContext.callAsPlatform(() -> transaction.execute(s -> count("vehicle")));
        assertThat(customersSeenByPlatform).isZero();
        assertThat(vehiclesSeenByPlatform).isZero();
    }

    @Test
    void database_limitsRawSqlToTheCurrentShop() {
        Long customersSeenByA = inShopTx(a, () -> count("customer"));
        Long vehiclesSeenByA = inShopTx(a, () -> count("vehicle"));
        assertThat(customersSeenByA).isEqualTo(1);
        assertThat(vehiclesSeenByA).isEqualTo(1);

        Integer updated = inShopTx(a, () -> jdbc.sql("update customer set full_name = 'Ele Geçirildi' where id = :id")
                .param("id", customerOfB).update());
        assertThat(updated).isZero();

        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into customer (tenant_id, full_name, name_search) values (:tenant, 'Sızan', 'sizan')
                """).param("tenant", b.tenantId()).update()))
                .hasStackTraceContaining("row-level security");
    }

    @Test
    void database_refusesVehicleLinkedToAnotherShopsCustomer() {
        // Kendi dükkânım adına ama B'nin müşterisine bağlı araç: bileşik yabancı anahtar reddeder.
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into vehicle (tenant_id, customer_id, plate) values (:tenant, :customer, '34XX001')
                """).param("tenant", a.tenantId()).param("customer", customerOfB).update()))
                .hasStackTraceContaining("vehicle_customer_fkey");

        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("update vehicle set customer_id = :customer where id = :id")
                .param("customer", customerOfB).param("id", vehicleOfA).update()))
                .hasStackTraceContaining("vehicle_customer_fkey");
    }

    // --- Yardımcılar ---

    private <T> T inShop(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

    private long count(String table) {
        return jdbc.sql("select count(*) from " + table).query(Long.class).single();
    }

}
