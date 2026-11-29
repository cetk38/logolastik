package app.shop.auth;

import java.util.Collection;
import java.util.List;

import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * Oturumdaki kullanıcı. Kiracı kimliği yalnızca buradan okunur; istekten (URL, form,
 * başlık) gelen bir kiracı kimliğine asla güvenilmez.
 */
public final class AppUserPrincipal implements UserDetails, CredentialsContainer {

    private static final long serialVersionUID = 1L;

    private final long id;
    private final Long tenantId;
    private final String fullName;
    private final String phone;
    private final Role role;
    private String passwordHash;

    public AppUserPrincipal(long id, Long tenantId, String fullName, String phone, String passwordHash, Role role) {
        if ((role == Role.PLATFORM_ADMIN) != (tenantId == null)) {
            throw new IllegalArgumentException("Yalnızca PLATFORM_ADMIN kiracısız olabilir");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.fullName = fullName;
        this.phone = phone;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    public long id() {
        return id;
    }

    /** Kullanıcının dükkânı; {@link Role#PLATFORM_ADMIN} için {@code null}. */
    public Long tenantId() {
        return tenantId;
    }

    public String getFullName() {
        return fullName;
    }

    public Role role() {
        return role;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(role.authority()));
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return phone;
    }

    /** Giriş doğrulandıktan sonra parola özeti oturumda tutulmaz. */
    @Override
    public void eraseCredentials() {
        this.passwordHash = null;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof AppUserPrincipal that && this.id == that.id;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(id);
    }

    @Override
    public String toString() {
        return "AppUserPrincipal[id=" + id + ", tenantId=" + tenantId + ", role=" + role + "]";
    }

}
