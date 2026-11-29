package app.shop.tenancy;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import app.shop.customer.CustomerData;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.support.SqlRecorder;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleService;
import app.shop.web.customers.CustomerDirectory;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

/**
 * Kiracı ayrımının birinci katmanı: uygulamanın iş tablolarına gönderdiği her sorgu
 * {@code tenant_id} koşulu taşır. RLS'den bağımsız sınanır; RLS kapansa bile uygulama
 * başka dükkânın satırını istemez.
 */
class TenantFilterSqlTest extends IntegrationTest {

    private static final Pattern TABLE_REFERENCE = Pattern.compile("\\b(?:from|join)\\s+(?:customer|vehicle)\\b");
    private static final Pattern TENANT_PREDICATE = Pattern.compile("\\btenant_id\\s*=\\s*\\?");

    @Autowired
    CustomerService customers;

    @Autowired
    VehicleService vehicles;

    @Autowired
    CustomerDirectory directory;

    @Autowired
    Fixtures fixtures;

    @Autowired
    SqlRecorder sql;

    @Test
    void everyStatementOnBusinessTables_isLimitedToTheTenant() {
        Shop shop = fixtures.createShop();

        List<String> statements = sql.record(() -> TenantContext.runAsTenant(shop.tenantId(), () -> {
            long first = directory.register(
                    new CustomerData("Hasan Öztürk", "5321112233", CustomerType.INDIVIDUAL, null, null),
                    new VehicleData("34ABC123", "beyaz kamyonet", null, null));
            long second = customers.create(new CustomerData("Yeni Sahip", null, CustomerType.COMMERCIAL, "1234567890", null));
            long vehicleId = vehicles.findByPlate("34 abc 123").orElseThrow().getId();

            customers.get(first);
            customers.findByPhone("5321112233");
            customers.update(first, new CustomerData("Hasan Öztürk (oğlu)", null, CustomerType.INDIVIDUAL, null, "not"));
            vehicles.get(vehicleId);
            vehicles.listForCustomer(first);
            vehicles.update(vehicleId, new VehicleData("34ABD124", null, "205/55 R16", null));
            vehicles.transfer(vehicleId, second);
            vehicles.add(second, new VehicleData("34KL4567", null, null, null));
            directory.search("");
            directory.search("hasan");
            directory.search("0532 111");
            directory.search("34 abd");
        }));

        List<String> onBusinessTables = statements.stream()
                .map(statement -> statement.toLowerCase(Locale.ROOT))
                .filter(statement -> statement.contains("customer") || statement.contains("vehicle"))
                .toList();

        // Kayıt yöntemi beklenen sorguları gerçekten yakalamış olmalı.
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into customer"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("insert into vehicle"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update customer"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.startsWith("update vehicle"));
        assertThat(onBusinessTables).anyMatch(statement -> statement.contains("exists(select"));
        assertThat(onBusinessTables).hasSizeGreaterThan(15);

        for (String statement : onBusinessTables) {
            if (statement.startsWith("insert")) {
                assertThat(statement).as("eklemede tenant_id yazılmalı").contains("tenant_id");
            } else if (statement.startsWith("update")) {
                assertThat(statement).as("güncelleme kiracıyla sınırlı olmalı").contains("where id=? and tenant_id=");
            } else {
                long tables = TABLE_REFERENCE.matcher(statement).results().count();
                long predicates = TENANT_PREDICATE.matcher(statement).results().count();
                assertThat(tables).as("sorguda iş tablosu olmalı: %s", statement).isPositive();
                assertThat(predicates).as("her iş tablosu için tenant_id koşulu olmalı: %s", statement)
                        .isGreaterThanOrEqualTo(tables);
            }
        }
    }

}
