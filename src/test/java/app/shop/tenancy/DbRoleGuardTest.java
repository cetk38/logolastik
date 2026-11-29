package app.shop.tenancy;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.shop.support.IntegrationTest;
import app.shop.support.TestDatabase;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DbRoleGuardTest extends IntegrationTest {

    @Autowired
    DbRoleGuard guard;

    @Test
    void restrictedAppUser_isAccepted() {
        assertThatCode(guard::verify).doesNotThrowAnyException();
    }

    @Test
    void schemaOwner_isRejected() {
        DriverManagerDataSource ownerDataSource = new DriverManagerDataSource(
                TestDatabase.jdbcUrl(), TestDatabase.OWNER_USER, TestDatabase.OWNER_PASSWORD);
        DbRoleGuard ownerGuard = new DbRoleGuard(JdbcClient.create(ownerDataSource));

        assertThatThrownBy(ownerGuard::verify)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(TestDatabase.OWNER_USER)
                .hasMessageContaining("tablo sahibi: true");
    }

}
