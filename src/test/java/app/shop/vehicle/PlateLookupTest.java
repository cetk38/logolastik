package app.shop.vehicle;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.tenancy.TenantContext;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;

/** Adım 1 kabul ölçütü: plaka hangi yazımla girilirse girilsin aynı araç bulunur. */
class PlateLookupTest extends IntegrationTest {

    @Autowired
    VehicleService vehicles;

    @Autowired
    Fixtures fixtures;

    @ParameterizedTest
    @ValueSource(strings = {
            "34ABC123",
            "34abc123",
            "34 ABC 123",
            "34 abc 123",
            "34-abc-123",
            "34.ABC.123",
            "  34  Abc 123 ",
            "34ABC 123" })
    void sameVehicleIsFound_howeverThePlateIsTyped(String typed) {
        Shop shop = fixtures.createShop();
        long customerId = fixtures.createCustomer(shop, "Hasan Öztürk");
        // Kayıt da başka bir yazımla yapılır.
        long vehicleId = fixtures.createVehicle(shop, customerId, "34-Abc 123");

        Optional<Vehicle> found = TenantContext.callAsTenant(shop.tenantId(), () -> vehicles.findByPlate(typed));

        assertThat(found).map(Vehicle::getId).contains(vehicleId);
        assertThat(found).map(Vehicle::getCustomerId).contains(customerId);
    }

    @ParameterizedTest
    @ValueSource(strings = { "34 abi 123", "34 abı 123", "34 ABİ 123", "34 ABI 123" })
    void turkishIAndDotlessI_findTheSameVehicle(String typed) {
        Shop shop = fixtures.createShop();
        long customerId = fixtures.createCustomer(shop, "İbrahim Işık");
        long vehicleId = fixtures.createVehicle(shop, customerId, "34 ABI 123");

        Optional<Vehicle> found = TenantContext.callAsTenant(shop.tenantId(), () -> vehicles.findByPlate(typed));

        assertThat(found).map(Vehicle::getId).contains(vehicleId);
    }

    @Test
    void unknownOrUnusablePlate_findsNothing() {
        Shop shop = fixtures.createShop();
        long customerId = fixtures.createCustomer(shop, "Hasan Öztürk");
        fixtures.createVehicle(shop, customerId, "34 ABC 123");

        for (String typed : new String[] { "34 ABC 124", "34 ABC", "", "   ", null }) {
            Optional<Vehicle> found = TenantContext.callAsTenant(shop.tenantId(), () -> vehicles.findByPlate(typed));
            assertThat(found).as("plaka: %s", typed).isEmpty();
        }
    }

}
