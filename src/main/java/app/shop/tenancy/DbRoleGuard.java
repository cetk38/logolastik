package app.shop.tenancy;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Uygulamanın veritabanı kullanıcısı RLS'yi atlayabiliyorsa uygulamayı başlatmaz.
 *
 * <p>Süper kullanıcı, {@code BYPASSRLS} yetkili kullanıcı ve tablo sahibi için
 * politikalar uygulanmaz; yanlış kullanıcıyla bağlanmak kiracı ayrımını sessizce
 * kaldırırdı.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DbRoleGuard implements ApplicationRunner {

    private final JdbcClient jdbc;

    public DbRoleGuard(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        verify();
    }

    public void verify() {
        RoleFacts facts = jdbc.sql("""
                select current_user as name,
                       r.rolsuper as superuser,
                       r.rolbypassrls as bypass_rls,
                       exists (select 1 from pg_tables t
                               where t.schemaname = current_schema() and t.tableowner = current_user) as owns_tables
                from pg_roles r
                where r.rolname = current_user
                """)
                .query((rs, rowNum) -> new RoleFacts(rs.getString("name"), rs.getBoolean("superuser"),
                        rs.getBoolean("bypass_rls"), rs.getBoolean("owns_tables")))
                .single();
        if (facts.superuser() || facts.bypassRls() || facts.ownsTables()) {
            throw new IllegalStateException(("Veritabanı kullanıcısı '%s' satır düzeyi güvenliği (RLS) atlayabiliyor "
                    + "(süper kullanıcı: %s, BYPASSRLS: %s, tablo sahibi: %s). Uygulama kısıtlı kullanıcıyla "
                    + "(DB_APP_USER) bağlanmalı; şema sahibi yalnızca Flyway için kullanılır (DB_OWNER_USER).")
                    .formatted(facts.name(), facts.superuser(), facts.bypassRls(), facts.ownsTables()));
        }
    }

    private record RoleFacts(String name, boolean superuser, boolean bypassRls, boolean ownsTables) {
    }

}
