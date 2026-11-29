package app.shop.web.tirehotel;

import java.util.Optional;
import java.util.UUID;

import app.shop.customer.CustomerData;
import app.shop.tirehotel.StorageData;
import app.shop.tirehotel.TireStorageService;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleService;
import app.shop.web.customers.CustomerDirectory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Yeni emanet ekranının kaydı: gerekiyorsa yeni müşteriyi ve aracını ya da kayıtlı müşterinin
 * yeni aracını açar, sonra emaneti yazar. Hepsi tek işlemdir; emanet yazılamazsa müşteri ve
 * araç da açılmaz.
 */
@Service
public class StorageCheckIn {

    private final TireStorageService storages;
    private final CustomerDirectory directory;
    private final VehicleService vehicles;

    StorageCheckIn(TireStorageService storages, CustomerDirectory directory, VehicleService vehicles) {
        this.storages = storages;
        this.directory = directory;
        this.vehicles = vehicles;
    }

    /**
     * @throws app.shop.common.NotFoundException müşteri ya da araç yoksa ya da başka dükkâna aitse
     * @throws app.shop.vehicle.PlateAlreadyRegisteredException yeni aracın plakası kayıtlıysa
     */
    @Transactional
    public TireStorageService.Created register(CheckIn checkIn, long actorId) {
        // Tekrar gelen istekte yeni müşteri ve araç da ikinci kez açılmasın: önce emanete bakılır.
        Optional<Long> existing = storages.findByRequestId(checkIn.requestId());
        if (existing.isPresent()) {
            return new TireStorageService.Created(existing.get(), true);
        }

        long customerId;
        long vehicleId;
        if (checkIn.vehicleId() != null) {
            // Araç seçiliyse müşteri aracın sahibidir; formdan gelen müşteri kimliğine bakılmaz.
            Vehicle vehicle = vehicles.get(checkIn.vehicleId());
            customerId = vehicle.getCustomerId();
            vehicleId = vehicle.getId();
        } else {
            // Yeni aracın ebadı emanetteki ebattır; sonraki işlemlerde araçtan dolu gelir.
            Optional<Vehicle> registered = vehicles.findByPlate(checkIn.newPlate());
            if (checkIn.newCustomer() == null && registered.isPresent()
                    && registered.get().getCustomerId().equals(checkIn.customerId())) {
                // Yazılan plaka zaten seçili müşterinin aracı: yeni araç açılmaz, o araç kullanılır.
                customerId = checkIn.customerId();
                vehicleId = registered.get().getId();
            } else {
                VehicleData newVehicle = new VehicleData(checkIn.newPlate(), null, checkIn.data().tireSize(), null);
                customerId = checkIn.newCustomer() != null
                        ? directory.register(checkIn.newCustomer(), newVehicle)
                        : addVehicle(checkIn.customerId(), newVehicle);
                vehicleId = vehicles.findByPlate(checkIn.newPlate()).map(Vehicle::getId).orElseThrow();
            }
        }
        return storages.checkIn(customerId, vehicleId, checkIn.data(), checkIn.requestId(), actorId);
    }

    private long addVehicle(Long customerId, VehicleData vehicle) {
        if (customerId == null) {
            throw new IllegalArgumentException("Emanet için müşteri ve araç gerekli");
        }
        vehicles.add(customerId, vehicle);
        return customerId;
    }

    /**
     * Emanet isteği. Üç yoldan biri: kayıtlı araç ({@code vehicleId}); kayıtlı müşteri ve yeni
     * aracı ({@code customerId} ve {@code newPlate}); yeni müşteri ve aracı ({@code newCustomer}
     * ve {@code newPlate}).
     *
     * @param newPlate saklama biçiminde plaka
     */
    public record CheckIn(Long customerId, Long vehicleId, CustomerData newCustomer, String newPlate,
            StorageData data, UUID requestId) {
    }

}
