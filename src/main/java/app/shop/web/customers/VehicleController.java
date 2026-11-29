package app.shop.web.customers;

import java.util.List;

import app.shop.customer.Customer;
import app.shop.customer.CustomerService;
import app.shop.vehicle.PlateAlreadyRegisteredException;
import app.shop.vehicle.Vehicle;
import app.shop.vehicle.VehicleService;
import app.shop.web.Htmx;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class VehicleController {

    private final VehicleService vehicles;
    private final CustomerService customers;
    private final CustomerDirectory directory;
    private final PlateConflicts plateConflicts;

    VehicleController(VehicleService vehicles, CustomerService customers, CustomerDirectory directory,
            PlateConflicts plateConflicts) {
        this.vehicles = vehicles;
        this.customers = customers;
        this.directory = directory;
        this.plateConflicts = plateConflicts;
    }

    @GetMapping("/musteriler/{customerId:\\d+}/araclar/yeni")
    String newForm(@PathVariable("customerId") long customerId, Model model) {
        model.addAttribute("customer", customers.get(customerId));
        model.addAttribute("form", new VehicleForm());
        return "araclar/form";
    }

    @PostMapping("/musteriler/{customerId:\\d+}/araclar")
    String create(@PathVariable("customerId") long customerId, @Valid @ModelAttribute("form") VehicleForm form,
            BindingResult errors, Model model, RedirectAttributes redirect) {
        Customer customer = customers.get(customerId);
        form.validate(errors);
        if (!errors.hasErrors()) {
            try {
                vehicles.add(customerId, form.toVehicleData());
                redirect.addFlashAttribute("notice", "Araç kaydedildi.");
                return "redirect:/musteriler/" + customerId;
            } catch (PlateAlreadyRegisteredException ex) {
                plateConflicts.reject(errors, model, ex.existing());
            } catch (DataIntegrityViolationException ex) {
                plateConflicts.rejectOrRethrow(errors, ex);
            }
        }
        model.addAttribute("customer", customer);
        return "araclar/form";
    }

    @GetMapping("/araclar/{id:\\d+}/duzenle")
    String editForm(@PathVariable("id") long id, Model model) {
        Vehicle vehicle = vehicles.get(id);
        model.addAttribute("vehicle", vehicle);
        model.addAttribute("customer", customers.get(vehicle.getCustomerId()));
        model.addAttribute("form", VehicleForm.from(vehicle));
        return "araclar/form";
    }

    @PostMapping("/araclar/{id:\\d+}")
    String update(@PathVariable("id") long id, @Valid @ModelAttribute("form") VehicleForm form,
            BindingResult errors, Model model, RedirectAttributes redirect) {
        Vehicle vehicle = vehicles.get(id);
        form.validate(errors);
        if (!errors.hasErrors()) {
            try {
                vehicles.update(id, form.toVehicleData());
                redirect.addFlashAttribute("notice", "Araç güncellendi.");
                return "redirect:/musteriler/" + vehicle.getCustomerId();
            } catch (PlateAlreadyRegisteredException ex) {
                plateConflicts.reject(errors, model, ex.existing());
            } catch (DataIntegrityViolationException ex) {
                plateConflicts.rejectOrRethrow(errors, ex);
            }
        }
        model.addAttribute("vehicle", vehicle);
        model.addAttribute("customer", customers.get(vehicle.getCustomerId()));
        return "araclar/form";
    }

    /** Araç el değiştirdiğinde: yeni sahibi aranır ve seçilir. */
    @GetMapping("/araclar/{id:\\d+}/aktar")
    String transferForm(@PathVariable("id") long id, @RequestParam(name = "q", required = false) String query,
            HttpServletRequest request, Model model) {
        Vehicle vehicle = vehicles.get(id);
        CustomerDirectory.Result result = directory.search(query);
        List<CustomerDirectory.Item> candidates = result.items().stream()
                .filter(item -> item.id() != vehicle.getCustomerId())
                .toList();
        model.addAttribute("vehicle", vehicle);
        model.addAttribute("owner", customers.get(vehicle.getCustomerId()));
        model.addAttribute("q", query);
        model.addAttribute("candidates", candidates);
        model.addAttribute("recent", result.recent());
        model.addAttribute("hasMore", result.hasMore());
        return Htmx.wantsFragment(request) ? "araclar/aktar :: adaylar" : "araclar/aktar";
    }

    @PostMapping("/araclar/{id:\\d+}/aktar")
    String transfer(@PathVariable("id") long id, @RequestParam("customerId") long customerId,
            RedirectAttributes redirect) {
        vehicles.transfer(id, customerId);
        redirect.addFlashAttribute("notice", "Araç bu müşteriye aktarıldı.");
        return "redirect:/musteriler/" + customerId;
    }

}
