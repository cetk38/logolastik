package app.shop.web;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;
import app.shop.report.DailyReportService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class HomeController {

    private final DailyReportService reports;

    HomeController(DailyReportService reports) {
        this.reports = reports;
    }

    /** Ana ekran: dört ana işlem ve bugünün özeti (sahip de çalışan da görür). */
    @GetMapping("/")
    String home(@AuthenticationPrincipal AppUserPrincipal user, Model model) {
        if (user.role() == Role.PLATFORM_ADMIN) {
            return "redirect:/yonetim";
        }
        model.addAttribute("today", reports.today());
        return "ana-sayfa";
    }

}
