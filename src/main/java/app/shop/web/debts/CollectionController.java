package app.shop.web.debts;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import app.shop.auth.AppUserPrincipal;
import app.shop.common.Money;
import app.shop.customer.Customer;
import app.shop.customer.CustomerService;
import app.shop.ledger.AmountExceedsDebtException;
import app.shop.ledger.LedgerService;
import app.shop.payment.Payment;
import app.shop.payment.PaymentService;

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

/**
 * Tahsilat al ve tahsilat iptali. Tahsilatı çalışan da alır; iptal yalnızca dükkân
 * sahibinindir ve yetki sunucuda denetlenir.
 */
@Controller
class CollectionController {

    /** Kayıttan sonra veresiye listesine dönülür ({@code ?donus=veresiye}). */
    static final String BACK_TO_DEBTS = "veresiye";

    private static final String OWNER_ONLY = "hasRole('OWNER')";
    private static final String DUPLICATE = "Bu tahsilat zaten kaydedilmişti; ikinci kez işlenmedi.";

    private final LedgerService ledger;
    private final PaymentService payments;
    private final CustomerService customers;

    CollectionController(LedgerService ledger, PaymentService payments, CustomerService customers) {
        this.ledger = ledger;
        this.payments = payments;
        this.customers = customers;
    }

    /**
     * @param back {@code veresiye}: kayıttan sonra veresiye listesine dönülür
     * @param all doluysa tutar alanına borcun tamamı yazılır (betik çalışmayan tarayıcı için)
     */
    @GetMapping("/musteriler/{id:\\d+}/tahsilat")
    String form(@PathVariable("id") long customerId, @RequestParam(name = "donus", required = false) String back,
            @RequestParam(name = "tamami", required = false) String all, Model model) {
        Customer customer = customers.get(customerId);
        BigDecimal debt = ledger.balance(customerId);
        CollectionForm form = new CollectionForm();
        form.setRequestId(UUID.randomUUID().toString());
        form.setBack(BACK_TO_DEBTS.equals(back) ? BACK_TO_DEBTS : null);
        if (all != null && debt.signum() > 0) {
            form.setAmount(Money.formatPlain(debt));
        }
        return show(customer, debt, form, model);
    }

    @PostMapping("/musteriler/{id:\\d+}/tahsilat")
    String collect(@PathVariable("id") long customerId, @ModelAttribute("form") CollectionForm form,
            BindingResult errors, @AuthenticationPrincipal AppUserPrincipal user, Model model,
            RedirectAttributes redirect) {
        // Önce kayıt: başka dükkânın müşterisi için doğrulama iletisi değil 404 dönsün.
        Customer customer = customers.get(customerId);
        UUID requestId = form.requestIdValue();
        // Tekrar gönderim borç denetiminden önce yakalanır: ilk tahsilat borcu kapatmış olabilir.
        if (payments.findByRequestId(requestId).isPresent()) {
            redirect.addFlashAttribute("notice", DUPLICATE);
            return redirectAfter(form, customerId);
        }
        BigDecimal debt = ledger.balance(customerId);
        form.validate(errors, debt);
        if (errors.hasErrors()) {
            return show(customer, debt, form, model);
        }
        BigDecimal amount = form.amountValue();
        try {
            LedgerService.Collected collected = ledger.collect(customerId, form.methodValue().orElseThrow(), amount,
                    form.getNote(), requestId, user.id());
            redirect.addFlashAttribute("notice", collected.duplicate() ? DUPLICATE
                    : collectedNotice(amount, collected.remainingDebt()));
        } catch (AmountExceedsDebtException ex) {
            // Denetimden sonra borç değişti (ör. aynı anda başka bir tahsilat alındı).
            CollectionForm.rejectAboveDebt(errors, ex.debt());
            return show(customer, ex.debt(), form, model);
        } catch (DataIntegrityViolationException ex) {
            // Aynı istek kimliği başka bir kayıtta: ikinci gönderim, ilk kayıt yerinde.
            Optional<Payment> existing = payments.findByRequestId(requestId);
            if (existing.isEmpty()) {
                throw ex;
            }
            redirect.addFlashAttribute("notice", DUPLICATE);
        }
        return redirectAfter(form, customerId);
    }

