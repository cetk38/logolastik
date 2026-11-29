package app.shop.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.shop.auth.Role;
import app.shop.support.IntegrationTest;
import app.shop.tenancy.TenantContext;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

class PlatformAdminSeederTest extends IntegrationTest {

    @Autowired
    PlatformAdminSeeder seeder;

    @Autowired
    AppUserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    TransactionTemplate transaction;

    @Test
    void adminFromConfiguration_isCreatedOnStartup_withHashedPassword() {
        AppUser admin = TenantContext.callAsPlatform(
                () -> transaction.execute(status -> users.findByPhone(ADMIN_PHONE).orElseThrow()));

        assertThat(admin.getRole()).isEqualTo(Role.PLATFORM_ADMIN);
        assertThat(admin.getTenantId()).isNull();
        assertThat(admin.getFullName()).isEqualTo(ADMIN_NAME);
        assertThat(admin.isActive()).isTrue();
        assertThat(admin.getPasswordHash()).startsWith("$2").isNotEqualTo(ADMIN_PASSWORD);
        assertThat(passwordEncoder.matches(ADMIN_PASSWORD, admin.getPasswordHash())).isTrue();
    }

    @Test
    void runningAgain_doesNotCreateAnotherAdmin() {
        seeder.run(null);
        seeder.run(null);

        Long admins = TenantContext.callAsPlatform(
                () -> transaction.execute(status -> users.countByRole(Role.PLATFORM_ADMIN)));
        assertThat(admins).isEqualTo(1);
    }

    @Test
    void invalidPhone_isRejectedWithInstructions() {
        for (String phone : new String[] { null, "", "12345", "4000000000" }) {
            assertThatThrownBy(() -> PlatformAdminSeeder.requireValidPhone(phone))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("PLATFORM_ADMIN_PHONE");
        }
        assertThat(PlatformAdminSeeder.requireValidPhone("0555 123 45 67")).isEqualTo("5551234567");
    }

    @Test
    void shortOrMissingPassword_isRejectedWithInstructions() {
        for (String password : new String[] { null, "", "1234567" }) {
            assertThatThrownBy(() -> PlatformAdminSeeder.requireValidPassword(password))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("PLATFORM_ADMIN_PASSWORD");
        }
        assertThatCode(() -> PlatformAdminSeeder.requireValidPassword("12345678")).doesNotThrowAnyException();
    }

}
