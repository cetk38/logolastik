package app.shop.ops;

import static app.shop.support.Fixtures.line;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import app.shop.payment.PaymentMethod;
import app.shop.sale.SalePayment;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.TestDatabase;
import app.shop.tire.Season;

import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.utility.MountableFile;

import org.springframework.beans.factory.annotation.Autowired;

/**
 * Gecelik yedek ve geri yükleme, canlıdaki betiklerle (docker/backup/yedek.sh,
 * docker/postgres/geri-yukle/veritabanini-geri-yukle.sh) gerçek PostgreSQL'de sınanır:
 * yedek boş bir veritabanına geri yüklenince veri, satır düzeyi güvenlik kuralları, yetkiler
 * ve göç geçmişi aynen gelir; uygulama kullanıcısı yine RLS'yi atlayamaz.
 */
class BackupRestoreTest extends IntegrationTest {

    private static final String RESTORED_DB = "shop_geri_yukleme";

    @Autowired
    Fixtures fixtures;

    @Test
    void nightlyBackup_restoresIntoAnEmptyDatabase_withDataRlsAndGrants() throws Exception {
        Shop shop = fixtures.createShop();
        long customer = fixtures.createCustomer(shop, "Yedek Müşterisi", "0532 999 88 77");
        long tire = fixtures.createTire(shop, "Lassa", "Snoways 4", "205/55 R16", Season.WINTER, "3250", 10);
        fixtures.createSale(shop, customer, null, new SalePayment.Credit(new BigDecimal("1000"), PaymentMethod.CASH),
                line(tire, 2, "3250"));
        Shop other = fixtures.createShop();
        fixtures.createCustomer(other, "Başka Dükkânın Müşterisi");

        var db = TestDatabase.container();
        db.copyFileToContainer(MountableFile.forHostPath(Path.of("docker/backup/yedek.sh"), 0755), "/tmp/yedek.sh");
        db.copyFileToContainer(MountableFile.forHostPath(
                Path.of("docker/postgres/geri-yukle/veritabanini-geri-yukle.sh"), 0755), "/tmp/geri-yukle.sh");

        // 1. Yedek: canlıdaki betik, "hemen" kipinde.
        ExecResult backup = db.execInContainer("bash", "-c", String.join(" ",
                "mkdir -p /tmp/yedekler &&",
                "YEDEK_KLASORU=/tmp/yedekler YEDEK_DB_HOST=localhost DB_NAME=" + db.getDatabaseName(),
                "DB_OWNER_PASSWORD=" + TestDatabase.OWNER_PASSWORD, "/tmp/yedek.sh simdi",
                "&& ls /tmp/yedekler && stat -c '%a' /tmp/yedekler/*.dump"));
        assertThat(backup.getExitCode()).as(backup.getStderr()).isZero();
        assertThat(backup.getStdout()).contains("yedek alındı").contains(".dump").doesNotContain(".yaziliyor");
        assertThat(backup.getStdout()).as("yedeği yalnızca sahibi okur").contains("600");
        String dumpFile = "/tmp/yedekler/" + backup.getStdout().lines()
                .filter(name -> name.endsWith(".dump")).reduce((first, last) -> last).orElseThrow();

        // 2. Boş bir veritabanına geri yükleme (canlıda hedef, uygulamanın veritabanıdır).
        ExecResult restore = db.execInContainer("bash", "/tmp/geri-yukle.sh", dumpFile, RESTORED_DB);
        assertThat(restore.getExitCode()).as(restore.getStderr()).isZero();

        // 3. Geri gelen veritabanı: uygulama kullanıcısıyla, canlıdaki gibi bağlanılır.
        String url = TestDatabase.jdbcUrl().replace("/" + db.getDatabaseName(), "/" + RESTORED_DB);
        try (Connection app = DriverManager.getConnection(url, TestDatabase.APP_USER, TestDatabase.APP_PASSWORD)) {
            // Dükkân bağlamı olmadan hiçbir satır görünmez (RLS geri geldi).
            assertThat(count(app, "select count(*) from customer")).isZero();
            assertThat(count(app, "select count(*) from sale")).isZero();

            // Dükkân bağlamıyla o dükkânın verisi aynen görünür; başka dükkânınki görünmez.
            app.setAutoCommit(false);
            try (Statement statement = app.createStatement()) {
                statement.execute("select set_config('app.tenant_id', '" + shop.tenantId() + "', true)");
            }
            assertThat(count(app, "select count(*) from customer")).isEqualTo(1);
            assertThat(count(app, "select count(*) from customer where full_name = 'Yedek Müşterisi'")).isEqualTo(1);
            assertThat(count(app, "select count(*) from sale where total_gross = 6500")).isEqualTo(1);
            assertThat(count(app, "select count(*) from payment where amount = 1000")).isEqualTo(1);
            assertThat(count(app, "select quantity from product where id = " + tire)).isEqualTo(8);
            app.rollback();

            // Yetkiler geri geldi: silme yok, mali kayıt değiştirilemez, RLS atlanamaz.
            assertThat(bool(app, "select has_table_privilege(current_user, 'sale', 'DELETE')")).isFalse();
            assertThat(bool(app, "select has_column_privilege(current_user, 'sale', 'total_gross', 'UPDATE')")).isFalse();
            assertThat(bool(app, "select has_table_privilege(current_user, 'customer', 'SELECT')")).isTrue();
            assertThat(bool(app, "select rolbypassrls from pg_roles where rolname = current_user")).isFalse();
            assertThat(count(app, """
                    select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace
                    where n.nspname = 'public' and c.relname in ('customer', 'sale', 'payment', 'tire_storage')
                      and c.relrowsecurity
                    """)).isEqualTo(4);
        }
        // Göç geçmişi de geldi: uygulama açılınca Flyway yeniden göç çalıştırmaz.
        try (Connection owner = DriverManager.getConnection(url, TestDatabase.OWNER_USER, TestDatabase.OWNER_PASSWORD)) {
            assertThat(count(owner, "select count(*) from flyway_schema_history where success"))
                    .isGreaterThanOrEqualTo(12);
        }

        // Aynı hedefe ikinci kez geri yükleme de çalışır.
        ExecResult again = db.execInContainer("bash", "/tmp/geri-yukle.sh", dumpFile, RESTORED_DB);
        assertThat(again.getExitCode()).as(again.getStderr()).isZero();

        // Bozuk yedek: geri yükleme reddedilir ve var olan veritabanına dokunulmaz.
        db.execInContainer("bash", "-c", "head -c 4000 " + dumpFile + " > /tmp/yarim.dump");
        for (String broken : new String[] { "/tmp/yarim.dump", "/etc/hostname" }) {
            ExecResult refused = db.execInContainer("bash", "/tmp/geri-yukle.sh", broken, RESTORED_DB);
            assertThat(refused.getExitCode()).as(broken).isNotZero();
            assertThat(refused.getStderr()).as(broken).contains("dokunulmadı");
        }
        try (Connection owner = DriverManager.getConnection(url, TestDatabase.OWNER_USER, TestDatabase.OWNER_PASSWORD)) {
            assertThat(count(owner, "select count(*) from customer where full_name = 'Yedek Müşterisi'")).isEqualTo(1);
        }
        db.execInContainer("psql", "-U", db.getUsername(), "-d", "postgres", "-c",
                "DROP DATABASE IF EXISTS " + RESTORED_DB + " WITH (FORCE)");
    }

