package app.shop.tirehotel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import app.shop.common.NotFoundException;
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

/** Emanet alma, düzeltme, teslim ve arama; veritabanının koruduğu kurallar. */
class TireStorageServiceTest extends IntegrationTest {

    @Autowired
    TireStorageService storages;

    @Autowired
    TireStorageRepository repository;

    @Autowired
    Fixtures fixtures;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    Shop shop;
    /** Hasan Öztürk, aracı 34 ABC 123. */
    long hasan;
    long hasansCar;

    @BeforeEach
    void shopWithCustomer() {
        shop = fixtures.createShop();
        hasan = fixtures.createCustomer(shop, "Hasan Öztürk", "0532 111 22 33");
        hasansCar = fixtures.createVehicle(shop, hasan, "34 abc 123");
    }

    // --- Emanet alma ---

    @Test
    void checkIn_writesTheSetWithANumberAndAnUnguessableLabelToken() {
        UUID requestId = UUID.randomUUID();
        StorageData data = new StorageData("A-12", "205/55 R16", "Michelin", Season.SUMMER, 4, true,
                new BigDecimal("6.5"), "Sağ ön jantta çizik");

        TireStorageService.Created created = inShop(() -> storages.checkIn(hasan, hasansCar, data, requestId,
                shop.staffId()));

        assertThat(created.duplicate()).isFalse();
        TireStorage storage = inShop(() -> storages.get(created.storageId()));
        assertThat(storage.getStorageNo()).isEqualTo(1);
        assertThat(storage.getCustomerId()).isEqualTo(hasan);
        assertThat(storage.getVehicleId()).isEqualTo(hasansCar);
        assertThat(storage.getShelfCode()).isEqualTo("A-12");
        assertThat(storage.getTireSize()).isEqualTo("205/55 R16");
        assertThat(storage.getBrand()).isEqualTo("Michelin");
        assertThat(storage.getSeason()).isEqualTo(Season.SUMMER);
        assertThat(storage.getQuantity()).isEqualTo(4);
        assertThat(storage.isWithRims()).isTrue();
        assertThat(storage.getTreadDepthMm()).isEqualByComparingTo("6.5");
        assertThat(storage.getNote()).isEqualTo("Sağ ön jantta çizik");
        assertThat(storage.getStatus()).isEqualTo(StorageStatus.STORED);
        assertThat(storage.getCheckedInAt()).isNotNull();
        assertThat(storage.getCheckedOutAt()).isNull();
        assertThat(storage.getCreatedBy()).isEqualTo(shop.staffId());
        assertThat(storage.getRequestId()).isEqualTo(requestId);
        assertThat(storage.getTenantId()).isEqualTo(shop.tenantId());
        assertThat(storage.getLabelToken()).matches("[A-Za-z0-9_-]{22}");
    }

    @Test
    void storageNumbers_areSequentialPerShop_andLabelTokensDiffer() {
        Set<String> tokens = new HashSet<>();
        for (int expected = 1; expected <= 3; expected++) {
            long id = fixtures.createStorage(shop, hasan, hasansCar, "A-" + expected);
            TireStorage storage = inShop(() -> storages.get(id));
            assertThat(storage.getStorageNo()).isEqualTo(expected);
            tokens.add(storage.getLabelToken());
        }
        assertThat(tokens).hasSize(3);

        // Satış numarasıyla aynı sayaç tablosunu kullanır ama ayrı sırayı izler; başka dükkân 1'den başlar.
        Shop other = fixtures.createShop();
        long otherCustomer = fixtures.createCustomer(other, "Başka Müşteri");
        long otherCar = fixtures.createVehicle(other, otherCustomer, "06 xyz 06");
        long otherId = fixtures.createStorage(other, otherCustomer, otherCar, "B-1");
        assertThat(TenantContext.callAsTenant(other.tenantId(), () -> storages.get(otherId)).getStorageNo()).isEqualTo(1);
    }

    @Test
    void sameRequestSentTwice_writesOneSet() {
        UUID requestId = UUID.randomUUID();
        StorageData data = data("A-1");

        TireStorageService.Created first = inShop(() -> storages.checkIn(hasan, hasansCar, data, requestId, shop.staffId()));
        TireStorageService.Created second = inShop(() -> storages.checkIn(hasan, hasansCar, data, requestId, shop.staffId()));

        assertThat(second.duplicate()).isTrue();
        assertThat(second.storageId()).isEqualTo(first.storageId());
        assertThat(inShop(() -> repository.count())).isEqualTo(1);
        assertThat(inShop(() -> storages.findByRequestId(requestId))).contains(first.storageId());
    }

