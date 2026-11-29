package app.shop.user;

import java.time.Instant;

import app.shop.auth.Role;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.UpdateTimestamp;

/** Giriş yapabilen kullanıcı: platform yöneticisi, dükkân sahibi ya da çalışan. */
// Yalnızca değişen sütunlar yazılır: parola değişikliği, aynı anda yapılan pasife almayı ezmesin.
@DynamicUpdate
@Entity
@Table(name = "app_user")
public class AppUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Yalnızca {@link Role#PLATFORM_ADMIN} için {@code null}. */
    @Column(name = "tenant_id", updatable = false)
    private Long tenantId;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    /** Giriş adı; {@code 5XXXXXXXXX} biçiminde saklanır. */
    @Column(nullable = false, length = 10)
    private String phone;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Role role;

    @Column(nullable = false)
    private boolean active = true;

    /** Parolanın son değiştiği an; bundan önce açılmış oturumlar kapanır. */
    @Column(name = "password_changed_at")
    private Instant passwordChangedAt;

    /** Son başarılı giriş; yalnızca girişte {@link AppUserRepository#recordLogin} ile yazılır. */
    @Column(name = "last_login_at", insertable = false, updatable = false)
    private Instant lastLoginAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AppUser() {
    }

    public AppUser(Long tenantId, String fullName, String phone, String passwordHash, Role role) {
        if ((role == Role.PLATFORM_ADMIN) != (tenantId == null)) {
            throw new IllegalArgumentException("Yalnızca PLATFORM_ADMIN kiracısız olabilir");
        }
        this.tenantId = tenantId;
        this.fullName = fullName;
        this.phone = phone;
        this.passwordHash = passwordHash;
        this.role = role;
    }

    public Long getId() {
        return id;
    }

    public Long getTenantId() {
        return tenantId;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getPhone() {
        return phone;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Role getRole() {
        return role;
    }

    /** @param passwordHash BCrypt özeti; düz parola hiçbir yerde saklanmaz */
    public void changePassword(String passwordHash) {
        this.passwordHash = passwordHash;
        this.passwordChangedAt = Instant.now();
    }

    public Instant getPasswordChangedAt() {
        return passwordChangedAt;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

}
