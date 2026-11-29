package app.shop.tenant;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import app.shop.common.NotFoundException;
import app.shop.tenancy.DbScope;
import app.shop.tenancy.TenantContext;

import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantService {

    /** Abonelik günleri İstanbul saatine göredir. */
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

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
                .map(tenant -> new CurrentShop(tenant.getId(), tenant.getName(), tenant.isReadOnly(today()),
                        tenant.getStatus() == TenantStatus.SUSPENDED, tenant.getSubscriptionEndsOn()));
    }

    // --- Platform yönetimi (platform bağlamında çağrılır; RLS yalnızca orada bütün dükkânları gösterir) ---

    /** Bütün dükkânlar, ada göre. */
    @Transactional(readOnly = true)
    public List<Tenant> listAll() {
        return tenants.findAll(Sort.by("name", "id"));
    }

    /** @throws NotFoundException dükkân yoksa ya da görülemiyorsa */
    @Transactional(readOnly = true)
    public Tenant get(long id) {
        return tenants.findById(id).orElseThrow(NotFoundException::new);
    }

    @Transactional
    public Tenant open(String name, String phone, String city, LocalDate subscriptionEndsOn) {
        return tenants.save(new Tenant(name, phone, city, subscriptionEndsOn));
    }

    /** Abonelik bitiş gününü değiştirir (bitiş günü dahil kullanılır). */
    @Transactional
    public void changeSubscriptionEnd(long id, LocalDate subscriptionEndsOn) {
        get(id).setSubscriptionEndsOn(subscriptionEndsOn);
    }

    /** Askıya alır ya da yeniden etkinleştirir; askıdaki dükkân salt okunurdur, veri silinmez. */
    @Transactional
    public void setStatus(long id, TenantStatus status) {
        get(id).setStatus(status);
    }

    /** İstanbul saatiyle bugün. */
    public static LocalDate today() {
        return LocalDate.now(ISTANBUL);
    }

}
