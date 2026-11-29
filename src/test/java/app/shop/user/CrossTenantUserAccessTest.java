package app.shop.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.function.Supplier;

import app.shop.auth.Role;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.tenancy.TenantContext;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantRepository;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** A dükkânının kullanıcısı B dükkânının kullanıcı ve dükkân kaydını göremez, değiştiremez. */
class CrossTenantUserAccessTest extends IntegrationTest {

    @Autowired
    AppUserRepository users;

    @Autowired
    TenantRepository tenants;

    @Autowired
    EntityManager entityManager;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    Fixtures fixtures;

    @Test
    void shopA_cannotSeeShopBsUsersOrTenant() {
        Shop a = fixtures.createShop();
        Shop b = fixtures.createShop();

        inTenant(a, () -> {
            assertThat(users.findById(b.ownerId())).isEmpty();
            assertThat(users.findByPhone(b.ownerPhone())).isEmpty();
            assertThat(users.existsByPhone(b.staffPhone())).isFalse();
            assertThat(tenants.findById(b.tenantId())).isEmpty();

            assertThat(users.findAll()).extracting(AppUser::getId)
                    .containsExactlyInAnyOrder(a.ownerId(), a.staffId());
            assertThat(tenants.findAll()).extracting(Tenant::getId).containsExactly(a.tenantId());
            return null;
        });
    }

    @Test
    void shopA_cannotModifyShopBsUser() {
        Shop a = fixtures.createShop();
        Shop b = fixtures.createShop();

        int updated = inTenant(a, () -> entityManager
                .createQuery("update AppUser u set u.active = false where u.id = :id")
                .setParameter("id", b.staffId())
                .executeUpdate());

        assertThat(updated).isZero();
        assertThat(inTenant(b, () -> users.findById(b.staffId()).orElseThrow().isActive())).isTrue();
    }

    @Test
    void shopA_cannotCreateUserInShopB() {
        Shop a = fixtures.createShop();
        Shop b = fixtures.createShop();

        assertThatThrownBy(() -> inTenant(a, () -> users.saveAndFlush(
                new AppUser(b.tenantId(), "Sızan Kullanıcı", fixtures.nextPhone(), "x", Role.STAFF))))
                .hasStackTraceContaining("row-level security");

        assertThat(inTenant(b, () -> users.count())).isEqualTo(2);
    }

    @Test
    void shopA_canSeeAndModifyItsOwnUser() {
        Shop a = fixtures.createShop();

        inTenant(a, () -> {
            users.findById(a.staffId()).orElseThrow().setFullName("Yeni Ad");
            return null;
        });

        assertThat(inTenant(a, () -> users.findById(a.staffId()).orElseThrow().getFullName())).isEqualTo("Yeni Ad");
    }

    private <T> T inTenant(Shop shop, Supplier<T> action) {
        return TenantContext.callAsTenant(shop.tenantId(), () -> transaction.execute(status -> action.get()));
    }

}