    @GetMapping("/tahsilatlar/{id:\\d+}/iptal")
    @PreAuthorize(OWNER_ONLY)
    String cancelForm(@PathVariable("id") long paymentId, Model model, RedirectAttributes redirect) {
        Payment payment = payments.get(paymentId);
        if (!payment.isCollection()) {
            return redirectToSale(payment, redirect);
        }
        if (payment.isCancelled()) {
            redirect.addFlashAttribute("notice", "Bu tahsilat zaten iptal edilmiş.");
            return "redirect:/musteriler/" + payment.getCustomerId();
        }
        return showCancel(payment, new CollectionCancelForm(), model);
    }

    /**
     * İptal: kayıt silinmez, tutar müşterinin borcuna geri eklenir. Tekrar gönderilirse
     * tahsilat zaten iptal olduğu için ikinci kez işlenmez.
     */
    @PostMapping("/tahsilatlar/{id:\\d+}/iptal")
    @PreAuthorize(OWNER_ONLY)
    String cancel(@PathVariable("id") long paymentId, @ModelAttribute("form") CollectionCancelForm form,
            BindingResult errors, @AuthenticationPrincipal AppUserPrincipal user, Model model,
            RedirectAttributes redirect) {
        // Önce kayıt: başka dükkânın tahsilatı için doğrulama iletisi değil 404 dönsün.
        Payment payment = payments.get(paymentId);
        if (!payment.isCollection()) {
            return redirectToSale(payment, redirect);
        }
        if (payment.isCancelled()) {
            redirect.addFlashAttribute("notice", "Bu tahsilat zaten iptal edilmiş.");
            return "redirect:/musteriler/" + payment.getCustomerId();
        }
        form.validate(errors);
        if (errors.hasErrors()) {
            return showCancel(payment, form, model);
        }
        boolean cancelled = ledger.cancelCollection(paymentId, form.getReason(), user.id());
        redirect.addFlashAttribute("notice", cancelled
                ? "Tahsilat iptal edildi; tutarı müşterinin borcuna geri eklendi."
                : "Bu tahsilat zaten iptal edilmiş.");
        return "redirect:/musteriler/" + payment.getCustomerId();
    }

    private String show(Customer customer, BigDecimal debt, CollectionForm form, Model model) {
        model.addAttribute("customer", customer);
        model.addAttribute("debt", debt);
        model.addAttribute("debtPlain", Money.formatPlain(debt));
        model.addAttribute("form", form);
        return "tahsilat/form";
    }

    private String showCancel(Payment payment, CollectionCancelForm form, Model model) {
        model.addAttribute("payment", payment);
        model.addAttribute("customer", customers.get(payment.getCustomerId()));
        model.addAttribute("form", form);
        return "tahsilat/iptal";
    }

    /** Satışla alınan para satış iptal edilerek geri alınır: kullanıcı satışa yönlendirilir. */
    private static String redirectToSale(Payment payment, RedirectAttributes redirect) {
        redirect.addFlashAttribute("warning",
                "Bu para satışla birlikte alındı; geri almak için satışı iptal edin.");
        return "redirect:/satislar/" + payment.getSaleId();
    }

    private static String redirectAfter(CollectionForm form, long customerId) {
        return form.fromDebts() ? "redirect:/veresiye" : "redirect:/musteriler/" + customerId;
    }

    private static String collectedNotice(BigDecimal amount, BigDecimal remainingDebt) {
        String collected = "Tahsilat alındı: " + Money.format(amount) + ".";
        return remainingDebt.signum() > 0
                ? collected + " Kalan borç: " + Money.format(remainingDebt) + "."
                : collected + " Borç kapandı.";
    }

}
