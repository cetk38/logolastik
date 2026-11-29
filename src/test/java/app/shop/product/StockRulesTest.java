package app.shop.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.tenancy.TenantContext;
import app.shop.tire.Season;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Adım 2 kabul ölçütü: stok yalnızca hareketle değişir. Uygulama da veritabanı da
 * {@code product.quantity} değerinin hareket yazılmadan değişmesine izin vermez.
 */
class StockRulesTest extends IntegrationTest {

    @Autowired
    StockService stock;

    @Autowired
    ProductService products;

    @Autowired
    StockMovementRepository movements;

    @Autowired
    Fixtures fixtures;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop shop;
    long productId;

    @BeforeEach
    void productWithTenInStock() {
        shop = fixtures.createShop();
        productId = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
    }

    // --- Hareketle değişir ---

    @Test
    void quantityAlwaysEqualsTheSumOfMovements() {
        inShop(() -> {
            stock.receive(productId, 4, null, "Toptancıdan geldi", shop.ownerId());
            stock.adjustTo(productId, 12, "Sayımda 2 eksik çıktı", shop.ownerId());
            stock.receive(productId, 1, null, null, shop.staffId());
            return null;
        });

        assertThat(quantity()).isEqualTo(13);
        assertThat(inShop(() -> movements.sumQuantity(productId))).isEqualTo(13);

        List<StockMovement> history = inShop(() -> stock.history(productId, 10));
        assertThat(history).extracting(StockMovement::getType).containsExactly(
                StockMovementType.PURCHASE, StockMovementType.ADJUSTMENT, StockMovementType.PURCHASE,
                StockMovementType.ADJUSTMENT);
        assertThat(history).extracting(StockMovement::getQuantity).containsExactly(1, -2, 4, 10);
        assertThat(history).extracting(StockMovement::getNote)
                .containsExactly(null, "Sayımda 2 eksik çıktı", "Toptancıdan geldi", StockService.OPENING_NOTE);
        assertThat(history).extracting(StockMovement::getCreatedBy)
                .containsExactly(shop.staffId(), shop.ownerId(), shop.ownerId(), shop.ownerId());
        assertThat(history).allSatisfy(movement -> {
            assertThat(movement.getTenantId()).isEqualTo(shop.tenantId());
            assertThat(movement.getCreatedAt()).isNotNull();
        });
    }

    @Test
    void newProductWithoutOpeningStock_hasNoMovement() {
        long empty = fixtures.createOtherProduct(shop, "Subap", "25", 0);

        assertThat(inShop(() -> products.get(empty).getQuantity())).isZero();
        assertThat(inShop(() -> stock.history(empty, 10))).isEmpty();
    }

    @Test
    void entryWithUnitCost_recordsTheCost_andUpdatesLastPurchasePrice() {
        inShop(() -> {
            stock.receive(productId, 4, new BigDecimal("2700.50"), null, shop.ownerId());
            return null;
        });

        Product product = inShop(() -> products.get(productId));
        assertThat(product.getPurchasePriceGross()).isEqualByComparingTo("2700.50");
        assertThat(product.getQuantity()).isEqualTo(14);
        assertThat(inShop(() -> stock.history(productId, 1)).get(0).getUnitCostGross()).isEqualByComparingTo("2700.50");

        // Fiyatsız giriş son alış fiyatını silmez.
        inShop(() -> {
            stock.receive(productId, 1, null, null, shop.staffId());
            return null;
        });
        assertThat(inShop(() -> products.get(productId)).getPurchasePriceGross()).isEqualByComparingTo("2700.50");
    }

    @Test
    void adjustment_bringsStockToTheCountedQuantity() {
        assertThat(inShop(() -> stock.adjustTo(productId, 7, "Sayım", shop.ownerId()))).isEqualTo(-3);
        assertThat(quantity()).isEqualTo(7);

        assertThat(inShop(() -> stock.adjustTo(productId, 15, "Depoda bulundu", shop.ownerId()))).isEqualTo(8);
        assertThat(quantity()).isEqualTo(15);
    }

    @Test
    void adjustmentToTheSameQuantity_writesNoMovement() {
        assertThat(inShop(() -> stock.adjustTo(productId, 10, "Sayım aynı çıktı", shop.ownerId()))).isZero();

        assertThat(inShop(() -> stock.history(productId, 10))).hasSize(1);
        assertThat(quantity()).isEqualTo(10);
    }

