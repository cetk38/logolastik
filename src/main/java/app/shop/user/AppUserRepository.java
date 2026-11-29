package app.shop.user;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import app.shop.auth.Role;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code @Transactional}: türetilmiş sorgu yöntemleri kendiliğinden işlem açmaz. İşlem
 * dışında çalışan sorgu kiracı bağlamı taşımaz ve RLS yüzünden boş döner.
 */
@Transactional(readOnly = true)
public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    boolean existsByRole(Role role);

    boolean existsByPhone(String phone);

    Optional<AppUser> findByPhone(String phone);

    long countByRole(Role role);

    /** Dükkânın kullanıcıları: önce sahip, sonra ada göre. */
    List<AppUser> findByTenantIdOrderByRoleAscFullNameAsc(Long tenantId);

    /** Dükkân başına en son giriş: her satır {@code [tenantId, lastLoginAt]} (platform yöneticisi). */
    @Query("select u.tenantId, max(u.lastLoginAt) from AppUser u where u.tenantId is not null group by u.tenantId")
    List<Object[]> lastLoginPerTenant();

    /** Son başarılı girişi yazar; {@code updated_at} değişmez. */
    @Modifying
    @Transactional
    @Query("update AppUser u set u.lastLoginAt = :at where u.id = :id")
    int recordLogin(@Param("id") long id, @Param("at") Instant at);

}
