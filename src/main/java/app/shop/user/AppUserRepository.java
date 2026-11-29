package app.shop.user;

import java.util.Optional;

import app.shop.auth.Role;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    boolean existsByRole(Role role);

    boolean existsByPhone(String phone);

    Optional<AppUser> findByPhone(String phone);

    long countByRole(Role role);

}
