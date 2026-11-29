package app.shop.auth;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpMethod;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Giriş isteğinden ({@code POST /giris}) önce çalışır: telefon ya da IP kilitliyse parola hiç
 * denetlenmez, kullanıcı kilit iletisiyle giriş sayfasına döner. Bean değildir; güvenlik
 * zincirine {@code SecurityConfig} ekler (sunucu süzgeci olarak ikinci kez çalışmasın).
 */
public class LoginLimitFilter extends OncePerRequestFilter {

    /** Kilitli girişte dönülen adres. */
    public static final String LOCKED_URL = "/giris?kilit";

    private final LoginAttempts attempts;
    private final String loginPage;
    private final String phoneParameter;

    public LoginLimitFilter(LoginAttempts attempts, String loginPage, String phoneParameter) {
        this.attempts = attempts;
        this.loginPage = loginPage;
        this.phoneParameter = phoneParameter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HttpMethod.POST.matches(request.getMethod())
                || !loginPage.equals(request.getRequestURI().substring(request.getContextPath().length()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (attempts.loginLocked(request.getParameter(phoneParameter), request.getRemoteAddr())) {
            response.sendRedirect(request.getContextPath() + LOCKED_URL);
            return;
        }
        chain.doFilter(request, response);
    }

}
