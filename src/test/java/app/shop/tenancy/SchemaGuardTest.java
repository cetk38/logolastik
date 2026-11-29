package app.shop.tenancy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import app.shop.support.IntegrationTest;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Şemanın kiracı ayrımı kurallarına uyduğunu denetler. Sonraki adımlarda eklenen
 * tablolar da kendiliğinden kapsanır: {@code tenant_id} sütunu olup RLS'si olmayan
 * bir tablo bu testi kırar.
 */
class SchemaGuardTest extends IntegrationTest {

    @Autowired
    JdbcClient jdbc;

    @Test
    void appDatabaseUser_cannotBypassRowLevelSecurity() {
        Map<String, Object> role = jdbc.sql("""
                select rolsuper, rolbypassrls, rolcreaterole, rolcreatedb
                from pg_roles where rolname = current_user
                """).query().singleRow();

        assertThat(role).containsEntry("rolsuper", false)
                .containsEntry("rolbypassrls", false)
                .containsEntry("rolcreaterole", false)
                .containsEntry("rolcreatedb", false);
    }

    @Test
    void appDatabaseUser_ownsNoTables() {
        List<String> owned = jdbc.sql("""
                select tablename from pg_tables
                where schemaname = current_schema() and tableowner = current_user
                """).query(String.class).list();

        assertThat(owned).isEmpty();
    }

    @Test
    void everyTenantScopedTable_hasRowLevelSecurityAndAPolicy() {
        List<String> tenantScoped = jdbc.sql(TENANT_SCOPED_TABLES + " order by 1").query(String.class).list();
        List<String> unprotected = jdbc.sql(TENANT_SCOPED_TABLES + """
                 and (not c.relrowsecurity
                      or not exists (select 1 from pg_policy p where p.polrelid = c.oid))
                order by 1
                """).query(String.class).list();

        assertThat(tenantScoped).as("denetlenen tablolar").contains("tenant", "app_user");
        assertThat(unprotected).as("RLS'si ya da politikası olmayan kiracı tabloları").isEmpty();
    }

    @Test
    void appDatabaseUser_cannotDeleteOrTruncate() {
        List<String> tables = jdbc.sql(TENANT_SCOPED_TABLES).query(String.class).list();

        for (String table : tables) {
            for (String privilege : List.of("DELETE", "TRUNCATE")) {
                Boolean granted = jdbc.sql("select has_table_privilege(current_user, :table, :privilege)")
                        .param("table", table)
                        .param("privilege", privilege)
                        .query(Boolean.class)
                        .single();
                assertThat(granted).as("%s yetkisi: %s", privilege, table).isFalse();
            }
        }
    }

    @Test
    void appDatabaseUser_cannotWriteStockQuantity_orChangeMovements() {
        // Stok adedi yalnızca hareket eklenince, veritabanındaki tetikleyiciyle değişir.
        assertThat(columnPrivilege("product", "quantity", "UPDATE")).isFalse();
        assertThat(columnPrivilege("product", "quantity", "INSERT")).isFalse();
        assertThat(columnPrivilege("product", "tenant_id", "UPDATE")).isFalse();
        assertThat(columnPrivilege("product", "kind", "UPDATE")).isFalse();
        assertThat(columnPrivilege("product", "sale_price_gross", "UPDATE")).isTrue();

        // Hareketler yalnızca eklenir.
        assertThat(tablePrivilege("stock_movement", "INSERT")).isTrue();
        assertThat(tablePrivilege("stock_movement", "UPDATE")).isFalse();
        assertThat(tablePrivilege("stock_movement", "DELETE")).isFalse();
    }

