package app.shop.support;

import java.nio.file.Path;

import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Tüm testlerin paylaştığı gerçek PostgreSQL. Kullanıcılar canlıdaki betikle
 * ({@code docker/postgres/init/01-roles.sh}) açılır; böylece testler uygulamanın
 * gerçekte kullandığı kısıtlı kullanıcıyla koşar ve RLS gerçekten sınanır.
 */
public final class TestDatabase {

    public static final String OWNER_USER = "test_owner";
    public static final String OWNER_PASSWORD = "test-owner-parola";
    public static final String APP_USER = "test_app";
    public static final String APP_PASSWORD = "test-app-parola";

    private static final PostgreSQLContainer CONTAINER = start();

    private TestDatabase() {
    }

    public static String jdbcUrl() {
        return CONTAINER.getJdbcUrl();
    }

    /** Kapsayıcının kendisi (ör. yedek ve geri yükleme betiklerini içinde çalıştırmak için). */
    public static PostgreSQLContainer container() {
        return CONTAINER;
    }

    private static PostgreSQLContainer start() {
        PostgreSQLContainer container = new PostgreSQLContainer(DockerImageName.parse("postgres:18"))
                .withDatabaseName("shop_test")
                .withEnv("DB_OWNER_USER", OWNER_USER)
                .withEnv("DB_OWNER_PASSWORD", OWNER_PASSWORD)
                .withEnv("DB_APP_USER", APP_USER)
                .withEnv("DB_APP_PASSWORD", APP_PASSWORD)
                .withCopyFileToContainer(
                        MountableFile.forHostPath(Path.of("docker/postgres/init/01-roles.sh"), 0755),
                        "/docker-entrypoint-initdb.d/01-roles.sh");
        container.start();
        return container;
    }

}
