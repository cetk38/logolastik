package app.shop.web.customers;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import app.shop.common.PhoneNumbers;
import app.shop.common.SearchText;
import app.shop.customer.Customer;
import app.shop.customer.CustomerData;
import app.shop.customer.CustomerRepository;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.vehicle.Plate;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleData;
import app.shop.vehicle.VehicleService;

import jakarta.persistence.EntityManager;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Müşteri ekranlarının müşteri ve aracı birlikte kullanan işleri: ad, telefon ya da
 * plakayla arama ve müşteriyi ilk aracıyla birlikte kaydetme.
 *
 * <p>Müşteri çekirdeği ({@code app.shop.customer}) aracı bilmez; ikisini burası birleştirir.
 */
@Service
public class CustomerDirectory {

    /** Bir aramada gösterilen en çok müşteri sayısı. */
    public static final int PAGE_SIZE = 50;

    // Düz SQL değil JPQL: Hibernate her iki tabloya da tenant_id koşulunu kendisi ekler.
    // Kullanılmayan ölçüt null verilir (LIKE NULL hiçbir satırla eşleşmez).
    private static final String SEARCH = """
            select c from Customer c
            where c.nameSearch like :name escape '\\'
               or c.phone like :phone escape '\\'
               or exists (select 1 from Vehicle v
                          where v.customerId = c.id and v.plate like :plate escape '\\')
            order by c.fullName, c.id
            """;

    private final EntityManager entityManager;
    private final CustomerRepository customerRepository;
    private final CustomerService customers;
    private final VehicleService vehicles;

    CustomerDirectory(EntityManager entityManager, CustomerRepository customerRepository, CustomerService customers,
            VehicleService vehicles) {
        this.entityManager = entityManager;
        this.customerRepository = customerRepository;
        this.customers = customers;
        this.vehicles = vehicles;
    }

    /**
     * Ad, telefon ya da plakada arar. Ad Türkçe harfe duyarsızdır; telefonun ve plakanın
     * bir parçası yeterlidir. Arama metni boşsa son eklenen müşteriler döner.
     */
    @Transactional(readOnly = true)
    public Result search(String query) {
        String text = query == null ? "" : query.strip();
        List<Customer> found = text.isEmpty()
                ? customerRepository.findAllByOrderByCreatedAtDescIdDesc(Limit.of(PAGE_SIZE + 1))
                : entityManager.createQuery(SEARCH, Customer.class)
                        .setParameter("name", contains(SearchText.fold(text), 1))
                        // Plakadaki rakamlar ("34 ABC 123") telefon araması sayılmasın.
                        .setParameter("phone", PhoneNumbers.looksLikePhone(text)
                                ? contains(PhoneNumbers.searchFragment(text), 3) : null)
                        .setParameter("plate", contains(Plate.searchFragment(text), 2))
                        .setMaxResults(PAGE_SIZE + 1)
                        .getResultList();

        boolean hasMore = found.size() > PAGE_SIZE;
        List<Customer> page = hasMore ? found.subList(0, PAGE_SIZE) : found;
        Map<Long, List<String>> platesByCustomer = vehicles
                .listForCustomers(page.stream().map(Customer::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(Vehicle::getCustomerId,
                        Collectors.mapping(Vehicle::getPlate, Collectors.toList())));

        List<Item> items = page.stream()
                .map(customer -> new Item(customer.getId(), customer.getFullName(), customer.getPhone(),
                        customer.getType(), platesByCustomer.getOrDefault(customer.getId(), List.of())))
                .toList();
        return new Result(items, hasMore, text.isEmpty());
    }

    /**
     * Müşteriyi, verildiyse ilk aracıyla birlikte tek işlemde kaydeder. Plaka kayıtlıysa
     * müşteri de kaydedilmez.
     *
     * @throws app.shop.vehicle.PlateAlreadyRegisteredException plaka bu dükkânda kayıtlıysa
     */
    @Transactional
    public long register(CustomerData customer, VehicleData firstVehicle) {
        long customerId = customers.create(customer);
        if (firstVehicle != null) {
            vehicles.add(customerId, firstVehicle);
        }
        return customerId;
    }

    /** {@code %parça%} kalıbı; parça çok kısaysa ölçüt kullanılmaz ({@code null}). */
    private static String contains(String fragment, int minLength) {
        return fragment.length() >= minLength ? "%" + SearchText.escapeLike(fragment) + "%" : null;
    }

    /**
     * @param hasMore gösterilenden fazla sonuç var; aramayı daraltmak gerekir
     * @param recent arama yapılmadı; son eklenenler listeleniyor
     */
    public record Result(List<Item> items, boolean hasMore, boolean recent) {
    }

    public record Item(long id, String fullName, String phone, CustomerType type, List<String> plates) {
    }

}
