package app.shop.web.reports;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import app.shop.payment.PaymentMethod;
import app.shop.report.DailyReportService;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Gün sonu raporu; yalnızca dükkân sahibinindir, yetki sunucuda denetlenir. */
@Controller
class DayEndController {

    /** Bundan eski günler gösterilmez (veritabanının tarih aralığı dışına çıkılmasın). */
    private static final LocalDate EARLIEST_DAY = LocalDate.of(2000, 1, 1);

    private final DailyReportService reports;

    DayEndController(DailyReportService reports) {
        this.reports = reports;
    }

    /** Bir günün raporu; gün verilmezse ya da tanınmazsa bugün. */
    @GetMapping("/rapor/gun-sonu")
    @PreAuthorize("hasRole('OWNER')")
    String dayEnd(@RequestParam(name = "gun", required = false) String day, Model model) {
        LocalDate today = LocalDate.now(DailyReportService.ISTANBUL);
        LocalDate date = parseDay(day, today);
        model.addAttribute("report", reports.forDay(date));
        model.addAttribute("methods", PaymentMethod.values());
        model.addAttribute("isToday", date.equals(today));
        model.addAttribute("previousDay", date.minusDays(1));
        model.addAttribute("nextDay", date.isBefore(today) ? date.plusDays(1) : null);
        return "rapor/gun-sonu";
    }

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
