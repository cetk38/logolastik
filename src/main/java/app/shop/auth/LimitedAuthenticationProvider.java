package app.shop.auth;

import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.WebAuthenticationDetails;

/**
 * Giriş denemesi sınırını kimlik doğrulamanın kendisinde uygular: hangi adresten ve nasıl
 * yazılmış bir adresten gelirse gelsin, parola denetlenmeden önce deneme hakkı ayrılır
 * ({@link LoginAttempts}); kilitliyse parola hiç denenmez. Başarısız deneme kilitlediyse
 * {@link LoginLockedException} atılır; giriş sayfası kilit iletisini gösterir.
 */
public final class LimitedAuthenticationProvider implements AuthenticationProvider {

    private final AuthenticationProvider delegate;
    private final LoginAttempts attempts;

    public LimitedAuthenticationProvider(AuthenticationProvider delegate, LoginAttempts attempts) {
        this.delegate = delegate;
        this.attempts = attempts;
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        String phone = authentication.getName();
        String ip = authentication.getDetails() instanceof WebAuthenticationDetails details
                ? details.getRemoteAddress() : null;
        if (!attempts.tryLogin(phone, ip)) {
            throw new LoginLockedException();
        }
        Authentication result;
        try {
            result = delegate.authenticate(authentication);
        } catch (AuthenticationException ex) {
            if (attempts.loginFailed(phone, ip)) {
                throw new LoginLockedException();
            }
            throw ex;
        }
        attempts.loginSucceeded(phone, ip);
        return result;
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return delegate.supports(authentication);
    }

}