    @Test
    void checkIn_needsTheCustomersOwnVehicle() {
        long other = fixtures.createCustomer(shop, "Başka Müşteri");
        long othersCar = fixtures.createVehicle(shop, other, "35 dd 35");

        assertThatThrownBy(() -> inShop(() -> storages.checkIn(hasan, othersCar, data("A-1"), null, shop.staffId())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> inShop(() -> storages.checkIn(hasan, 999_999_999L, data("A-1"), null, shop.staffId())))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> inShop(() -> storages.checkIn(999_999_999L, hasansCar, data("A-1"), null, shop.staffId())))
                .isInstanceOf(NotFoundException.class);

        assertThat(inShop(() -> repository.count())).isZero();
    }

    // --- Düzeltme ve teslim ---

    @Test
    void storedSet_canBeCorrected_butCustomerVehicleAndLabelStay() {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-1");
        String token = inShop(() -> storages.get(id)).getLabelToken();

        inShop(() -> {
            storages.update(id, new StorageData("C-7", "215/60 R17", null, Season.ALL_SEASON, 2, true,
                    new BigDecimal("3.0"), "Rafı değişti"));
            return null;
        });

        TireStorage storage = inShop(() -> storages.get(id));
        assertThat(storage.getShelfCode()).isEqualTo("C-7");
        assertThat(storage.getTireSize()).isEqualTo("215/60 R17");
        assertThat(storage.getBrand()).isNull();
        assertThat(storage.getSeason()).isEqualTo(Season.ALL_SEASON);
        assertThat(storage.getQuantity()).isEqualTo(2);
        assertThat(storage.getNote()).isEqualTo("Rafı değişti");
        assertThat(storage.getLabelToken()).isEqualTo(token);
        assertThat(storage.getCustomerId()).isEqualTo(hasan);
        assertThat(storage.getStorageNo()).isEqualTo(1);
    }

    @Test
    void checkOut_isFinal_andHappensOnce() {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-1");

        assertThat(inShop(() -> storages.checkOut(id, shop.ownerId()))).isTrue();
        assertThat(inShop(() -> storages.checkOut(id, shop.staffId()))).isFalse();

        TireStorage storage = inShop(() -> storages.get(id));
        assertThat(storage.getStatus()).isEqualTo(StorageStatus.RETURNED);
        assertThat(storage.getReturnedBy()).isEqualTo(shop.ownerId());
        assertThat(storage.getCheckedOutAt()).isNotNull();
        assertThatThrownBy(() -> inShop(() -> {
            storages.update(id, data("B-2"));
            return null;
        })).isInstanceOf(IllegalStateException.class);
        assertThat(inShop(() -> storages.get(id)).getShelfCode()).isEqualTo("A-1");
    }

    // --- Arama ---

    @Test
    void search_findsByPlateCustomerNameOrShelf_inTheRightTab() {
        long zeynep = fixtures.createCustomer(shop, "Zeynep Çağlar");
        long zeynepsCar = fixtures.createVehicle(shop, zeynep, "06 zc 600");
        long first = fixtures.createStorage(shop, hasan, hasansCar, "A-12");
        long second = fixtures.createStorage(shop, zeynep, zeynepsCar, "B-3");
        long returned = fixtures.createStorage(shop, hasan, hasansCar, "C-1");
        fixtures.returnStorage(shop, returned);

        assertThat(search(StorageStatus.STORED, "")).containsExactly(second, first);
        assertThat(search(StorageStatus.STORED, "34 abc")).containsExactly(first);
        assertThat(search(StorageStatus.STORED, "caglar")).containsExactly(second);
        assertThat(search(StorageStatus.STORED, "ZEYNEP")).containsExactly(second);
        assertThat(search(StorageStatus.STORED, "a-12")).containsExactly(first);
        assertThat(search(StorageStatus.STORED, "b")).contains(second);
        assertThat(search(StorageStatus.STORED, "bulunmaz")).isEmpty();
        assertThat(search(StorageStatus.STORED, "%")).isEmpty();
        assertThat(search(StorageStatus.RETURNED, "")).containsExactly(returned);
        assertThat(search(StorageStatus.RETURNED, "c-1")).containsExactly(returned);
        assertThat(search(StorageStatus.RETURNED, "B-3")).isEmpty();
    }

