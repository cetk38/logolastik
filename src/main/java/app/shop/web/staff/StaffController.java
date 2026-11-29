package app.shop.web.staff;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;
import app.shop.user.AppUser;
import app.shop.user.UserService;
import app.shop.web.PhoneTaken;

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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Çalışanlar (yalnızca dükkân sahibi): liste, ekleme, pasife alma ve yeniden etkinleştirme,
 * parola sıfırlama. Yeni ve sıfırlanan hesaba geçici parola üretilir ve bir kez gösterilir.
 */
@Controller
@RequestMapping("/calisanlar")
@PreAuthorize("hasRole('OWNER')")
class StaffController {

    private final UserService users;

    StaffController(UserService users) {
        this.users = users;
    }

    @GetMapping
    String list(@AuthenticationPrincipal AppUserPrincipal owner, Model model) {
        model.addAttribute("users", users.listForShop(owner.tenantId()));
        return "calisanlar/liste";
    }

    @GetMapping("/yeni")
    String newForm(Model model) {
        model.addAttribute("form", new StaffForm());
        return "calisanlar/yeni";
    }

    @PostMapping
    String create(@ModelAttribute("form") StaffForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal owner, RedirectAttributes redirect) {
        form.validate(errors);
        if (!errors.hasErrors()) {
            // Numara bu dükkânda kayıtlıysa ne yapılacağı söylenir (başka dükkân hakkında bir şey söylenmez).
            AppUser existing = users.findVisibleByPhone(form.phoneValue()).orElse(null);
            if (existing != null) {
                errors.rejectValue("phone", "taken", existing.isActive()
                        ? "Bu numara dükkânınızdaki %s hesabında kayıtlı".formatted(existing.getFullName())
                        : "Bu numara dükkânınızdaki %s hesabında kayıtlı; hesap pasif, listeden Etkinleştir'e dokunun"
                                .formatted(existing.getFullName()));
                return "calisanlar/yeni";
            }
            try {
                UserService.Issued issued = users.create(owner.tenantId(), form.getFullName(), form.phoneValue(),
                        Role.STAFF);
                redirect.addFlashAttribute("issued", issued);
                redirect.addFlashAttribute("notice", "Çalışan eklendi.");
                return "redirect:/calisanlar";
            } catch (DataIntegrityViolationException ex) {
                if (!PhoneTaken.is(ex)) {
                    throw ex;
                }
                errors.rejectValue("phone", "taken", PhoneTaken.MESSAGE);
            }
        }
        return "calisanlar/yeni";
    }

    /** Pasife alınan çalışan giriş yapamaz; açık oturumu bir sonraki isteğinde kapanır. */
    @PostMapping("/{id:\\d+}/pasif")
    String deactivate(@PathVariable("id") long id, RedirectAttributes redirect) {
        AppUser user = staff(id);
        users.setStaffActive(id, false);
        redirect.addFlashAttribute("notice", user.getFullName() + " pasife alındı; artık giriş yapamaz.");
        return "redirect:/calisanlar";
    }

    @PostMapping("/{id:\\d+}/etkin")
    String activate(@PathVariable("id") long id, RedirectAttributes redirect) {
        AppUser user = staff(id);
        users.setStaffActive(id, true);
        redirect.addFlashAttribute("notice", user.getFullName() + " yeniden etkinleştirildi.");
        return "redirect:/calisanlar";
    }

    @PostMapping("/{id:\\d+}/parola")
    String resetPassword(@PathVariable("id") long id, RedirectAttributes redirect) {
        staff(id);
        redirect.addFlashAttribute("issued", users.resetStaffPassword(id));
        redirect.addFlashAttribute("notice", "Parola sıfırlandı.");
        return "redirect:/calisanlar";
    }

    /**
     * Bu dükkânın çalışanı; değilse 404 (sahip kendini ya da başka bir sahibi yönetemez,
     * başka dükkânın hesabı zaten görülemez).
     */
    private AppUser staff(long id) {
        AppUser user = users.get(id);
        if (user.getRole() != Role.STAFF) {
            throw new app.shop.common.NotFoundException();
        }
        return user;
    }

}
