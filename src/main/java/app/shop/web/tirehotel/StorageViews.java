package app.shop.web.tirehotel;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import app.shop.customer.Customer;
import app.shop.customer.CustomerRepository;
import app.shop.tire.Season;
import app.shop.tirehotel.StorageStatus;
import app.shop.tirehotel.TireStorage;
import app.shop.tirehotel.TireStorageService;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Emanetin ekranda ve etikette gösterilen hâli: plaka, müşteri adı, kimin aldığı ve teslim ettiği. */
@Service
public class StorageViews {

    /** Listede gösterilen en çok kayıt; fazlası için arama daraltılır. */
    public static final int PAGE_SIZE = 50;

    private final TireStorageService storages;
    private final CustomerRepository customers;
    private final VehicleRepository vehicles;
    private final AppUserRepository users;

    StorageViews(TireStorageService storages, CustomerRepository customers, VehicleRepository vehicles,
            AppUserRepository users) {
        this.storages = storages;
        this.customers = customers;
        this.vehicles = vehicles;
        this.users = users;
    }

    /** @throws app.shop.common.NotFoundException kayıt yoksa ya da başka dükkâna aitse */
    @Transactional(readOnly = true)
    public Detail detail(long id) {
        return detail(storages.get(id));
    }

    @Transactional(readOnly = true)
    public Detail detail(TireStorage storage) {
        Customer customer = customers.findById(storage.getCustomerId()).orElseThrow();
        Vehicle vehicle = vehicles.findById(storage.getVehicleId()).orElseThrow();
        Map<Long, String> names = users.findAllById(Stream.of(storage.getCreatedBy(), storage.getReturnedBy())
                        .filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
        return new Detail(storage.getId(), storage.getStorageNo(), storage.getStatus(), storage.getShelfCode(),
                vehicle.getId(), vehicle.getPlate(), customer.getId(), customer.getFullName(), customer.getPhone(),
                storage.getTireSize(), storage.getBrand(), storage.getSeason(), storage.getQuantity(),
                storage.isWithRims(), storage.getTreadDepthMm(), storage.getNote(), storage.getCheckedInAt(),
                names.get(storage.getCreatedBy()), storage.getCheckedOutAt(), names.get(storage.getReturnedBy()),
                storage.getLabelToken(), vehicle.getCustomerId());
    }

    /**
     * Listedeki kayıtlar.
     *
     * @return en çok {@link #PAGE_SIZE} satır; fazlası varsa {@code hasMore}
     */
    @Transactional(readOnly = true)
    public Page search(StorageStatus status, String query) {
        List<TireStorage> found = storages.search(status, query, PAGE_SIZE + 1);
        boolean hasMore = found.size() > PAGE_SIZE;
        return new Page(rows(hasMore ? found.subList(0, PAGE_SIZE) : found), hasMore);
    }

    /** Müşterinin rafta duran takımları (müşteri sayfası için). */
    @Transactional(readOnly = true)
    public List<Row> storedForCustomer(long customerId) {
        return rows(storages.storedForCustomer(customerId));
    }

    /** Verilen rafta duran takımlar; {@code exceptId} kaydı (düzenlenen) dışarıda kalır. */
    @Transactional(readOnly = true)
    public List<Row> storedOnShelf(String shelfCode, Long exceptId) {
        return rows(storages.storedOnShelf(shelfCode).stream()
                .filter(storage -> !storage.getId().equals(exceptId))
                .toList());
    }

    private List<Row> rows(List<TireStorage> found) {
        Map<Long, Customer> customersById = customers
                .findAllById(found.stream().map(TireStorage::getCustomerId).distinct().toList())
                .stream().collect(Collectors.toMap(Customer::getId, Function.identity()));
        Map<Long, Vehicle> vehiclesById = vehicles
                .findAllById(found.stream().map(TireStorage::getVehicleId).distinct().toList())
                .stream().collect(Collectors.toMap(Vehicle::getId, Function.identity()));
        return found.stream()
                .map(storage -> new Row(storage.getId(), storage.getStorageNo(), storage.getShelfCode(),
                        vehiclesById.get(storage.getVehicleId()).getPlate(),
                        customersById.get(storage.getCustomerId()).getFullName(), storage.getTireSize(),
                        storage.getSeason(), storage.getQuantity(), storage.isWithRims(), storage.getCheckedInAt(),
                        storage.getCheckedOutAt()))
                .toList();
    }

    /**
     * Emanetin ayrıntısı.
     *
     * @param plate saklama biçiminde plaka
     * @param returnedByName teslim eden; teslim edilmediyse {@code null}
     */
    public record Detail(long id, long storageNo, StorageStatus status, String shelfCode, long vehicleId,
            String plate, long customerId, String customerName, String customerPhone, String tireSize,
            String brand, Season season, int quantity, boolean withRims, BigDecimal treadDepthMm, String note,
            Instant checkedInAt, String createdByName, Instant checkedOutAt, String returnedByName,
            String labelToken, long vehicleOwnerId) {

        public boolean returned() {
            return status == StorageStatus.RETURNED;
        }

        /** Araç hâlâ emanetin müşterisinde mi (devredilmediyse satış araçla birlikte açılır)? */
        public boolean vehicleStillOwned() {
            return vehicleOwnerId == customerId;
        }

    }

    /** Listedeki bir satır. */
    public record Row(long id, long storageNo, String shelfCode, String plate, String customerName, String tireSize,
            Season season, int quantity, boolean withRims, Instant checkedInAt, Instant checkedOutAt) {
    }

    /** @param hasMore gösterilenden fazla kayıt var; aramayı daraltmak gerekir */
    public record Page(List<Row> rows, boolean hasMore) {
    }

}