    @Test
    void invalidRequests_areRefused_andChangeNothing() {
        assertThatThrownBy(() -> inShop(() -> stock.adjustTo(productId, 5, "  ", shop.ownerId())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("neden");
        assertThatThrownBy(() -> inShop(() -> stock.adjustTo(productId, 5, null, shop.ownerId())))
                .isInstanceOf(IllegalArgumentException.class);
        for (int quantity : new int[] { 0, -3 }) {
            assertThatThrownBy(() -> inShop(() -> {
                stock.receive(productId, quantity, null, null, shop.ownerId());
                return null;
            })).isInstanceOf(IllegalArgumentException.class);
        }

        assertThat(quantity()).isEqualTo(10);
        assertThat(inShop(() -> stock.history(productId, 10))).hasSize(1);
    }

    // --- Veritabanı doğrudan değişikliği reddeder ---

    @Test
    void database_refusesToChangeQuantityDirectly() {
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("update product set quantity = 99 where id = :id")
                .param("id", productId).update()))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("update product set quantity = quantity + 1").update()))
                .hasStackTraceContaining("permission denied");

        assertThat(quantity()).isEqualTo(10);
    }

    @Test
    void database_refusesToCreateAProductWithStock() {
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("""
                insert into product (tenant_id, kind, name, name_search, sale_price_gross, vat_rate, quantity)
                values (:tenant, 'OTHER', 'Hazır stoklu', 'hazir stoklu', 10, 20, 50)
                """).param("tenant", shop.tenantId()).update()))
                .hasStackTraceContaining("permission denied");
    }

    @Test
    void database_refusesToChangeOrDeleteMovements() {
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("update stock_movement set quantity = 1").update()))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("delete from stock_movement").update()))
                .hasStackTraceContaining("permission denied");
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("delete from product").update()))
                .hasStackTraceContaining("permission denied");

        assertThat(inShop(() -> stock.history(productId, 10))).hasSize(1);
    }

    @Test
    void database_updatesQuantityForEveryMovement_andAllowsNegativeStock() {
        // Stok yetmese de satış engellenmez; adet eksiye düşebilir. Satış hareketi satışa bağlı
        // olmak zorunda olduğundan (V6) burada düzeltme hareketiyle sınanır; satışla eksiye
        // düşme SaleServiceTest'te sınanır.
        inShopTx(() -> jdbc.sql("""
                insert into stock_movement (tenant_id, product_id, type, quantity, created_by)
                values (:tenant, :product, 'ADJUSTMENT', -13, :user)
                """).param("tenant", shop.tenantId()).param("product", productId).param("user", shop.staffId())
                .update());

        assertThat(quantity()).isEqualTo(-3);
        assertThat(inShop(() -> movements.sumQuantity(productId))).isEqualTo(-3);
    }

    @Test
    void database_refusesMovementsWithZeroQuantityOrUnknownType() {
        assertThatThrownBy(() -> rawMovement(shop.tenantId(), productId, "PURCHASE", 0, shop.ownerId()))
                .hasStackTraceContaining("stock_movement_quantity_check");
        assertThatThrownBy(() -> rawMovement(shop.tenantId(), productId, "GIFT", 1, shop.ownerId()))
                .hasStackTraceContaining("stock_movement_type_check");

        assertThat(quantity()).isEqualTo(10);
    }

    // --- Hizmette stok tutulmaz ---

    @Test
    void service_hasNoStock() {
        long service = fixtures.createService(shop, "Balans ayarı", "150");

        assertThatThrownBy(() -> inShop(() -> {
            stock.receive(service, 1, null, null, shop.ownerId());
            return null;
        })).isInstanceOf(StockNotTrackedException.class);
        assertThatThrownBy(() -> inShop(() -> stock.adjustTo(service, 0, "Sayım", shop.ownerId())))
                .isInstanceOf(StockNotTrackedException.class);
        // Veritabanı da reddeder.
        assertThatThrownBy(() -> rawMovement(shop.tenantId(), service, "PURCHASE", 1, shop.ownerId()))
                .hasStackTraceContaining("stock is not tracked");

        assertThat(inShop(() -> products.get(service).getQuantity())).isZero();
    }

    // --- Aynı anda gelen işlemler ---

    @Test
    void concurrentEntries_areNotLost() throws Exception {
        int threads = 8;
        int entriesPerThread = 5;

        runConcurrently(threads, () -> {
            for (int i = 0; i < entriesPerThread; i++) {
                inShop(() -> {
                    stock.receive(productId, 1, null, null, shop.staffId());
                    return null;
                });
            }
        });

        assertThat(quantity()).isEqualTo(10 + threads * entriesPerThread);
        assertThat(inShop(() -> movements.sumQuantity(productId))).isEqualTo(10 + threads * entriesPerThread);
    }

    @Test
    void concurrentAdjustments_endAtTheCountedQuantity() throws Exception {
        // İki kişi aynı anda "rafta 25 var" derse fark iki kez uygulanmamalı.
        runConcurrently(6, () -> inShop(() -> stock.adjustTo(productId, 25, "Sayım", shop.ownerId())));

        assertThat(quantity()).isEqualTo(25);
        assertThat(inShop(() -> movements.sumQuantity(productId))).isEqualTo(25);
        assertThat(inShop(() -> stock.history(productId, 10))).hasSize(2);
    }

    // --- Tekrar koruması ---

    @Test
    void entryWithTheSameRequestId_isRecordedOnce() {
        UUID requestId = UUID.randomUUID();

        Boolean first = inShop(() -> stock.receive(productId, 4, null, null, shop.staffId(), requestId));
        Boolean second = inShop(() -> stock.receive(productId, 4, null, null, shop.staffId(), requestId));
        Boolean other = inShop(() -> stock.receive(productId, 4, null, null, shop.staffId(), UUID.randomUUID()));

        assertThat(first).isTrue();
        assertThat(second).as("aynı istek ikinci kez işlenmemeli").isFalse();
        assertThat(other).isTrue();
        assertThat(quantity()).isEqualTo(18);
        assertThat(inShop(() -> movements.sumQuantity(productId))).isEqualTo(18);
    }

    @Test
    void concurrentEntriesWithTheSameRequestId_areRecordedOnce() throws Exception {
        // Çift dokunuş: aynı form aynı anda iki (burada altı) kez gelir.
        UUID requestId = UUID.randomUUID();
        AtomicInteger recorded = new AtomicInteger();

        runConcurrently(6, () -> {
            if (inShop(() -> stock.receive(productId, 4, null, null, shop.staffId(), requestId))) {
                recorded.incrementAndGet();
            }
        });

        assertThat(recorded).hasValue(1);
        assertThat(quantity()).isEqualTo(14);
        assertThat(inShop(() -> stock.history(productId, 10))).hasSize(2);
    }

    @Test
    void database_refusesASecondMovementWithTheSameRequestId() {
        UUID requestId = UUID.randomUUID();
        inShop(() -> stock.receive(productId, 4, null, null, shop.staffId(), requestId));

        // Uygulamadaki ön denetim atlansa bile veritabanı kuralı ikinci kaydı reddeder.
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("""
                insert into stock_movement (tenant_id, product_id, type, quantity, created_by, request_id)
                values (:tenant, :product, 'PURCHASE', 4, :user, :request)
                """).param("tenant", shop.tenantId()).param("product", productId).param("user", shop.staffId())
                .param("request", requestId).update()))
                .hasStackTraceContaining("stock_movement_tenant_request_key");

        assertThat(quantity()).isEqualTo(14);
    }

    // --- Başka dükkân ---

    @Test
    void movementCannotPointToAnotherShopsProductOrUser() {
        Shop other = fixtures.createShop();
        long otherProduct = fixtures.createOtherProduct(other, "Başka dükkânın ürünü", "10", 5);

        // Kendi dükkânım adına ama başka dükkânın ürününe hareket
        assertThatThrownBy(() -> rawMovement(shop.tenantId(), otherProduct, "PURCHASE", 1, shop.ownerId()))
                .hasStackTraceContaining("stock_movement_product_fkey");
        // Hareketi yazan kullanıcı başka dükkândan
        assertThatThrownBy(() -> rawMovement(shop.tenantId(), productId, "PURCHASE", 1, other.ownerId()))
                .hasStackTraceContaining("stock_movement_created_by_fkey");
        // Başka dükkân adına hareket
        assertThatThrownBy(() -> rawMovement(other.tenantId(), otherProduct, "PURCHASE", 1, other.ownerId()))
                .hasStackTraceContaining("row-level security");

        assertThat(TenantContext.callAsTenant(other.tenantId(), () -> products.get(otherProduct).getQuantity()))
                .isEqualTo(5);
        assertThat(quantity()).isEqualTo(10);
    }

    // --- Yardımcılar ---

    private int quantity() {
        return inShop(() -> products.get(productId).getQuantity());
    }

    private Integer rawMovement(long tenantId, long product, String type, int quantity, long userId) {
        return inShopTx(() -> jdbc.sql("""
                insert into stock_movement (tenant_id, product_id, type, quantity, created_by)
                values (:tenant, :product, :type, :quantity, :user)
                """).param("tenant", tenantId).param("product", product).param("type", type)
                .param("quantity", quantity).param("user", userId).update());
    }

    /** Görevi verilen sayıda iş parçacığında, hepsi hazır olunca aynı anda başlatır. */
    private void runConcurrently(int threads, Runnable task) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    task.run();
                    return null;
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> result : results) {
                result.get(60, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
