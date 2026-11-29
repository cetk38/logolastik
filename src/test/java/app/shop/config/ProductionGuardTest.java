package app.shop.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import org.springframework.mock.env.MockEnvironment;

/** Canlı ortam açılış denetimi: örnek ya da kısa parolayla, dev profiliyle açılmaz. */
class ProductionGuardTest {

    @Test
    void strongSecrets_pass() {
        assertThat(ProductionGuard.problems(production())).isEmpty();
    }

    @Test
    void exampleOrShortSecrets_andDevProfile_areRefused_withTheirEnvNames() {
        MockEnvironment environment = production()
                .withProperty("spring.datasource.password", "degistir-app")
                .withProperty("spring.flyway.password", "kisa")
                .withProperty("POSTGRES_PASSWORD", "Degistir-superuser");
        environment.addActiveProfile("dev");

        assertThat(ProductionGuard.problems(environment)).containsExactly(
                "DB_APP_PASSWORD örnek değerde kalmış; yeni bir parola üretin",
                "DB_OWNER_PASSWORD en az 12 karakter olmalı",
                "POSTGRES_PASSWORD örnek değerde kalmış; yeni bir parola üretin",
                "SPRING_PROFILES_ACTIVE canlıda yalnızca 'prod' olmalı ('dev' örnek veri oluşturur)");
    }

    @Test
    void missingAppPassword_isRefused_andTheGuardStopsStartup() {
        MockEnvironment environment = production().withProperty("spring.datasource.password", "");
        ProductionGuard guard = new ProductionGuard();
        guard.setEnvironment(environment);

        assertThatThrownBy(() -> guard.postProcessBeanFactory(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Canlı ortam açılamadı").hasMessageContaining("DB_APP_PASSWORD boş");
    }

    @Test
    void secretPointingToAMissingVariable_isReportedInTurkish() {
        MockEnvironment environment = production().withProperty("spring.datasource.password", "${DB_APP_PASSWORD}");

        assertThat(ProductionGuard.problems(environment)).containsExactly("DB_APP_PASSWORD tanımlı değil");
    }

    private static MockEnvironment production() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("spring.datasource.password", "Kq8vN2xLp4Rt7wYz")
                .withProperty("spring.flyway.password", "Hs3mT9cBv6Nq2Lx8")
                .withProperty("app.platform-admin.password", "Wd5rG8kPz2Jm7Qa4");
        environment.setActiveProfiles("prod");
        return environment;
    }

}
