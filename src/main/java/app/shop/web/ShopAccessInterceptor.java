package app.shop.web;

import java.util.Set;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;
import app.shop.tenant.CurrentShop;
import app.shop.tenant.TenantService;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Her istekte, oturum açmış kullanıcı için iki kuralı sunucuda uygular:
 *
 * <ol>
 * <li>Pasife alınan kullanıcının açık oturumu kapanır (giriş zaten engellidir; bu, girişten
 * sonra pasife alınanı kapsar).</li>
 * <li>Dükkân salt okunursa (askıda ya da abonelik süresi geçmiş) kayıt istekleri (GET, HEAD,
 * OPTIONS dışındaki her şey) reddedilir; görüntüleme serbesttir. Düğmeyi pasif göstermek
 * yalnızca arayüz kolaylığıdır, engel buradadır.</li>
 * </ol>
 *
 * <p>Giriş ve çıkış güvenlik süzgecinde işlendiği için buraya gelmez; çıkış her durumda çalışır.
 */
@Component
class ShopAccessInterceptor implements HandlerInterceptor {

    /** Salt okunur dükkânda da yazılabilen adresler: kullanıcının kendi parolası iş kaydı değildir. */
    private static final Set<String> ALLOWED_WHEN_READ_ONLY = Set.of("/parola");

    private static final Set<String> SAFE_METHODS = Set.of(HttpMethod.GET.name(), HttpMethod.HEAD.name(),
            HttpMethod.OPTIONS.name());

    private final AppUserRepository users;
    private final TenantService tenants;

    ShopAccessInterceptor(AppUserRepository users, TenantService tenants) {
        this.users = users;
        this.tenants = tenants;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AppUserPrincipal principal)) {
            return true;
        }
        if (!users.findById(principal.id()).map(AppUser::isActive).orElse(false)) {
            endSession(request, response);
            return false;
        }
        boolean shopUser = principal.role() == Role.OWNER || principal.role() == Role.STAFF;
        if (shopUser && !SAFE_METHODS.contains(request.getMethod())
                && !ALLOWED_WHEN_READ_ONLY.contains(request.getRequestURI().substring(request.getContextPath().length()))
                && tenants.findCurrentShop().map(CurrentShop::readOnly).orElse(false)) {
            throw new ShopReadOnlyException();
        }
        return true;
    }

    /** Pasif kullanıcının oturumunu kapatır ve giriş sayfasına gönderir. */
    private static void endSession(HttpServletRequest request, HttpServletResponse response) throws Exception {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        String target = request.getContextPath() + "/giris?kapandi";
        if (Htmx.isHtmxRequest(request)) {
            response.setHeader("HX-Redirect", target);
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
        } else {
            response.sendRedirect(target);
        }
    }

}
