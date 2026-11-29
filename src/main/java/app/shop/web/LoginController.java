package app.shop.web;

import app.shop.auth.AppUserPrincipal;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class LoginController {

    @GetMapping("/giris")
    String login(@AuthenticationPrincipal AppUserPrincipal user) {
        if (user != null) {
            return "redirect:/";
        }
        return "giris";
    }

}
