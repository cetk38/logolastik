package app.shop.tenant;

import java.util.Optional;

import app.shop.tenancy.DbScope;
import app.shop.tenancy.TenantContext;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantService {

    private final TenantRepository tenants;

    TenantService(TenantRepository tenants) {
        this.tenants = tenants;
    }

    /** Oturumdaki kullanıcının dükkânı. Dükkân bağlamı yoksa (ör. platform yöneticisi) boş. */
    @Transactional(readOnly = true)
    public Optional<CurrentShop> findCurrentShop() {
        if (!(TenantContext.current() instanceof DbScope.Tenant scope)) {
            return Optional.empty();
        }
        return tenants.findById(scope.tenantId())
                .map(tenant -> new CurrentShop(tenant.getId(), tenant.getName()));
    }

}
