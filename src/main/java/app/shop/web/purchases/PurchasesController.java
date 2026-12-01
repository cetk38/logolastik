package app.shop.web.purchases;

import static app.shop.web.purchases.NewPurchaseController.OWNER_ONLY;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import app.shop.auth.AppUserPrincipal;
import app.shop.purchase.PayablesService;
import app.shop.purchase.Purchase;
import app.shop.purchase.PurchaseService;
import app.shop.purchase.Supplier;
import app.shop.purchase.SupplierService;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Alışlar: liste, ayrıntı ve iptal. Yalnızca dükkân sahibi. */
@Controller
class PurchasesController {

    /** Listede gösterilen en çok alış. */
    static final int LIST_LIMIT = 200;

    private final PurchaseService purchases;
    private final PayablesService payables;
    private final SupplierService suppliers;

    PurchasesController(PurchaseService purchases, PayablesService payables, SupplierService suppliers) {
        this.purchases = purchases;
        this.payables = payables;
        this.suppliers = suppliers;
    }

    @GetMapping("/alislar")
    @PreAuthorize(OWNER_ONLY)
    String list(Model model) {
        LocalDate today = LocalDate.now(PurchaseViews.ISTANBUL);
        Map<Long, String> names = new HashMap<>();
        suppliers.all().forEach(supplier -> names.put(supplier.getId(), supplier.getName()));
        Map<Long, PayablesService.OpenItem> open = new HashMap<>();
        payables.overview(today).open().forEach(item -> open.put(item.purchaseId(), item));
        List<Row> rows = purchases.recent(LIST_LIMIT).stream()
                .map(purchase -> new Row(purchase, names.get(purchase.getSupplierId()), open.get(purchase.getId())))
                .toList();
        model.addAttribute("rows", rows);
        model.addAttribute("limited", rows.size() == LIST_LIMIT);
        return "alis/liste";
    }

    @GetMapping("/alislar/{id:\\d+}")
    @PreAuthorize(OWNER_ONLY)
    String detail(@PathVariable("id") long id, Model model) {
        Purchase purchase = purchases.get(id);
        Supplier supplier = suppliers.get(purchase.getSupplierId());
        LocalDate today = LocalDate.now(PurchaseViews.ISTANBUL);
        model.addAttribute("purchase", purchase);
        model.addAttribute("supplier", supplier);
        model.addAttribute("items", purchases.items(id));
        model.addAttribute("payment", purchases.paymentWith(id).orElse(null));
        model.addAttribute("openItem", payables.openItems(supplier.getId(), today).stream()
                .filter(item -> item.purchaseId() == id).findFirst().orElse(null));
        return "alis/ayrinti";
    }

    @GetMapping("/alislar/{id:\\d+}/iptal")
    @PreAuthorize(OWNER_ONLY)
    String cancelForm(@PathVariable("id") long id, Model model, RedirectAttributes redirect) {
        Purchase purchase = purchases.get(id);
        if (purchase.isCancelled()) {
            redirect.addFlashAttribute("notice", "Bu alış zaten iptal edilmiş.");
            return "redirect:/alislar/" + id;
        }
        return showCancel(purchase, new CancelReasonForm(), model);
    }

    /** İptal: kayıt silinmez, stok geri düşer, peşin ödeme iptal edilir. */
    @PostMapping("/alislar/{id:\\d+}/iptal")
    @PreAuthorize(OWNER_ONLY)
    String cancel(@PathVariable("id") long id, @ModelAttribute("form") CancelReasonForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, Model model, RedirectAttributes redirect) {
        Purchase purchase = purchases.get(id);
        if (purchase.isCancelled()) {
            redirect.addFlashAttribute("notice", "Bu alış zaten iptal edilmiş.");
            return "redirect:/alislar/" + id;
        }
        form.validate(errors);
        if (errors.hasErrors()) {
            return showCancel(purchase, form, model);
        }
        boolean cancelled = purchases.cancel(id, form.getReason(), user.id());
        redirect.addFlashAttribute("notice", cancelled
                ? "Alış iptal edildi; stok geri düştü."
                : "Bu alış zaten iptal edilmiş.");
        return "redirect:/alislar/" + id;
    }

    private String showCancel(Purchase purchase, CancelReasonForm form, Model model) {
        model.addAttribute("purchase", purchase);
        model.addAttribute("supplier", suppliers.get(purchase.getSupplierId()));
        model.addAttribute("form", form);
        return "alis/iptal";
    }

    /**
     * Listedeki satır.
     *
     * @param open açık kalan kısım; tamamı ödendiyse ya da iptalse {@code null}
     */
    public record Row(Purchase purchase, String supplierName, PayablesService.OpenItem open) {

        public BigDecimal remaining() {
            return open == null ? BigDecimal.ZERO.setScale(2) : open.remaining();
        }
    }

}
