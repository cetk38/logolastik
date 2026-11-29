package app.shop.auth;

/** Oturumda tutulan giriş bilgileri. */
public final class AuthSession {

    /**
     * Oturumun açıldığı an ({@link java.time.Instant}). Kullanıcının parolası bundan sonra
     * değiştiyse oturum kapatılır.
     */
    public static final String LOGIN_AT = "app.loginAt";

    private AuthSession() {
    }

}
