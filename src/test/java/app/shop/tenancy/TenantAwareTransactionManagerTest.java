package app.shop.tenancy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;
import app.shop.support.IntegrationTest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** İşlem başlarken bağlamın veritabanı ayarlarına doğru yazıldığını denetler. */
class TenantAwareTransactionManagerTest extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;

    @Autowired
    TransactionTemplate transaction;

    @Autowired
    PlatformTransactionManager transactionManager;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void applicationUsesTheTenantAwareTransactionManager() {
        assertThat(transactionManager).isInstanceOf(TenantAwareTransactionManager.class);
    }

    @Test
    void tenantScope_setsTenantIdForTheTransaction() {
        Settings settings = TenantContext.callAsTenant(42, () -> transaction.execute(status -> settings()));

        assertThat(settings).isEqualTo(new Settings("42", ""));
    }

    @Test
    void platformScope_setsPlatformFlagWithoutTenant() {
        Settings settings = TenantContext.callAsPlatform(() -> transaction.execute(status -> settings()));

        assertThat(settings).isEqualTo(new Settings("", "true"));
    }

    @Test
    void noScope_leavesBothSettingsEmpty() {
        Settings settings = transaction.execute(status -> settings());

        assertThat(settings).isEqualTo(new Settings("", ""));
    }

    @Test
    void readOnlyTransaction_alsoGetsTheScope() {
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);

        Settings settings = TenantContext.callAsTenant(7, () -> readOnly.execute(status -> settings()));

        assertThat(settings).isEqualTo(new Settings("7", ""));
    }

    @Test
    void newInnerTransaction_alsoGetsTheScope() {
        TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        Settings inner = TenantContext.callAsTenant(9,
                () -> transaction.execute(outer -> requiresNew.execute(status -> settings())));

        assertThat(inner).isEqualTo(new Settings("9", ""));
    }

    @Test
    void loggedInShopUser_determinesTenantScope() {
        logIn(new AppUserPrincipal(1, 77L, "Usta", "5000000000", null, Role.STAFF));

        Settings settings = transaction.execute(status -> settings());

        assertThat(settings).isEqualTo(new Settings("77", ""));
    }

    @Test
    void loggedInPlatformAdmin_determinesPlatformScope() {
        logIn(new AppUserPrincipal(1, null, "Yönetici", "5000000000", null, Role.PLATFORM_ADMIN));

        Settings settings = transaction.execute(status -> settings());

        assertThat(settings).isEqualTo(new Settings("", "true"));
    }

    @Test
    void scopeCannotBeChangedInsideARunningTransaction() {
        assertThatThrownBy(() -> transaction.executeWithoutResult(
                status -> TenantContext.runAsTenant(1, () -> { })))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("işlem başlamadan önce");
    }

    private void logIn(AppUserPrincipal principal) {
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
    }

    private Settings settings() {
        return jdbc.sql("""
                select coalesce(current_setting('app.tenant_id', true), '') as tenant_id,
                       coalesce(current_setting('app.platform', true), '') as platform
                """)
                .query((rs, rowNum) -> new Settings(rs.getString("tenant_id"), rs.getString("platform")))
                .single();
    }

    private record Settings(String tenantId, String platform) {
    }

}
