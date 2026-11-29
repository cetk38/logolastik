package app.shop.web.customers;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import app.shop.common.PhoneNumbers;
import app.shop.customer.Customer;
import app.shop.customer.CustomerService;
import app.shop.vehicle.Plate;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleService;

import org.springframework.stereotype.Component;
import org.springframework.ui.Model;
import org.springframework.validation.Errors;

/**
 * Formlardaki müşteri ve araç seçimi (yeni satış, yeni emanet). Seçim formun içinde taşınır;
 * bu sınıf seçim düğmelerini uygular, müşteri aramasını yapar ve seçili müşteriyi ekrana
 * hazırlar. Veritabanına yazmaz.
 *
 * <p>Şablon tarafı {@code fragments/musteri-secimi.html}: model öznitelikleri {@code picker}
 * ({@link PickerConfig}), {@code chosen} ({@link ChosenCustomer} ya da boş),
 * {@code customerHits} ve {@code customerSearched}.
 */
@Component
public class CustomerPicker {

    private static final int MAX_HITS = 20;

    private final CustomerDirectory directory;
    private final CustomerService customers;
    private final VehicleService vehicles;

    CustomerPicker(CustomerDirectory directory, CustomerService customers, VehicleService vehicles) {
        this.directory = directory;
        this.customers = customers;
        this.vehicles = vehicles;
    }

