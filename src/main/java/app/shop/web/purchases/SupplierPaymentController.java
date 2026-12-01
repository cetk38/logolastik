package app.shop.web.purchases;

import static app.shop.web.purchases.NewPurchaseController.OWNER_ONLY;

import java.math.BigDecimal;
import java.util.UUID;

import app.shop.auth.AppUserPrincipal;
import app.shop.common.Money;
import app.shop.purchase.AmountExceedsPayableException;
import app.shop.purchase.PayablesService;
import app.shop.purchase.Supplier;
import app.shop.purchase.SupplierPayment;
import app.shop.purchase.SupplierService;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Tedarikçiye ödeme ve ödeme iptali. Yalnızca dükkân sahibi. */
@Controller
class SupplierPaymentController {

    private static final String DUPLICATE = "Bu ödeme zaten kaydedilmişti; ikinci kez işlenmedi.";

    private final PayablesService payables;
    private final SupplierService suppliers;

    SupplierPaymentController(PayablesService payables, SupplierService suppliers) {
        this.payables = payables;
        this.suppliers = suppliers;
    }

    /** @param all doluysa tutar alanına borcun tamamı yazılır (betik çalışmayan tarayıcı için) */
    @GetMapping("/tedarikciler/{id:\\d+}/odeme")
    @PreAuthorize(OWNER_ONLY)
    String form(@PathVariable("id") long supplierId, @RequestParam(name = "tamami", required = false) String all,
            Model model) {
        Supplier supplier = suppliers.get(supplierId);
        BigDecimal payable = payables.balance(supplierId);
        SupplierPaymentForm form = new SupplierPaymentForm();
        form.setRequestId(UUID.randomUUID().toString());
        if (all != null && payable.signum() > 0) {
            form.setAmount(Money.formatPlain(payable));
        }
        return show(supplier, payable, form, model);
    }

    @PostMapping("/tedarikciler/{id:\\d+}/odeme")
    @PreAuthorize(OWNER_ONLY)
    String pay(@PathVariable("id") long supplierId, @ModelAttribute("form") SupplierPaymentForm form,
            BindingResult errors, @AuthenticationPrincipal AppUserPrincipal user, Model model,
            RedirectAttributes redirect) {
        // Önce kayıt: başka dükkânın tedarikçisi için doğrulama iletisi değil 404 dönsün.
        Supplier supplier = suppliers.get(supplierId);
        UUID requestId = form.requestIdValue();
        // Tekrar gönderim borç denetiminden önce yakalanır: ilk ödeme borcu kapatmış olabilir.
        if (payables.findPaymentByRequestId(requestId).isPresent()) {
            redirect.addFlashAttribute("notice", DUPLICATE);
            return "redirect:/tedarikciler/" + supplierId;
        }
        BigDecimal payable = payables.balance(supplierId);
        form.validate(errors, payable);
        if (errors.hasErrors()) {
            return show(supplier, payable, form, model);
        }
        BigDecimal amount = form.amountValue();
        try {
            PayablesService.Paid paid = payables.pay(supplierId, form.methodValue().orElseThrow(), amount,
                    form.getNote(), requestId, user.id());
            redirect.addFlashAttribute("notice", paid.duplicate() ? DUPLICATE
                    : paid.remainingPayable().signum() > 0
                            ? "%s ödendi. Kalan borç %s.".formatted(Money.format(amount),
                                    Money.format(paid.remainingPayable()))
                            : "%s ödendi. Tedarikçiye borç kalmadı.".formatted(Money.format(amount)));
        } catch (AmountExceedsPayableException ex) {
            // Denetimden sonra borç değişti (ör. aynı anda başka bir ödeme yazıldı).
            SupplierPaymentForm.rejectAbovePayable(errors, ex.payable());
            return show(supplier, ex.payable(), form, model);
        } catch (DataIntegrityViolationException ex) {
            if (payables.findPaymentByRequestId(requestId).isEmpty()) {
                throw ex;
            }
            redirect.addFlashAttribute("notice", DUPLICATE);
        }
        return "redirect:/tedarikciler/" + supplierId;
    }

    @GetMapping("/tedarikci-odemeleri/{id:\\d+}/iptal")
    @PreAuthorize(OWNER_ONLY)
    String cancelForm(@PathVariable("id") long paymentId, Model model, RedirectAttributes redirect) {
        SupplierPayment payment = payables.getPayment(paymentId);
        String refused = refusal(payment, redirect);
        if (refused != null) {
            return refused;
        }
        return showCancel(payment, new CancelReasonForm(), model);
    }

    /** İptal: kayıt silinmez, tutar tedarikçiye borca geri eklenir. */
    @PostMapping("/tedarikci-odemeleri/{id:\\d+}/iptal")
    @PreAuthorize(OWNER_ONLY)
    String cancel(@PathVariable("id") long paymentId, @ModelAttribute("form") CancelReasonForm form,
            BindingResult errors, @AuthenticationPrincipal AppUserPrincipal user, Model model,
            RedirectAttributes redirect) {
        SupplierPayment payment = payables.getPayment(paymentId);
        String refused = refusal(payment, redirect);
        if (refused != null) {
            return refused;
        }
        form.validate(errors);
        if (errors.hasErrors()) {
            return showCancel(payment, form, model);
        }
        boolean cancelled = payables.cancelPayment(paymentId, form.getReason(), user.id());
        redirect.addFlashAttribute("notice", cancelled
                ? "Ödeme iptal edildi; tutarı tedarikçiye borca geri eklendi."
                : "Bu ödeme zaten iptal edilmiş.");
        return "redirect:/tedarikciler/" + payment.getSupplierId();
    }

    /** İptal edilemeyen ödemede yönlendirme; edilebiliyorsa {@code null}. */
    private static String refusal(SupplierPayment payment, RedirectAttributes redirect) {
        if (payment.isWithPurchase()) {
            redirect.addFlashAttribute("warning",
                    "Bu ödeme peşin alışla birlikte yapıldı; geri almak için alışı iptal edin.");
            return "redirect:/alislar/" + payment.getPurchaseId();
        }
        if (payment.isCancelled()) {
            redirect.addFlashAttribute("notice", "Bu ödeme zaten iptal edilmiş.");
            return "redirect:/tedarikciler/" + payment.getSupplierId();
        }
        return null;
    }

    private String show(Supplier supplier, BigDecimal payable, SupplierPaymentForm form, Model model) {
        model.addAttribute("supplier", supplier);
        model.addAttribute("payable", payable);
        model.addAttribute("payablePlain", Money.formatPlain(payable.max(BigDecimal.ZERO)));
        model.addAttribute("form", form);
        return "tedarikciler/odeme";
    }

    private String showCancel(SupplierPayment payment, CancelReasonForm form, Model model) {
        model.addAttribute("payment", payment);
        model.addAttribute("supplier", suppliers.get(payment.getSupplierId()));
        model.addAttribute("form", form);
        return "tedarikciler/odeme-iptal";
    }

}
