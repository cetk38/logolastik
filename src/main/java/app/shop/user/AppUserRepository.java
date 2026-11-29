package app.shop.user;

import java.util.Optional;

import app.shop.auth.Role;

import org.springframework.data.jpa.repository.JpaRepository;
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

}
