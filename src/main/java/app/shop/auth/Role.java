package app.shop.auth;

public enum Role {

    /** Ürün sahibi: dükkân açar, aboneliği yönetir. Dükkânların iş verisini görmez. */
    PLATFORM_ADMIN,

    /** Dükkân sahibi. */
    OWNER,

    /** Çalışan usta. */
    STAFF;

    /** Spring Security yetki adı, ör. {@code ROLE_OWNER}. */
    public String authority() {
        return "ROLE_" + name();
    }

}
