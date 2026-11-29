package app.shop.web.customers;

import app.shop.customer.Customer;
import app.shop.customer.CustomerService;
import app.shop.vehicle.Plate;
import app.shop.vehicle.Vehicle;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.validation.Errors;

/** "Bu plaka kayıtlı" hatasını forma işler. */
@Component
class PlateConflicts {

    private static final String UNIQUE_CONSTRAINT = "vehicle_tenant_plate_key";

    private final CustomerService customers;

    PlateConflicts(CustomerService customers) {
        this.customers = customers;
    }

    /**
     * Hatayı plaka alanına yazar. Şablonun eski sahibe bağlantı ve aktarma seçeneği
     * verebilmesi için plakanın kayıtlı olduğu aracı ve sahibini modele ekler.
     */
    void reject(Errors errors, Model model, Vehicle existing) {
        Customer owner = customers.get(existing.getCustomerId());
        errors.rejectValue("plate", "taken", "Bu plaka kayıtlı: %s (%s). Araç el değiştirdiyse yeni sahibine aktarın."
                .formatted(Plate.format(existing.getPlate()), owner.getFullName()));
        model.addAttribute("plateOwner", owner);
        model.addAttribute("conflictVehicle", existing);
    }

    /**
     * Ön denetimden kaçan eşzamanlı kayıt: veritabanındaki benzersizlik kuralı yakalar.
     * Başka bir bütünlük hatasıysa yeniden fırlatılır.
     */
    void rejectOrRethrow(Errors errors, DataIntegrityViolationException ex) {
        String message = ex.getMostSpecificCause().getMessage();
        if (message == null || !message.contains(UNIQUE_CONSTRAINT)) {
            throw ex;
        }
        errors.rejectValue("plate", "taken", "Bu plaka az önce başka bir araca kaydedildi. Müşterilerde arayıp o kaydı kullanın.");
    }

}
