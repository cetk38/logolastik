package app.shop.tenancy;

import java.util.Map;

import org.hibernate.cfg.AvailableSettings;
import org.hibernate.context.spi.CurrentTenantIdentifierResolver;

import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.stereotype.Component;

/**
 * Hibernate'e geçerli dükkânı bildirir; {@link TenantOwnedEntity} süzgeci bunu kullanır.
 * Dükkân bağlamı yoksa hiçbir kayıtla eşleşmeyen bir değer döner: sorgular boş gelir,
 * kayıt eklemek veritabanında reddedilir.
 */
@Component
class HibernateTenantResolver implements CurrentTenantIdentifierResolver<Long>, HibernatePropertiesCustomizer {

    /** Kimlikler 1'den başlar; 0 hiçbir dükkânla eşleşmez. */
    static final Long NO_TENANT = 0L;

    @Override
    public Long resolveCurrentTenantIdentifier() {
        return TenantContext.current() instanceof DbScope.Tenant tenant ? tenant.tenantId() : NO_TENANT;
    }

    @Override
    public boolean validateExistingCurrentSessions() {
        return true;
    }

    @Override
    public void customize(Map<String, Object> hibernateProperties) {
        hibernateProperties.put(AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER, this);
    }

}
