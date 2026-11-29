package app.shop.web;

import app.shop.auth.AppUserPrincipal;
import app.shop.user.UserService;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Parolamı değiştir: her kullanıcı (platform yöneticisi dahil); salt okunur dükkânda da açıktır. */
@Controller
class PasswordController {

    private final UserService users;

    PasswordController(UserService users) {
        this.users = users;
    }

    @GetMapping("/parola")
    String form(Model model) {
        model.addAttribute("form", new PasswordForm());
        return "parola";
    }

    @PostMapping("/parola")
    String change(@ModelAttribute("form") PasswordForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, RedirectAttributes redirect) {
        form.validate(errors);
        if (!errors.hasErrors()
                && !users.changeOwnPassword(user.id(), form.getCurrentPassword(), form.getNewPassword())) {
            errors.rejectValue("currentPassword", "wrong", "Şu anki parola hatalı; yeniden yazın");
        }
        if (errors.hasErrors()) {
            // Parolalar sayfaya geri yazılmaz.
            form.setCurrentPassword(null);
            form.setNewPassword(null);
            form.setNewPasswordAgain(null);
            return "parola";
        }
        redirect.addFlashAttribute("notice", "Parolanız değiştirildi.");
        return "redirect:/";
    }

}
