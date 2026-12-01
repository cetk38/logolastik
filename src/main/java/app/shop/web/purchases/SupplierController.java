package app.shop.web.purchases;

import static app.shop.web.purchases.NewPurchaseController.OWNER_ONLY;

import java.time.LocalDate;
import java.util.List;

import app.shop.purchase.PayablesService;
import app.shop.purchase.Supplier;
import app.shop.purchase.SupplierService;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Tedarikçiler: liste, kart (borç, vadeler, ekstre), yeni ve düzenle. Yalnızca dükkân sahibi. */
@Controller
class SupplierController {

    private final SupplierService suppliers;
    private final PayablesService payables;

    SupplierController(SupplierService suppliers, PayablesService payables) {
        this.suppliers = suppliers;
        this.payables = payables;
    }

    @GetMapping("/tedarikciler")
    @PreAuthorize(OWNER_ONLY)
    String list(Model model) {
        LocalDate today = LocalDate.now(PurchaseViews.ISTANBUL);
        model.addAttribute("suppliers", suppliers.all());
        model.addAttribute("payables", payables.overview(today));
        model.addAttribute("today", today);
        return "tedarikciler/liste";
    }

    @GetMapping("/tedarikciler/yeni")
    @PreAuthorize(OWNER_ONLY)
    String newForm(Model model) {
        model.addAttribute("form", new SupplierForm());
        return "tedarikciler/form";
    }

    @PostMapping("/tedarikciler")
    @PreAuthorize(OWNER_ONLY)
    String create(@ModelAttribute("form") SupplierForm form, BindingResult errors, RedirectAttributes redirect) {
        form.validate(errors);
        if (errors.hasErrors()) {
            return "tedarikciler/form";
        }
        long id = suppliers.create(form.data());
        redirect.addFlashAttribute("notice", "Tedarikçi kaydedildi.");
        return "redirect:/tedarikciler/" + id;
    }

    /** Tedarikçi kartı: borç, açık vadeler, hesap ekstresi. */
    @GetMapping("/tedarikciler/{id:\\d+}")
    @PreAuthorize(OWNER_ONLY)
    String detail(@PathVariable("id") long id, Model model) {
        Supplier supplier = suppliers.get(id);
        LocalDate today = LocalDate.now(PurchaseViews.ISTANBUL);
        List<PayablesService.OpenItem> open = payables.openItems(id, today);
        model.addAttribute("supplier", supplier);
        model.addAttribute("balance", payables.balance(id));
        model.addAttribute("open", open);
        model.addAttribute("statement", payables.statement(id));
        return "tedarikciler/ayrinti";
    }

    @GetMapping("/tedarikciler/{id:\\d+}/duzenle")
    @PreAuthorize(OWNER_ONLY)
    String editForm(@PathVariable("id") long id, Model model) {
        Supplier supplier = suppliers.get(id);
        model.addAttribute("supplier", supplier);
        model.addAttribute("form", SupplierForm.of(supplier));
        return "tedarikciler/form";
    }

    @PostMapping("/tedarikciler/{id:\\d+}")
    @PreAuthorize(OWNER_ONLY)
    String update(@PathVariable("id") long id, @ModelAttribute("form") SupplierForm form, BindingResult errors,
            Model model, RedirectAttributes redirect) {
        // Önce kayıt: başka dükkânın tedarikçisi için doğrulama iletisi değil 404 dönsün.
        Supplier supplier = suppliers.get(id);
        form.validate(errors);
        if (errors.hasErrors()) {
            model.addAttribute("supplier", supplier);
            return "tedarikciler/form";
        }
        suppliers.update(id, form.data());
        redirect.addFlashAttribute("notice", "Tedarikçi güncellendi.");
        return "redirect:/tedarikciler/" + id;
    }

}
