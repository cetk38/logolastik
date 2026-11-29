package app.shop.web.stock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
import app.shop.product.Product;
import app.shop.product.ProductRepository;
import app.shop.product.ProductService;
import app.shop.product.StockMovementRepository;
import app.shop.product.StockService;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.Logins;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;
import app.shop.tire.TireService;
import app.shop.tire.TireSpecRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A dükkânının kullanıcısı B dükkânının ürününü, lastik bilgisini ve stok hareketini
 * göremez, değiştiremez. Ekranlarda (404), servislerde ve doğrudan veritabanında sınanır.
 */
class CrossTenantStockTest extends IntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Fixtures fixtures;

    @Autowired
    Logins logins;

    @Autowired
    ProductRepository productRepository;

    @Autowired
    TireSpecRepository tireSpecRepository;

    @Autowired
    StockMovementRepository movementRepository;

    @Autowired
    ProductService products;

    @Autowired
    TireService tires;

    @Autowired
    StockService stock;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop a;
    Shop b;
    MockHttpSession ownerOfA;
    long tireOfA;
    long tireOfB;

    @BeforeEach
    void twoShops() throws Exception {
        a = fixtures.createShop();
        b = fixtures.createShop();
        ownerOfA = logins.asOwner(a);
        tireOfA = fixtures.createTire(a, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        tireOfB = fixtures.createTire(b, "Gizlimarka", "Sirdesen", "205/55 R16", Season.WINTER, "9999", 7);
    }

    // --- Ekranlar ---

    @Test
    void otherShopsProductPages_are404() throws Exception {
        for (String page : new String[] { "", "/duzenle", "/giris", "/duzeltme" }) {
            mvc.perform(get("/stok/" + tireOfB + page).session(ownerOfA)).andExpect(status().isNotFound());
        }
    }

    @Test
    void otherShopsProduct_cannotBeChanged_orItsStockTouched() throws Exception {
        // Geçersiz veriyle bile doğrulama iletisi değil 404 dönmeli.
        mvc.perform(post("/stok/" + tireOfB).session(ownerOfA).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(post("/stok/" + tireOfB).session(ownerOfA).with(csrf())
                        .param("brand", "Ele Geçirildi").param("size", "2055516").param("season", "WINTER")
                        .param("salePrice", "1").param("vatRate", "20").param("active", "true"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/stok/" + tireOfB + "/giris").session(ownerOfA).with(csrf()).param("quantity", "5"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/stok/" + tireOfB + "/giris").session(ownerOfA).with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(post("/stok/" + tireOfB + "/duzeltme").session(ownerOfA).with(csrf())
                        .param("countedQuantity", "0").param("reason", "Kaçak"))
                .andExpect(status().isNotFound());

        Product untouched = inShop(b, () -> products.get(tireOfB));
        assertThat(untouched.getName()).isEqualTo("Gizlimarka Sirdesen 205/55 R16 91H");
        assertThat(untouched.getSalePriceGross()).isEqualByComparingTo("9999");
        assertThat(untouched.getQuantity()).isEqualTo(7);
        assertThat(inShop(b, () -> stock.history(tireOfB, 10))).hasSize(1);
    }

    @Test
    void listAndSearch_neverShowOtherShopsProducts() throws Exception {
        // Aynı ebat iki dükkânda da var; her dükkân yalnızca kendi lastiğini bulur.
        for (String query : new String[] { "", "2055516", "205/55 R16 kış", "gizlimarka", "sirdesen" }) {
            mvc.perform(get("/stok").param("q", query).session(ownerOfA))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("Sirdesen"))))
                    .andExpect(content().string(not(containsString("9.999,00"))))
                    .andExpect(content().string(not(containsString("href=\"/stok/" + tireOfB + "\""))));
        }
        mvc.perform(get("/stok").param("q", "2055516").session(ownerOfA))
                .andExpect(content().string(containsString("Lassa Snoways 4")));
        mvc.perform(get("/stok").param("pasif", "1").param("azalan", "1").session(ownerOfA))
                .andExpect(content().string(not(containsString("Sirdesen"))));
    }

    // --- Servisler ve depolar ---

    @Test
    void services_treatOtherShopsRecordsAsMissing() {
        assertThatThrownBy(() -> inShop(a, () -> products.get(tireOfB))).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> {
            stock.receive(tireOfB, 5, null, null, a.ownerId());
            return null;
        })).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> stock.adjustTo(tireOfB, 0, "Kaçak", a.ownerId())))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(a, () -> stock.history(tireOfB, 10))).isInstanceOf(NotFoundException.class);

        assertThat(inShop(a, () -> tires.find(tireOfB))).isEmpty();
        assertThat(inShop(a, () -> productRepository.findAll())).extracting(Product::getId).containsExactly(tireOfA);
        assertThat(inShop(a, () -> tireSpecRepository.findAll())).hasSize(1);
        assertThat(inShop(a, () -> movementRepository.findAll())).hasSize(1);
        assertThat(inShop(a, () -> movementRepository.sumQuantity(tireOfB))).isZero();
        assertThat(inShop(b, () -> products.get(tireOfB)).getQuantity()).isEqualTo(7);
    }

    @Test
    void withoutShopContext_nothingIsVisible_evenToPlatform() {
        assertThat(productRepository.findAll()).isEmpty();
        assertThat(tireSpecRepository.findAll()).isEmpty();
        assertThat(movementRepository.findAll()).isEmpty();
        assertThat(TenantContext.callAsPlatform(() -> productRepository.findAll())).isEmpty();
        assertThat(TenantContext.callAsPlatform(() -> movementRepository.findAll())).isEmpty();

        for (String table : new String[] { "product", "tire_spec", "stock_movement" }) {
            assertThat(count(table)).as(table).isZero();
            Long seenByPlatform = TenantContext.callAsPlatform(() -> transaction.execute(s -> count(table)));
            assertThat(seenByPlatform).as(table).isZero();
        }
    }

    @Test
    void requestIdsOfOneShop_doNotAffectAnother() {
        // Aynı istek kimliği iki dükkânda da kullanılabilir; benzersizlik dükkân içindedir.
        UUID requestId = UUID.randomUUID();

        Boolean inA = inShop(a, () -> stock.receive(tireOfA, 1, null, null, a.ownerId(), requestId));
        Boolean inB = inShop(b, () -> stock.receive(tireOfB, 1, null, null, b.ownerId(), requestId));

        assertThat(inA).isTrue();
        assertThat(inB).as("başka dükkânın istek kimliği bu dükkânın kaydını engellememeli").isTrue();
        assertThat(inShop(a, () -> products.get(tireOfA)).getQuantity()).isEqualTo(11);
        assertThat(inShop(b, () -> products.get(tireOfB)).getQuantity()).isEqualTo(8);
    }

    // --- Doğrudan veritabanı ---

    @Test
    void database_limitsRawSqlToTheCurrentShop() {
        for (String table : new String[] { "product", "tire_spec", "stock_movement" }) {
            Long seenByA = inShopTx(a, () -> count(table));
            assertThat(seenByA).as(table).isEqualTo(1);
        }

        Integer updated = inShopTx(a, () -> jdbc.sql("update product set name = 'Ele Geçirildi' where id = :id")
                .param("id", tireOfB).update());
        assertThat(updated).isZero();
        Integer updatedSpecs = inShopTx(a, () -> jdbc.sql("update tire_spec set width = 195 where product_id = :id")
                .param("id", tireOfB).update());
        assertThat(updatedSpecs).isZero();

        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into product (tenant_id, kind, name, name_search, sale_price_gross, vat_rate)
                values (:tenant, 'OTHER', 'Sızan', 'sizan', 1, 20)
                """).param("tenant", b.tenantId()).update()))
                .hasStackTraceContaining("row-level security");
    }

    @Test
    void database_refusesTireSpecForAnotherShopsProduct() {
        long plainProductOfB = fixtures.createOtherProduct(b, "B'nin ürünü", "10", 1);

        // Kendi dükkânım adına ama B'nin ürününe lastik bilgisi: bileşik yabancı anahtar reddeder.
        assertThatThrownBy(() -> inShopTx(a, () -> jdbc.sql("""
                insert into tire_spec (product_id, tenant_id, width, aspect_ratio, rim, season)
                values (:product, :tenant, 205, 55, 16, 'WINTER')
                """).param("product", plainProductOfB).param("tenant", a.tenantId()).update()))
                .hasStackTraceContaining("tire_spec_product_fkey");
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
