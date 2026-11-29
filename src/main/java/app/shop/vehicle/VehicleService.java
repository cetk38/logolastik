package app.shop.vehicle;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import app.shop.common.NotFoundException;
import app.shop.customer.CustomerService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class VehicleService {

    private final VehicleRepository vehicles;
    private final CustomerService customers;

    VehicleService(VehicleRepository vehicles, CustomerService customers) {
        this.vehicles = vehicles;
        this.customers = customers;
    }

    /**
     * Plakadan araç bulur. Plaka nasıl yazılırsa yazılsın ({@code 34abc123},
     * {@code 34 ABC 123}, {@code 34-abc-123}) aynı araç bulunur.
     */
    @Transactional(readOnly = true)
    public Optional<Vehicle> findByPlate(String plateAsTyped) {
        return Plate.normalize(plateAsTyped).flatMap(vehicles::findByPlate);
    }

    /** @throws NotFoundException araç yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public Vehicle get(long id) {
        return vehicles.findById(id).orElseThrow(NotFoundException::new);
    }

    @Transactional(readOnly = true)
    public List<Vehicle> listForCustomer(long customerId) {
        return vehicles.findByCustomerIdOrderByPlate(customerId);
    }

    @Transactional(readOnly = true)
    public List<Vehicle> listForCustomers(Collection<Long> customerIds) {
        return customerIds.isEmpty() ? List.of() : vehicles.findByCustomerIdInOrderByPlate(customerIds);
    }

    /**
     * @throws NotFoundException müşteri yoksa ya da başka dükkâna aitse
     * @throws PlateAlreadyRegisteredException plaka bu dükkânda kayıtlıysa
     */
    @Transactional
    public long add(long customerId, VehicleData data) {
        customers.get(customerId);
        requirePlateIsFree(data.plate(), null);
        Vehicle vehicle = new Vehicle(customerId, data.plate());
        apply(vehicle, data);
        return vehicles.saveAndFlush(vehicle).getId();
    }

    /**
     * @throws NotFoundException araç yoksa ya da başka dükkâna aitse
     * @throws PlateAlreadyRegisteredException yeni plaka bu dükkânda başka araçta kayıtlıysa
     */
    @Transactional
    public void update(long id, VehicleData data) {
        Vehicle vehicle = get(id);
        requirePlateIsFree(data.plate(), id);
        vehicle.setPlate(data.plate());
        apply(vehicle, data);
        vehicles.flush();
    }

    /**
     * Aracı başka müşteriye aktarır (araç el değiştirdiğinde).
     *
     * @throws NotFoundException araç ya da yeni müşteri yoksa ya da başka dükkâna aitse
     */
    @Transactional
    public void transfer(long id, long newCustomerId) {
        Vehicle vehicle = get(id);
        customers.get(newCustomerId);
        vehicle.setCustomerId(newCustomerId);
    }

    private void requirePlateIsFree(String plate, Long exceptVehicleId) {
        vehicles.findByPlate(plate)
                .filter(existing -> !existing.getId().equals(exceptVehicleId))
                .ifPresent(existing -> {
                    throw new PlateAlreadyRegisteredException(existing);
                });
    }

    private static void apply(Vehicle vehicle, VehicleData data) {
        vehicle.setDescription(data.description());
        vehicle.setTireSize(data.tireSize());
        vehicle.setNote(data.note());
    }

}
