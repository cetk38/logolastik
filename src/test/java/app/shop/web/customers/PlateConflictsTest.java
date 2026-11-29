package app.shop.web.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import app.shop.support.Fixtures;
import app.shop.support.Fixtures.Shop;
import app.shop.support.IntegrationTest;
import app.shop.tenancy.TenantContext;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleRepository;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;

/**
 * Eşzamanlı kayıt: iki usta aynı plakayı aynı anda kaydederse ön denetim ikisini de
 * geçirir; ikincisini veritabanındaki benzersizlik kuralı durdurur. Bu hata kullanıcıya
 * 500 olarak değil, plaka alanında bir ileti olarak dönmelidir.
 */
class PlateConflictsTest extends IntegrationTest {

    @Autowired
    PlateConflicts plateConflicts;

    @Autowired
    VehicleRepository vehicles;

    @Autowired
    Fixtures fixtures;

    @Test
    void uniqueConstraintViolation_becomesAMessageOnThePlateField() {
        Shop shop = fixtures.createShop();
        long customerId = fixtures.createCustomer(shop, "Hasan Öztürk");
        fixtures.createVehicle(shop, customerId, "34 ABC 123");

        // Ön denetimi atlayıp doğrudan kaydet: yalnızca veritabanı kuralı durdurur.
        DataIntegrityViolationException raceError = catchThrowableOfType(DataIntegrityViolationException.class,
                () -> TenantContext.runAsTenant(shop.tenantId(),
                        () -> vehicles.saveAndFlush(new Vehicle(customerId, "34ABC123"))));
        assertThat(raceError).as("veritabanı aynı plakayı ikinci kez kabul etmemeli").isNotNull();

        BindingResult errors = new BeanPropertyBindingResult(new VehicleForm(), "form");
        plateConflicts.rejectOrRethrow(errors, raceError);

        assertThat(errors.getFieldErrorCount("plate")).isEqualTo(1);
        assertThat(errors.getFieldError("plate").getDefaultMessage()).contains("Bu plaka az önce başka bir araca kaydedildi");
    }

    @Test
    void otherIntegrityErrors_areNotMistakenForAPlateConflict() {
        Shop shop = fixtures.createShop();

        // Var olmayan müşteriye bağlı araç: yabancı anahtar hatası, plaka çakışması değil.
        DataIntegrityViolationException otherError = catchThrowableOfType(DataIntegrityViolationException.class,
                () -> TenantContext.runAsTenant(shop.tenantId(),
                        () -> vehicles.saveAndFlush(new Vehicle(999_999_999L, "34ZZ999"))));
        assertThat(otherError).isNotNull();

        BindingResult errors = new BeanPropertyBindingResult(new VehicleForm(), "form");
        assertThatThrownBy(() -> plateConflicts.rejectOrRethrow(errors, otherError)).isSameAs(otherError);
        assertThat(errors.hasErrors()).isFalse();
    }

}
