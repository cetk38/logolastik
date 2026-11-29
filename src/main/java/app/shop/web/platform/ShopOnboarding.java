package app.shop.web.platform;

import java.time.LocalDate;

import app.shop.auth.Role;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantService;
import app.shop.user.UserService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Yeni dükkân ve sahibi tek işlemde açılır: sahip açılamazsa (ör. telefon kullanılıyor)
 * dükkân da açılmaz. Platform bağlamında çağrılır.
 */
@Service
public class ShopOnboarding {

    private final TenantService tenants;
    private final UserService users;

    ShopOnboarding(TenantService tenants, UserService users) {
        this.tenants = tenants;
        this.users = users;
    }

    /**
     * @param phone dükkânın telefonu (saklama biçiminde) ya da {@code null}
     * @param ownerPhone sahibin giriş telefonu (5XXXXXXXXX)
     * @throws org.springframework.dao.DataIntegrityViolationException sahibin telefonu başka bir
     *         hesapta kullanılıyorsa
     */
    @Transactional
    public Opened open(String name, String phone, String city, LocalDate subscriptionEndsOn, String ownerName,
            String ownerPhone) {
        Tenant tenant = tenants.open(name, phone, city, subscriptionEndsOn);
        UserService.Issued owner = users.create(tenant.getId(), ownerName, ownerPhone, Role.OWNER);
        return new Opened(tenant.getId(), owner);
    }

    /** @param owner sahibin hesabı ve geçici parolası (bir kez gösterilir) */
    public record Opened(long tenantId, UserService.Issued owner) {
    }

}