    /**
     * Yedek alınamazsa (ör. kullanıcı ya da parola yanlış) betik hata koduyla çıkar, "yedek alındı" demez,
     * yarım dosya bırakmaz ve eski sağlam yedekleri silmez.
     */
    @Test
    void failedBackup_isReported_leavesNoFile_andKeepsOldBackups() throws Exception {
        var db = TestDatabase.container();
        db.copyFileToContainer(MountableFile.forHostPath(Path.of("docker/backup/yedek.sh"), 0755), "/tmp/yedek.sh");
        ExecResult setUp = db.execInContainer("bash", "-c",
                "rm -rf /tmp/yedekler-hata && mkdir -p /tmp/yedekler-hata"
                        + " && touch -d '30 days ago' /tmp/yedekler-hata/" + db.getDatabaseName() + "-eski.dump");
        assertThat(setUp.getExitCode()).isZero();

        ExecResult failed = db.execInContainer("bash", "-c", String.join(" ",
                "YEDEK_KLASORU=/tmp/yedekler-hata YEDEK_DB_HOST=localhost DB_NAME=" + db.getDatabaseName(),
                // Kapsayıcının içinden localhost bağlantısı parolasız kabul edilir; hata, olmayan
                // kullanıcıyla üretilir (canlıda karşılığı: yanlış kullanıcı ya da parola).
                "DB_OWNER_PASSWORD=yanlis-parola PGCONNECT_TIMEOUT=5 DB_OWNER_USER=olmayan_kullanici",
                "/tmp/yedek.sh simdi"));

        assertThat(failed.getExitCode()).isNotZero();
        assertThat(failed.getStderr()).contains("YEDEK ALINAMADI").contains("Ne yapmalı");
        assertThat(failed.getStdout()).doesNotContain("yedek alındı");
        ExecResult files = db.execInContainer("ls", "/tmp/yedekler-hata");
        assertThat(files.getStdout().strip()).isEqualTo(db.getDatabaseName() + "-eski.dump");
    }

    private static long count(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private static boolean bool(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getBoolean(1);
        }
    }

}
