package app.shop.web.customers;

import java.util.List;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;
import app.shop.common.PhoneNumbers;
import app.shop.customer.Customer;
import app.shop.customer.CustomerService;
import app.shop.ledger.LedgerService;
import app.shop.vehicle.PlateAlreadyRegisteredException;
import app.shop.vehicle.VehicleService;
import app.shop.web.Htmx;
import app.shop.web.tirehotel.StorageViews;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/musteriler")
class CustomerController {

    private final CustomerDirectory directory;
    private final CustomerService customers;
    private final VehicleService vehicles;
    private final PlateConflicts plateConflicts;
    private final LedgerService ledger;
    private final StorageViews storages;

    CustomerController(CustomerDirectory directory, CustomerService customers, VehicleService vehicles,
            PlateConflicts plateConflicts, LedgerService ledger, StorageViews storages) {
        this.directory = directory;
        this.customers = customers;
        this.vehicles = vehicles;
        this.plateConflicts = plateConflicts;
        this.ledger = ledger;
        this.storages = storages;
    }

    @GetMapping
    String list(@RequestParam(name = "q", required = false) String query, HttpServletRequest request, Model model) {
        model.addAttribute("q", query);
        model.addAttribute("result", directory.search(query));
        return Htmx.wantsFragment(request) ? "musteriler/liste :: sonuclar" : "musteriler/liste";
    }

    @GetMapping("/yeni")
    String newForm(Model model) {
        model.addAttribute("form", new CustomerForm());
        return "musteriler/form";
    }

    @PostMapping
    String create(@Valid @ModelAttribute("form") CustomerForm form, BindingResult errors, Model model,
            RedirectAttributes redirect) {
        form.validate(errors);
        if (!errors.hasErrors()) {
            try {
                long id = directory.register(form.toCustomerData(), form.toVehicleData().orElse(null));
                redirect.addFlashAttribute("notice", "Müşteri kaydedildi.");
                return "redirect:/musteriler/" + id;
            } catch (PlateAlreadyRegisteredException ex) {
                plateConflicts.reject(errors, model, ex.existing());
            } catch (DataIntegrityViolationException ex) {
                plateConflicts.rejectOrRethrow(errors, ex);
            }
        }
        model.addAttribute("showMore", true);
        return "musteriler/form";
    }

    /** Müşteri sayfası: bilgiler, araçlar, bakiye ve hesap ekstresi. */
    @GetMapping("/{id:\\d+}")
    String detail(@PathVariable("id") long id, @AuthenticationPrincipal AppUserPrincipal user, Model model) {
        model.addAttribute("customer", customers.get(id));
        model.addAttribute("vehicles", vehicles.listForCustomer(id));
        model.addAttribute("account", ledger.statement(id, LedgerService.STATEMENT_LIMIT));
        model.addAttribute("storedTires", storages.storedForCustomer(id));
        // Tahsilat iptali yalnızca dükkân sahibinindir; yetki sunucuda da denetlenir.
        model.addAttribute("owner", user.role() == Role.OWNER);
        return "musteriler/ayrinti";
    }

    @GetMapping("/{id:\\d+}/duzenle")
    String editForm(@PathVariable("id") long id, Model model) {
        Customer customer = customers.get(id);
        model.addAttribute("customer", customer);
        model.addAttribute("form", CustomerForm.from(customer));
        model.addAttribute("showMore", true);
        return "musteriler/form";
    }

    @PostMapping("/{id:\\d+}")
    String update(@PathVariable("id") long id, @Valid @ModelAttribute("form") CustomerForm form,
            BindingResult errors, Model model, RedirectAttributes redirect) {
        // Önce kayıt: başka dükkânın müşterisi için doğrulama iletisi değil 404 dönsün.
        Customer customer = customers.get(id);
        // Düzenleme ekranında araç alanları yoktur.
        form.setPlate(null);
        form.setVehicleDescription(null);
        form.setTireSize(null);
        form.validate(errors);
        if (errors.hasErrors()) {
            model.addAttribute("customer", customer);
            model.addAttribute("showMore", true);
            return "musteriler/form";
        }
        customers.update(id, form.toCustomerData());
        redirect.addFlashAttribute("notice", "Müşteri güncellendi.");
        return "redirect:/musteriler/" + id;
    }

    /** Telefon yazılırken: aynı numarayla kayıtlı müşteri varsa uyarır (kaydı engellemez). */
    @GetMapping("/denetim/telefon")
    String phoneHint(@RequestParam(name = "phone", required = false) String phone,
            @RequestParam(name = "except", required = false) Long exceptCustomerId, Model model) {
        List<Customer> matches = PhoneNumbers.normalize(phone)
                .map(customers::findByPhone)
                .orElse(List.of())
                .stream()
                .filter(customer -> !customer.getId().equals(exceptCustomerId))
                .toList();
        model.addAttribute("matches", matches);
        return "musteriler/denetim :: telefon";
    }

    /** Plaka yazılırken: plaka kayıtlıysa sahibini gösterir. */
    @GetMapping("/denetim/plaka")
    String plateHint(@RequestParam(name = "plate", required = false) String plate,
            @RequestParam(name = "except", required = false) Long exceptVehicleId, Model model) {
        vehicles.findByPlate(plate)
                .filter(vehicle -> !vehicle.getId().equals(exceptVehicleId))
                .ifPresent(vehicle -> {
                    model.addAttribute("vehicle", vehicle);
                    model.addAttribute("owner", customers.get(vehicle.getCustomerId()));
                });
        return "musteriler/denetim :: plaka";
    }

}
