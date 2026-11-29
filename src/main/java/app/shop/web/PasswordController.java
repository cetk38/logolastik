package app.shop.web;

import java.beans.PropertyEditorSupport;
import java.time.Instant;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.AuthSession;
import app.shop.auth.LoginAttempts;
import app.shop.auth.Role;
import app.shop.user.UserService;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Parolamı değiştir: her kullanıcı (platform yöneticisi dahil); salt okunur dükkânda da açıktır.
 * Şu anki parolanın denenmesi girişteki gibi sınırlıdır ({@link LoginAttempts}): ele geçirilmiş
 * bir oturumla parola tahmin edilemesin.
 */
@Controller
class PasswordController {

    private static final String LOCKED = "Çok fazla hatalı deneme. %d dakika sonra yeniden deneyin.";

    private final UserService users;
    private final LoginAttempts attempts;

    PasswordController(UserService users, LoginAttempts attempts) {
        this.users = users;
        this.attempts = attempts;
    }

    /**
     * Parola alanları olduğu gibi bağlanır: genel temizleyici ({@code FormBindingAdvice})
     * boşlukları siler, girişte ise parola ham karşılaştırılır. Buradaki kayıt sonra çalıştığı
     * için onun yerine geçer.
     */
    @InitBinder
    void keepPasswordsRaw(WebDataBinder binder) {
        binder.registerCustomEditor(String.class, new PropertyEditorSupport() {
            @Override
            public void setAsText(String text) {
                setValue(text);
            }
        });
    }

    @GetMapping("/parola")
    String form(Model model) {
        model.addAttribute("form", new PasswordForm());
        return "parola";
    }

    @PostMapping("/parola")
    String change(@ModelAttribute("form") PasswordForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, HttpServletRequest request, RedirectAttributes redirect) {
        form.validate(errors);
        if (!errors.hasErrors()) {
            // Deneme hakkı parola denetlenmeden önce ayrılır: aynı anda gönderilen istekler de
            // sınırı aşamaz; kilitliyken doğru parola da denenmez.
            if (!attempts.tryPasswordChange(user.id())) {
                errors.rejectValue("currentPassword", "locked", LOCKED.formatted(attempts.lockoutMinutes()));
            } else if (users.changeOwnPassword(user.id(), form.getCurrentPassword(), form.getNewPassword())) {
                attempts.passwordChangeSucceeded(user.id());
            } else {
                boolean lockedNow = attempts.passwordChangeFailed(user.id());
                errors.rejectValue("currentPassword", "wrong",
                        lockedNow ? LOCKED.formatted(attempts.lockoutMinutes()) : "Şu anki parola hatalı; yeniden yazın");
            }
        }
        if (errors.hasErrors()) {
            // Parolalar sayfaya geri yazılmaz.
            form.setCurrentPassword(null);
            form.setNewPassword(null);
            form.setNewPasswordAgain(null);
            return "parola";
        }
        // Bu oturum açık kalır, kimliği yenilenir; başka cihazlardaki oturumlar bir sonraki
        // isteklerinde kapanır (bkz. ShopAccessInterceptor).
        request.changeSessionId();
        request.getSession().setAttribute(AuthSession.LOGIN_AT, Instant.now());
        redirect.addFlashAttribute("notice", "Parolanız değiştirildi. Başka cihazlardaki oturumlarınız kapatıldı.");
        // Platform yöneticisi ana sayfadan yönetime yönlendirilir; ileti kaybolmasın diye doğrudan gider.
        return user.role() == Role.PLATFORM_ADMIN ? "redirect:/yonetim" : "redirect:/";
    }

}