    @Test
    void appDatabaseUser_cannotRewriteFinancialRecords() {
        // Satış ve tahsilat: eklenir, okunur; sonradan yalnızca iptal alanları yazılabilir.
        for (String table : List.of("sale", "payment")) {
            assertThat(tablePrivilege(table, "INSERT")).as(table).isTrue();
            assertThat(tablePrivilege(table, "UPDATE")).as(table).isFalse();
            assertThat(tablePrivilege(table, "DELETE")).as(table).isFalse();
            for (String column : List.of("status", "cancelled_by", "cancelled_at", "updated_at")) {
                assertThat(columnPrivilege(table, column, "UPDATE")).as("%s.%s", table, column).isTrue();
            }
            for (String column : List.of("tenant_id", "customer_id", "created_by", "created_at")) {
                assertThat(columnPrivilege(table, column, "UPDATE")).as("%s.%s", table, column).isFalse();
            }
        }
        assertThat(columnPrivilege("sale", "cancel_reason", "UPDATE")).isTrue();
        assertThat(columnPrivilege("payment", "cancel_reason", "UPDATE")).isTrue();
        assertThat(columnPrivilege("payment", "request_id", "UPDATE")).isFalse();
        for (String column : List.of("sale_no", "total_gross", "total_vat", "vehicle_id", "note", "request_id")) {
            assertThat(columnPrivilege("sale", column, "UPDATE")).as("sale.%s", column).isFalse();
        }
        for (String column : List.of("amount", "method", "sale_id", "paid_at", "note")) {
            assertThat(columnPrivilege("payment", column, "UPDATE")).as("payment.%s", column).isFalse();
        }

        // Satış satırları yalnızca eklenir.
        assertThat(tablePrivilege("sale_item", "INSERT")).isTrue();
        assertThat(tablePrivilege("sale_item", "UPDATE")).isFalse();
        assertThat(tablePrivilege("sale_item", "DELETE")).isFalse();
        for (String column : List.of("quantity", "unit_price_gross", "line_total_gross", "line_vat", "description")) {
            assertThat(columnPrivilege("sale_item", column, "UPDATE")).as("sale_item.%s", column).isFalse();
        }

        // Lastik oteli: müşteri, araç, numara ve etiket kimliği değişmez.
        assertThat(tablePrivilege("tire_storage", "UPDATE")).isFalse();
        for (String column : List.of("customer_id", "vehicle_id", "storage_no", "label_token", "checked_in_at",
                "created_by", "request_id", "tenant_id")) {
            assertThat(columnPrivilege("tire_storage", column, "UPDATE")).as("tire_storage.%s", column).isFalse();
        }
        for (String column : List.of("shelf_code", "tire_size", "status", "checked_out_at", "returned_by")) {
            assertThat(columnPrivilege("tire_storage", column, "UPDATE")).as("tire_storage.%s", column).isTrue();
        }

        // Sayaç: numara alınırken artırılır, silinemez.
        assertThat(tablePrivilege("tenant_counter", "UPDATE")).isTrue();
        assertThat(tablePrivilege("tenant_counter", "DELETE")).isFalse();
    }

    private Boolean columnPrivilege(String table, String column, String privilege) {
        return jdbc.sql("select has_column_privilege(current_user, :table, :column, :privilege)")
                .param("table", table).param("column", column).param("privilege", privilege)
                .query(Boolean.class).single();
    }

    private Boolean tablePrivilege(String table, String privilege) {
        return jdbc.sql("select has_table_privilege(current_user, :table, :privilege)")
                .param("table", table).param("privilege", privilege)
                .query(Boolean.class).single();
    }

    @Test
    void appDatabaseUser_cannotReadMigrationHistory() {
        Boolean granted = jdbc.sql("select has_table_privilege(current_user, 'flyway_schema_history', 'SELECT')")
                .query(Boolean.class)
                .single();

        assertThat(granted).isFalse();
    }

    /** {@code tenant} tablosu ve {@code tenant_id} sütunu olan her tablo. */
    private static final String TENANT_SCOPED_TABLES = """
            select c.relname
            from pg_class c
            join pg_namespace n on n.oid = c.relnamespace
            where n.nspname = current_schema()
              and c.relkind in ('r', 'p')
              and (c.relname = 'tenant'
                   or exists (select 1 from pg_attribute a
                              where a.attrelid = c.oid and a.attname = 'tenant_id' and not a.attisdropped))
            """;

}
