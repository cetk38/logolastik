package app.shop.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Veritabanı düzeyindeki kiracı ayrımı (RLS). Sorgular bilerek düz SQL'dir: uygulama
 * kodu süzgeci unutsa bile veritabanının satır göstermediğini kanıtlar.
 */
class RlsIsolationTest extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    Fixtures fixtures;

    @Test
    void withoutTenantContext_noRowsAreVisible() {
        fixtures.createShop();

        // İşlem içinde ama bağlam seçilmeden
        Long tenantsInTransaction = transaction.execute(status -> count("tenant"));
        Long usersInTransaction = transaction.execute(status -> count("app_user"));
        assertThat(tenantsInTransaction).isZero();
        assertThat(usersInTransaction).isZero();

        // İşlem dışında (otomatik commit)
        assertThat(count("tenant")).isZero();
        assertThat(count("app_user")).isZero();
    }

    @Test
    void tenantContext_seesOnlyItsOwnRows() {
        Shop a = fixtures.createShop();
        fixtures.createShop();

        List<Long> tenantIds = inTenant(a, () -> jdbc.sql("select id from tenant").query(Long.class).list());
        List<Long> userIds = inTenant(a, () -> jdbc.sql("select id from app_user").query(Long.class).list());

        assertThat(tenantIds).containsExactly(a.tenantId());
        assertThat(userIds).containsExactlyInAnyOrder(a.ownerId(), a.staffId());
    }

    @Test
    void tenantContext_cannotInsertUserIntoAnotherTenant() {
        Shop a = fixtures.createShop();
        Shop b = fixtures.createShop();

        assertThatThrownBy(() -> inTenant(a, () -> jdbc.sql("""
                insert into app_user (tenant_id, full_name, phone, password_hash, role)
                values (:tenantId, 'Sızan Kullanıcı', :phone, 'x', 'STAFF')
                """)
                .param("tenantId", b.tenantId())
                .param("phone", fixtures.nextPhone())
                .update()))
                .hasStackTraceContaining("row-level security");

        assertThat(inTenant(b, () -> count("app_user"))).isEqualTo(2);
    }

    @Test
    void tenantContext_cannotUpdateAnotherTenantsUser() {
        Shop a = fixtures.createShop();
        Shop b = fixtures.createShop();

        int updated = inTenant(a, () -> jdbc.sql("update app_user set full_name = 'Değiştirildi' where id = :id")
                .param("id", b.ownerId())
                .update());

        assertThat(updated).isZero();
        String name = inTenant(b, () -> jdbc.sql("select full_name from app_user where id = :id")
                .param("id", b.ownerId())
                .query(String.class)
                .single());
        assertThat(name).isNotEqualTo("Değiştirildi");
    }

    @Test
    void tenantContext_cannotMoveItsOwnUserToAnotherTenant() {
        Shop a = fixtures.createShop();
        Shop b = fixtures.createShop();

        assertThatThrownBy(() -> inTenant(a, () -> jdbc.sql("update app_user set tenant_id = :other where id = :id")
                .param("other", b.tenantId())
                .param("id", a.staffId())
                .update()))
                .hasStackTraceContaining("row-level security");
    }

    @Test
    void tenantContext_cannotCreateOrChangeTenants() {
        Shop a = fixtures.createShop();

        assertThatThrownBy(() -> inTenant(a, () -> jdbc.sql(
                "insert into tenant (name, subscription_ends_on) values ('Sahte Dükkân', current_date)").update()))
                .hasStackTraceContaining("row-level security");

        // Dükkân kendi satırını görür ama değiştiremez (abonelik tarihi gibi alanlar platformundur).
        int updated = inTenant(a, () -> jdbc.sql("update tenant set subscription_ends_on = '2099-01-01' where id = :id")
                .param("id", a.tenantId())
                .update());
        assertThat(updated).isZero();
    }

    @Test
    void platformContext_seesAllTenantsAndUsers() {
        Shop a = fixtures.createShop();
        Shop b = fixtures.createShop();

        List<Long> tenantIds = TenantContext.callAsPlatform(() -> transaction
                .execute(status -> jdbc.sql("select id from tenant").query(Long.class).list()));
        List<Long> userIds = TenantContext.callAsPlatform(() -> transaction
                .execute(status -> jdbc.sql("select id from app_user").query(Long.class).list()));

        assertThat(tenantIds).contains(a.tenantId(), b.tenantId());
        assertThat(userIds).contains(a.ownerId(), a.staffId(), b.ownerId(), b.staffId());
    }

    @Test
    void contextDoesNotLeakToLaterUseOfTheSameConnection() {
        Shop a = fixtures.createShop();

        int pid = inTenant(a, () -> {
            assertThat(count("app_user")).isEqualTo(2);
            return backendPid();
        });

        // Havuz aynı bağlantıyı geri verir; önceki işlemin bağlamı onunla gelmemeli.
        Set<Integer> laterPids = new HashSet<>();
        for (int i = 0; i < 10; i++) {
            // İşlem dışında: bağlamı yeniden kuran kimse yok, yalnızca is_local koruyor.
            laterPids.add(backendPid());
            assertThat(jdbc.sql("select coalesce(current_setting('app.tenant_id', true), '')")
                    .query(String.class).single()).isEmpty();
            assertThat(count("app_user")).isZero();

            // Bağlamsız yeni işlem
            transaction.executeWithoutResult(status -> {
                laterPids.add(backendPid());
                assertThat(count("app_user")).isZero();
            });
        }
        assertThat(laterPids).as("sınama aynı veritabanı bağlantısını yeniden kullanmış olmalı").contains(pid);
    }

    private <T> T inTenant(Shop shop, java.util.function.Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

    private long count(String table) {
        return jdbc.sql("select count(*) from " + table).query(Long.class).single();
    }

    private int backendPid() {
        return jdbc.sql("select pg_backend_pid()").query(Integer.class).single();
    }

}
