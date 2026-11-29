package app.shop.tenancy;

import java.util.function.Supplier;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Geçerli veritabanı bağlamını belirler.
 *
 * <p>Bağlam oturumdaki kullanıcıdan gelir. Kullanıcının olmadığı yerlerde (başlangıç
 * verisi, testler) {@link #callAsTenant} ve {@link #callAsPlatform} ile açıkça seçilir.
 * Bağlam, işlem başlarken {@link TenantAwareTransactionManager} tarafından veritabanına
 * yazılır; bu yüzden işlem başladıktan sonra değiştirilemez.
 */
public final class TenantContext {

    private static final ScopedValue<DbScope> EXPLICIT = ScopedValue.newInstance();

    private TenantContext() {
    }

    public static DbScope current() {
        if (EXPLICIT.isBound()) {
            return EXPLICIT.get();
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof AppUserPrincipal user) {
            return user.role() == Role.PLATFORM_ADMIN ? DbScope.PLATFORM : new DbScope.Tenant(user.tenantId());
        }
        return DbScope.NONE;
    }

    public static <T> T callAsTenant(long tenantId, Supplier<T> action) {
        return callIn(new DbScope.Tenant(tenantId), action);
    }

    public static void runAsTenant(long tenantId, Runnable action) {
        callIn(new DbScope.Tenant(tenantId), asSupplier(action));
    }

    public static <T> T callAsPlatform(Supplier<T> action) {
        return callIn(DbScope.PLATFORM, action);
    }

    public static void runAsPlatform(Runnable action) {
        callIn(DbScope.PLATFORM, asSupplier(action));
    }

    private static <T> T callIn(DbScope scope, Supplier<T> action) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "Kiracı bağlamı işlem başlamadan önce seçilmelidir; süren bir işlemin bağlamı değiştirilemez");
        }
        return ScopedValue.where(EXPLICIT, scope).call(action::get);
    }

    private static Supplier<Void> asSupplier(Runnable action) {
        return () -> {
            action.run();
            return null;
        };
    }

}
