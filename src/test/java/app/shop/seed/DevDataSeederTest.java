package app.shop.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import app.shop.config.AppProperties;
import app.shop.customer.CustomerRepository;
import app.shop.customer.CustomerService;
import app.shop.product.ProductRepository;
import app.shop.product.ProductService;
import app.shop.product.StockService;
import app.shop.seed.DevDataSeeder.SampleShop;
import app.shop.support.IntegrationTest;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantRepository;
import app.shop.tire.TireService;
import app.shop.user.AppUserRepository;
import app.shop.vehicle.VehicleService;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** {@code dev} profilindeki örnek veri. Testlerde profil kapalıdır; sınıf elle kurulur. */
class DevDataSeederTest extends IntegrationTest {

    @Autowired
    AppProperties properties;

    @Autowired
    TenantRepository tenants;

    @Autowired
    AppUserRepository users;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    CustomerService customers;

    @Autowired
    VehicleService vehicles;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    MockMvc mvc;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    ProductService products;

    @Autowired
    TireService tires;

    @Autowired
    StockService stock;

    private DevDataSeeder newSeeder() {
        return new DevDataSeeder(properties, tenants, users, customerRepository, customers, vehicles,
                productRepository, products, tires, stock, passwordEncoder, transaction);
    }

    @Test
    void createsTwoShopsOnce_andTheirUsersCanLogIn() throws Exception {
        DevDataSeeder seeder = newSeeder();

        seeder.run(null);
        seeder.run(null);

        List<String> sampleNames = DevDataSeeder.SHOPS.stream().map(SampleShop::name).toList();
        List<String> created = TenantContext.callAsPlatform(() -> transaction.execute(status -> tenants.findAll()
                .stream().map(Tenant::getName).filter(sampleNames::contains).toList()));
        assertThat(created).containsExactlyInAnyOrderElementsOf(sampleNames);

        for (SampleShop shop : DevDataSeeder.SHOPS) {
            for (String phone : List.of(shop.ownerPhone(), shop.staffPhone())) {
                MockHttpSession session = (MockHttpSession) mvc
                        .perform(formLogin("/giris").userParameter("phone").user(phone).password(DEV_SEED_PASSWORD))
                        .andExpect(authenticated())
                        .andReturn().getRequest().getSession(false);
                mvc.perform(get("/").session(session))
                        .andExpect(status().isOk())
                        .andExpect(content().string(containsString(shop.name())));
            }
        }
    }

    @Test
    void addsSampleCustomersOnce_andEachShopSeesOnlyItsOwn() throws Exception {
        DevDataSeeder seeder = newSeeder();

        seeder.run(null);
        seeder.run(null);

        SampleShop first = DevDataSeeder.SHOPS.get(0);
        SampleShop second = DevDataSeeder.SHOPS.get(1);
        MockHttpSession session = (MockHttpSession) mvc
                .perform(formLogin("/giris").userParameter("phone").user(first.ownerPhone())
                        .password(DEV_SEED_PASSWORD))
                .andReturn().getRequest().getSession(false);

        String page = mvc.perform(get("/musteriler").session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (DevDataSeeder.SampleCustomer customer : first.customers()) {
            // İki kez çalıştırıldı ama her müşteri bir kez listelenir (telefon kartında ve
            // geniş ekran tablosunda birer kez).
            assertThat(page.split(java.util.regex.Pattern.quote(customer.fullName()), -1)).hasSize(3);
        }
        for (DevDataSeeder.SampleCustomer customer : second.customers()) {
            assertThat(page).doesNotContain(customer.fullName());
        }
    }

    @Test
    void addsSampleProductsOnce_withOpeningStock_andEachShopSeesOnlyItsOwn() throws Exception {
        DevDataSeeder seeder = newSeeder();

        seeder.run(null);
        seeder.run(null);

        SampleShop first = DevDataSeeder.SHOPS.get(0);
        MockHttpSession session = (MockHttpSession) mvc
                .perform(formLogin("/giris").userParameter("phone").user(first.ownerPhone())
                        .password(DEV_SEED_PASSWORD))
                .andReturn().getRequest().getSession(false);

        String page = mvc.perform(get("/stok").session(session))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        // İki kez çalıştırıldı ama her ürün bir kez listelenir (telefon kartında ve geniş ekran
        // tablosunda birer kez).
        for (String name : List.of("Lassa Snoways 4 205/55 R16 91H", "Michelin Primacy 4 205/55 R16 91V",
                "Petlas Explero 215/65 R16 98H", "Balans ayarı", "Subap")) {
            assertThat(page.split(java.util.regex.Pattern.quote(name), -1)).as(name).hasSize(3);
        }
        // Açılış stoğu hareketle yazılmıştır: adetler ve "azaldı" etiketi doğru.
        assertThat(page).contains("12 adet").contains("100 adet").contains("2 adet").contains("azaldı");
        // İkinci dükkânın ürünleri görünmez.
        assertThat(page).doesNotContain("Goodyear").doesNotContain("Bridgestone").doesNotContain("Rot balans");
    }

}
