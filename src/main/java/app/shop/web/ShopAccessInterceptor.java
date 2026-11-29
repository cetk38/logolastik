package app.shop.web;

import java.time.Instant;
import java.util.Set;
import java.util.regex.Pattern;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.AuthSession;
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
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Her istekte, oturum açmış kullanıcı için iki kuralı sunucuda uygular:
 *
 * <ol>
 * <li>Pasife alınan kullanıcının ve parolası oturum açıldıktan sonra değişen kullanıcının açık
 * oturumu kapanır.</li>
 * <li>Dükkân salt okunursa (askıda ya da abonelik süresi geçmiş) kayıt istekleri (GET, HEAD,
 * OPTIONS dışındaki her şey) reddedilir; görüntüleme serbesttir. Düğmeyi pasif göstermek
 * yalnızca arayüz kolaylığıdır, engel buradadır.</li>
 * </ol>
 *
 * <p>Giriş ve çıkış güvenlik süzgecinde işlendiği için buraya gelmez; çıkış her durumda çalışır.
 */
@Component
class ShopAccessInterceptor implements HandlerInterceptor {

    /**
     * Salt okunur dükkânda da yazılabilen adresler. Kullanıcının kendi parolası iş kaydı değildir;
     * ayrılan çalışanı pasife almak da bir güvenlik işlemidir (yoksa abonelik yenilenene kadar
     * dükkânın verisini görmeye devam eder).
     */
    private static final Pattern ALLOWED_WHEN_READ_ONLY = Pattern.compile("/parola|/calisanlar/\\d+/pasif");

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
        AppUser user = users.findById(principal.id()).orElse(null);
        if (user == null || !user.isActive() || passwordChangedSinceLogin(request, user)) {
            endSession(request, response);
            return false;
        }
        // Yalnızca uygulamanın kendi uçları; eşlenmemiş adres (ör. durağan dosya) kayıt yazmaz.
        boolean shopUser = principal.role() == Role.OWNER || principal.role() == Role.STAFF;
        if (shopUser && handler instanceof HandlerMethod && !SAFE_METHODS.contains(request.getMethod())
                && !ALLOWED_WHEN_READ_ONLY.matcher(request.getRequestURI().substring(request.getContextPath().length()))
                        .matches()
                // Dükkân okunamıyorsa güvenli taraf: salt okunur sayılır.
                && tenants.findCurrentShop().map(CurrentShop::readOnly).orElse(true)) {
            throw new ShopReadOnlyException();
        }
        return true;
    }

    /**
     * Parola bu oturum açıldıktan sonra değiştirildi ya da sıfırlandı mı? Öyleyse oturum kapanır
     * (ör. telefonu çalınan kullanıcının parolası sıfırlandı). Parolayı değiştiren kişinin kendi
     * oturumu açık kalır; değişiklikte oturumun açılış anı yenilenir.
     */
    private static boolean passwordChangedSinceLogin(HttpServletRequest request, AppUser user) {
        Instant changedAt = user.getPasswordChangedAt();
        if (changedAt == null) {
            return false;
        }
        HttpSession session = request.getSession(false);
        Object loginAt = session == null ? null : session.getAttribute(AuthSession.LOGIN_AT);
        return !(loginAt instanceof Instant opened) || opened.isBefore(changedAt);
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
