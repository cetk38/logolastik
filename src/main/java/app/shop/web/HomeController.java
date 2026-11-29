package app.shop.web;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class HomeController {

    @GetMapping("/")
    String home(@AuthenticationPrincipal AppUserPrincipal user) {
        if (user.role() == Role.PLATFORM_ADMIN) {
            return "redirect:/yonetim";
        }
        return "ana-sayfa";
    }

}
