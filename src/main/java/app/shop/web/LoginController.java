package app.shop.web;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
class LoginController {

    /**
     * Giriş sayfası. Giriş yapmış kullanıcı ana ekrana gider. Form anahtarı (CSRF) geçersiz
     * olduğu için buraya gönderilen ({@code ?sure}) ama oturumu hâlâ açık kullanıcıya, son
     * işleminin kaydedilmediği ana ekranda söylenir.
     */
    @GetMapping("/giris")
    String login(@AuthenticationPrincipal AppUserPrincipal user, HttpServletRequest request,
            RedirectAttributes redirect) {
        if (user == null) {
            return "giris";
        }
        // Değersiz parametre ("?sure") genel metin temizleyicide boş sayılır; varlığına bakılır.
        if (request.getParameterMap().containsKey("sure")) {
            redirect.addFlashAttribute("warning",
                    "Sayfanın süresi dolmuştu; son işleminiz kaydedilmedi. Sayfayı yenileyip yeniden deneyin.");
        }
        // Platform yöneticisi ana sayfadan yönetime yönlendirilir; ileti kaybolmasın diye doğrudan gider.
        return user.role() == Role.PLATFORM_ADMIN ? "redirect:/yonetim" : "redirect:/";
    }

}
