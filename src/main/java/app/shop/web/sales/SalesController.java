package app.shop.web.sales;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;
import app.shop.sale.SaleService;

import org.springframework.security.access.prepost.PreAuthorize;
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

/**
 * Satışlar: güne göre liste, fiş sayfası ve iptal. İptal yalnızca dükkân sahibinindir;
 * yetki sunucuda denetlenir.
 */
@Controller
@RequestMapping("/satislar")
class SalesController {

    private static final String OWNER_ONLY = "hasRole('OWNER')";

    /** Gün sınırları İstanbul saatine göredir. */
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    private final SaleViews views;
    private final SaleService sales;

    SalesController(SaleViews views, SaleService sales) {
        this.views = views;
        this.sales = sales;
    }

    /** Bir günün satışları; gün verilmezse ya da tanınmazsa bugün. */
    @GetMapping
    String list(@RequestParam(name = "gun", required = false) String day, Model model) {
        LocalDate today = LocalDate.now(ISTANBUL);
        LocalDate date = parseDay(day, today);
        Instant from = date.atStartOfDay(ISTANBUL).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(ISTANBUL).toInstant();
        List<SaleViews.Row> rows = views.between(from, to);

        List<SaleViews.Row> completed = rows.stream().filter(row -> !row.cancelled()).toList();
        model.addAttribute("date", date);
        model.addAttribute("isToday", date.equals(today));
        model.addAttribute("previousDay", date.minusDays(1));
        model.addAttribute("nextDay", date.isBefore(today) ? date.plusDays(1) : null);
        model.addAttribute("rows", rows);
        model.addAttribute("completedCount", completed.size());
        model.addAttribute("completedTotal", completed.stream().map(SaleViews.Row::totalGross)
                .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add));
        return "satis/liste";
    }

    /** Fiş sayfası: satışın ayrıntısı, yazdırma ve WhatsApp'ta paylaşma. */
    @GetMapping("/{id:\\d+}")
    String detail(@PathVariable("id") long id, @AuthenticationPrincipal AppUserPrincipal user, Model model) {
        model.addAttribute("sale", views.detail(id));
        model.addAttribute("owner", user.role() == Role.OWNER);
        return "satis/fis";
    }

    @GetMapping("/{id:\\d+}/iptal")
    @PreAuthorize(OWNER_ONLY)
    String cancelForm(@PathVariable("id") long id, Model model, RedirectAttributes redirect) {
        SaleViews.Detail sale = views.detail(id);
        if (sale.cancelled()) {
            redirect.addFlashAttribute("notice", "Bu satış zaten iptal edilmiş.");
            return "redirect:/satislar/" + id;
        }
        model.addAttribute("sale", sale);
        model.addAttribute("form", new SaleCancelForm());
        return "satis/iptal";
    }

    /**
     * İptal: stok ters hareketle geri eklenir, satışa bağlı tahsilat iptal edilir, kayıt
     * silinmez. Tekrar gönderilirse satış zaten iptal olduğu için ikinci kez işlenmez.
     */
    @PostMapping("/{id:\\d+}/iptal")
    @PreAuthorize(OWNER_ONLY)
    String cancel(@PathVariable("id") long id, @ModelAttribute("form") SaleCancelForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, Model model, RedirectAttributes redirect) {
        // Önce kayıt: başka dükkânın satışı için doğrulama iletisi değil 404 dönsün.
        SaleViews.Detail sale = views.detail(id);
        form.validate(errors);
        if (errors.hasErrors()) {
            model.addAttribute("sale", sale);
            return "satis/iptal";
        }
        boolean cancelled = sales.cancel(id, form.getReason(), user.id());
        redirect.addFlashAttribute("notice", cancelled
                ? "Satış iptal edildi. Stok geri eklendi, bu satışta alınan tahsilat iptal edildi."
                : "Bu satış zaten iptal edilmiş.");
        return "redirect:/satislar/" + id;
    }

    /** Bundan eski günler gösterilmez (veritabanının tarih aralığı dışına çıkılmasın). */
    private static final LocalDate EARLIEST_DAY = LocalDate.of(2000, 1, 1);

    /** Adresteki günü ({@code 2026-11-29}) okur; yoksa, bozuksa, çok eskiyse ya da gelecekteyse bugün. */
    private static LocalDate parseDay(String day, LocalDate today) {
        if (day == null) {
            return today;
        }
        try {
            LocalDate parsed = LocalDate.parse(day);
            return parsed.isAfter(today) || parsed.isBefore(EARLIEST_DAY) ? today : parsed;
        } catch (DateTimeParseException ex) {
            return today;
        }
    }

}
