package app.shop.web;

import app.shop.common.PhoneNumbers;
import app.shop.vehicle.Plate;

import org.springframework.stereotype.Component;

/** Şablonlarda gösterim biçimleri: {@code ${@fmt.plate(...)}}, {@code ${@fmt.phone(...)}}. */
@Component("fmt")
public class Formats {

    /** {@code 34ABC123} -> {@code 34 ABC 123} */
    public String plate(String stored) {
        return Plate.format(stored);
    }

    /** {@code 5321234567} -> {@code 0532 123 45 67} */
    public String phone(String stored) {
        return PhoneNumbers.format(stored);
    }

}
