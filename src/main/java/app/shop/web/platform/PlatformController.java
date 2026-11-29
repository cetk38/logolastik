package app.shop.web.platform;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import app.shop.auth.Role;
import app.shop.common.NotFoundException;
import app.shop.tenant.Tenant;
import app.shop.tenant.TenantService;
import app.shop.tenant.TenantStatus;
import app.shop.user.AppUser;
import app.shop.user.UserService;
import app.shop.web.PhoneTaken;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.validation.BindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Platform yönetimi (yalnızca platform yöneticisi; yetki adres kuralında ve burada): dükkân listesi,
 * yeni dükkân ve sahibi, abonelik tarihi, askıya alma, sahibin parolasını sıfırlama.
 * Platform yöneticisi dükkânların iş verisini görmez; burada yalnızca dükkân ve hesap bilgisi var.
 */
@Controller
@RequestMapping("/yonetim")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
class PlatformController {

    private final TenantService tenants;
    private final UserService users;
    private final ShopOnboarding onboarding;

    PlatformController(TenantService tenants, UserService users, ShopOnboarding onboarding) {
        this.tenants = tenants;
        this.users = users;
        this.onboarding = onboarding;
    }

    @GetMapping
    String list(Model model) {
        LocalDate today = TenantService.today();
        Map<Long, Instant> lastLogins = users.lastLoginPerShop();
        List<Row> rows = tenants.listAll().stream()
                .map(tenant -> new Row(tenant.getId(), tenant.getName(), tenant.getCity(),
                        tenant.getSubscriptionEndsOn(), tenant.getStatus() == TenantStatus.SUSPENDED,
                        tenant.isReadOnly(today), lastLogins.get(tenant.getId())))
                .toList();
        model.addAttribute("rows", rows);
        return "yonetim/index";
    }

    @GetMapping("/dukkanlar/yeni")
    String newForm(Model model) {
        ShopForm form = new ShopForm();
        form.setSubscriptionEndsOn(TenantService.today().plusYears(1).toString());
        model.addAttribute("form", form);
        return "yonetim/yeni";
    }

    @PostMapping("/dukkanlar")
    String create(@ModelAttribute("form") ShopForm form, BindingResult errors, RedirectAttributes redirect) {
        form.validate(errors);
        if (!errors.hasErrors()) {
            try {
                ShopOnboarding.Opened opened = onboarding.open(form.getName(), form.phoneValue(), form.getCity(),
                        form.subscriptionEndsOnValue(), form.getOwnerName(), form.ownerPhoneValue());
                redirect.addFlashAttribute("issued", opened.owner());
                redirect.addFlashAttribute("notice", "Dükkân ve sahibi açıldı.");
                return "redirect:/yonetim/dukkanlar/" + opened.tenantId();
            } catch (DataIntegrityViolationException ex) {
                if (!PhoneTaken.is(ex)) {
                    throw ex;
                }
                errors.rejectValue("ownerPhone", "taken", PhoneTaken.MESSAGE);
            }
        }
        return "yonetim/yeni";
    }

    @GetMapping("/dukkanlar/{id:\\d+}")
    String detail(@PathVariable("id") long id, Model model) {
        Tenant tenant = tenants.get(id);
        model.addAttribute("tenant", tenant);
        model.addAttribute("readOnly", tenant.isReadOnly(TenantService.today()));
        model.addAttribute("users", users.listForShop(id));
        return "yonetim/dukkan";
    }

    /** Abonelik bitiş günü (dahil). Geçmiş bir gün seçilirse dükkân hemen salt okunur olur. */
    @PostMapping("/dukkanlar/{id:\\d+}/abonelik")
    String changeSubscription(@PathVariable("id") long id,
            @RequestParam(name = "subscriptionEndsOn", required = false) String date, RedirectAttributes redirect) {
        tenants.get(id);
        LocalDate endsOn = ShopForm.date(date).orElse(null);
        if (endsOn == null) {
            redirect.addFlashAttribute("warning", "Abonelik bitiş tarihini seçin; tarih değiştirilmedi.");
        } else {
            tenants.changeSubscriptionEnd(id, endsOn);
            redirect.addFlashAttribute("notice", "Abonelik bitiş tarihi değiştirildi.");
        }
        return "redirect:/yonetim/dukkanlar/" + id;
    }

    @PostMapping("/dukkanlar/{id:\\d+}/askiya-al")
    String suspend(@PathVariable("id") long id, RedirectAttributes redirect) {
        tenants.setStatus(id, TenantStatus.SUSPENDED);
        redirect.addFlashAttribute("notice", "Dükkân askıya alındı; kullanıcıları yalnızca görüntüleyebilir.");
        return "redirect:/yonetim/dukkanlar/" + id;
    }

    @PostMapping("/dukkanlar/{id:\\d+}/etkinlestir")
    String activate(@PathVariable("id") long id, RedirectAttributes redirect) {
        tenants.setStatus(id, TenantStatus.ACTIVE);
        redirect.addFlashAttribute("notice", "Dükkân yeniden etkinleştirildi.");
        return "redirect:/yonetim/dukkanlar/" + id;
    }

    /** Dükkân sahibinin parolasını sıfırlar; geçici parola bir kez gösterilir. */
    @PostMapping("/dukkanlar/{id:\\d+}/kullanicilar/{userId:\\d+}/parola")
    String resetOwnerPassword(@PathVariable("id") long id, @PathVariable("userId") long userId,
            RedirectAttributes redirect) {
        AppUser user = users.get(userId);
        if (user.getTenantId() == null || user.getTenantId() != id || user.getRole() != Role.OWNER) {
            throw new NotFoundException();
        }
        redirect.addFlashAttribute("issued", users.resetOwnerPassword(userId));
        redirect.addFlashAttribute("notice", "Sahibin parolası sıfırlandı.");
        return "redirect:/yonetim/dukkanlar/" + id;
    }

    /** Listedeki bir dükkân. */
    public record Row(long id, String name, String city, LocalDate subscriptionEndsOn, boolean suspended,
            boolean readOnly, Instant lastLoginAt) {
    }

}