    @Test
    void storedForCustomer_andStoredOnShelf_leaveReturnedSetsOut() {
        long stored = fixtures.createStorage(shop, hasan, hasansCar, "A-1");
        long returned = fixtures.createStorage(shop, hasan, hasansCar, "A-1");
        fixtures.returnStorage(shop, returned);

        assertThat(inShop(() -> storages.storedForCustomer(hasan))).extracting(TireStorage::getId).containsExactly(stored);
        assertThat(inShop(() -> storages.storedOnShelf("A-1"))).extracting(TireStorage::getId).containsExactly(stored);
        assertThat(inShop(() -> storages.storedOnShelf("A-2"))).isEmpty();
    }

    @Test
    void labelToken_findsTheRecord_onlyInItsShop() {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-1");
        String token = inShop(() -> storages.get(id)).getLabelToken();

        assertThat(inShop(() -> storages.findByLabelToken(token))).map(TireStorage::getId).contains(id);
        assertThat(inShop(() -> storages.findByLabelToken("bilinmeyenkimlik0000000"))).isEmpty();
        Shop other = fixtures.createShop();
        assertThat(TenantContext.callAsTenant(other.tenantId(), () -> storages.findByLabelToken(token))).isEmpty();
    }

    // --- Raf kodu ---

    @Test
    void shelfCodes_areNormalized_andValidated() {
        assertThat(ShelfCodes.normalize("  a-12 ")).contains("A-12");
        assertThat(ShelfCodes.normalize("raf   3 / üst")).contains("RAF 3 / ÜST");
        assertThat(ShelfCodes.normalize("iç.2")).contains("İÇ.2");
        assertThat(ShelfCodes.normalize("")).isEmpty();
        assertThat(ShelfCodes.normalize(null)).isEmpty();
        assertThat(ShelfCodes.normalize("A_12")).isEmpty();
        assertThat(ShelfCodes.normalize("<b>")).isEmpty();
        assertThat(ShelfCodes.normalize("x".repeat(21))).isEmpty();
        assertThat(ShelfCodes.normalize("x".repeat(20))).isPresent();
        // Büyük harfe çevrilince uzayan harfler (ß -> SS) sütunu taşırmaz.
        assertThat(ShelfCodes.normalize("ß".repeat(11))).isEmpty();
        assertThat(ShelfCodes.normalize("ß".repeat(10))).contains("SS".repeat(10));
    }

    // --- Veritabanı ---

    @Test
    void database_protectsReturnedSets_andIdentityColumns() {
        long id = fixtures.createStorage(shop, hasan, hasansCar, "A-1");

        for (String statement : new String[] {
                "update tire_storage set customer_id = customer_id where id = :id",
                "update tire_storage set vehicle_id = vehicle_id where id = :id",
                "update tire_storage set label_token = label_token where id = :id",
                "update tire_storage set storage_no = 99 where id = :id",
                "update tire_storage set checked_in_at = now() where id = :id",
                "delete from tire_storage where id = :id" }) {
            assertThatThrownBy(() -> inShopTx(() -> jdbc.sql(statement).param("id", id).update()))
                    .as(statement).hasStackTraceContaining("permission denied");
        }
        assertThatThrownBy(() -> inShopTx(() -> jdbc.sql("update tire_storage set status = 'RETURNED' where id = :id")
                .param("id", id).update())).hasStackTraceContaining("tire_storage_return_check");

        fixtures.returnStorage(shop, id);
        for (String statement : new String[] {
                "update tire_storage set shelf_code = 'Z-9' where id = :id",
                "update tire_storage set status = 'STORED', checked_out_at = null, returned_by = null where id = :id" }) {
            assertThatThrownBy(() -> inShopTx(() -> jdbc.sql(statement).param("id", id).update()))
                    .as(statement).hasStackTraceContaining("Teslim edilen emanet değiştirilemez");
        }
    }

    // --- Yardımcılar ---

    private static StorageData data(String shelfCode) {
        return new StorageData(shelfCode, "205/55 R16", null, Season.WINTER, 4, false, null, null);
    }

    private List<Long> search(StorageStatus status, String query) {
        return inShop(() -> storages.search(status, query, 50)).stream().map(TireStorage::getId).toList();
    }

    private <T> T inShop(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), action);
    }

    private <T> T inShopTx(Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