    /**
     * Müşteri seçimiyle ilgili düğmeyi uygular: {@code vehicle:{id}}, {@code customer:{id}},
     * {@code clear-customer}, {@code new-customer}, {@code search-customer}.
     *
     * @return işlem müşteri seçimine aitse {@code true} (uygulandı); değilse {@code false}
     * @throws app.shop.common.NotFoundException araç ya da müşteri yoksa ya da başka dükkâna aitse
     */
    public boolean apply(CustomerChoice form, String op, Model model) {
        if (op == null) {
            return false;
        }
        String[] parts = op.split(":", 2);
        String argument = parts.length > 1 ? parts[1] : null;
        switch (parts[0]) {
            case "vehicle" -> number(argument).ifPresent(vehicleId -> {
                Vehicle vehicle = vehicles.get(vehicleId);
                form.clearCustomer();
                form.setVehicleId(vehicle.getId());
                form.setCustomerId(vehicle.getCustomerId());
                form.setCustomerQuery(null);
            });
            case "customer" -> number(argument).ifPresent(customerId -> {
                Customer customer = customers.get(customerId);
                form.clearCustomer();
                form.setCustomerId(customer.getId());
                form.setCustomerQuery(null);
            });
            case "clear-customer" -> form.clearCustomer();
            case "new-customer" -> startNewCustomer(form);
            case "search-customer" -> {
                model.addAttribute("customerHits", search(form.getCustomerQuery()));
                model.addAttribute("customerSearched", true);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /**
     * Form yeniden çizilince müşteri kutusundaki metnin sonuçları da yeniden gösterilir. Yoksa
     * arama kutusunda Enter'a ("Ara") basmak formu yeniden çizer ve sonuçlar kaybolur.
     */
    public void keepSearchResults(CustomerChoice form, Model model) {
        boolean searchShown = form.getCustomerId() == null && form.getVehicleId() == null && !form.isNewCustomer();
        if (searchShown && form.getCustomerQuery() != null && !model.containsAttribute("customerHits")) {
            model.addAttribute("customerHits", search(form.getCustomerQuery()));
            model.addAttribute("customerSearched", true);
        }
    }

    /**
     * Müşteri ve araçlar: her araç ayrı bir satırdır (seçilince müşterisiyle birlikte gelir);
     * müşteri ayrıca araçsız da seçilebilir. Plakası aranan metinle eşleşen araçlar üstte gelir.
     */
    public List<CustomerHit> search(String query) {
        if (query == null) {
            return List.of();
        }
        List<CustomerDirectory.Item> found = directory.search(query).items();
        Map<Long, List<Vehicle>> vehiclesByCustomer = vehicles
                .listForCustomers(found.stream().map(CustomerDirectory.Item::id).toList())
                .stream().collect(Collectors.groupingBy(Vehicle::getCustomerId));
        String plateFragment = Plate.searchFragment(query);

        List<CustomerHit> hits = new ArrayList<>();
        for (CustomerDirectory.Item customer : found) {
            for (Vehicle vehicle : vehiclesByCustomer.getOrDefault(customer.id(), List.of())) {
                hits.add(new CustomerHit(customer.id(), customer.fullName(), customer.phone(), vehicle.getId(),
                        vehicle.getPlate()));
            }
            hits.add(new CustomerHit(customer.id(), customer.fullName(), customer.phone(), null, null));
        }
        Comparator<CustomerHit> plateMatchFirst = Comparator.comparing(hit -> !(hit.plate() != null
                && plateFragment.length() >= 2 && hit.plate().contains(plateFragment)));
        return hits.stream().sorted(plateMatchFirst).limit(MAX_HITS).toList();
    }

    /**
     * Seçili müşteri ve araç; araç seçiliyse müşteri aracın sahibidir (formdaki müşteri
     * kimliğine bakılmaz).
     *
     * @return seçim yoksa {@code null}
     * @throws app.shop.common.NotFoundException formdaki araç ya da müşteri yoksa ya da başka
     *         dükkâna aitse
     */
    public ChosenCustomer chosen(CustomerChoice form) {
        if (form.getVehicleId() != null) {
            Vehicle vehicle = vehicles.get(form.getVehicleId());
            Customer owner = customers.get(vehicle.getCustomerId());
            return new ChosenCustomer(owner.getId(), owner.getFullName(), owner.getPhone(), vehicle.getId(),
                    vehicle.getPlate());
        }
        if (form.getCustomerId() != null) {
            Customer customer = customers.get(form.getCustomerId());
            return new ChosenCustomer(customer.getId(), customer.getFullName(), customer.getPhone(), null, null);
        }
        return null;
    }

    /** Yeni müşteri alanlarını denetler (alanlar açık değilse bir şey yapmaz). */
    public static void validateNewCustomer(CustomerChoice form, Errors errors) {
        if (!form.isNewCustomer()) {
            return;
        }
        if (form.getNewCustomerName() == null) {
            errors.rejectValue("newCustomerName", "required", "Müşterinin adı boş olamaz");
        } else if (form.getNewCustomerName().length() > 120) {
            errors.rejectValue("newCustomerName", "tooLong", "Ad en fazla 120 karakter olabilir");
        }
        if (form.getNewCustomerPhone() != null && PhoneNumbers.normalize(form.getNewCustomerPhone()).isEmpty()) {
            errors.rejectValue("newCustomerPhone", "invalid", "Telefonu alan koduyla yazın, ör. 0532 123 45 67");
        }
        if (form.getNewPlate() != null && Plate.normalize(form.getNewPlate()).isEmpty()) {
            errors.rejectValue("newPlate", "invalid", "Plaka 2-10 harf ve rakamdan oluşmalı, ör. 34 ABC 123");
        }
    }

    /** Yeni müşteri alanlarını açar; arama kutusuna yazılan metni uygun alana taşır. */
    private static void startNewCustomer(CustomerChoice form) {
        String typed = form.getCustomerQuery();
        form.clearCustomer();
        form.setNewCustomer(true);
        if (typed == null) {
            return;
        }
        boolean hasDigit = typed.chars().anyMatch(Character::isDigit);
        if (PhoneNumbers.looksLikePhone(typed) && PhoneNumbers.normalize(typed).isPresent()) {
            form.setNewCustomerPhone(typed);
        } else if (hasDigit && Plate.normalize(typed).isPresent()) {
            form.setNewPlate(Plate.format(Plate.normalize(typed).orElseThrow()));
        } else {
            form.setNewCustomerName(typed);
        }
        form.setCustomerQuery(null);
    }

    private static Optional<Long> number(String text) {
        try {
            return text == null ? Optional.empty() : Optional.of(Long.parseLong(text));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

}
