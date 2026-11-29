package app.shop.auth;

import org.springframework.security.core.AuthenticationException;

/** Telefon ya da IP çok fazla hatalı deneme yüzünden kilitli (ya da bu deneme kilitledi). */
public class LoginLockedException extends AuthenticationException {

    public LoginLockedException() {
        super("Çok fazla hatalı deneme");
    }

}
