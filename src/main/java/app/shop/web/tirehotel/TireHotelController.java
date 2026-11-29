package app.shop.web.tirehotel;

import app.shop.auth.AppUserPrincipal;
import app.shop.common.NotFoundException;
import app.shop.tirehotel.ShelfCodes;
import app.shop.tirehotel.StorageStatus;
import app.shop.tirehotel.TireStorage;
import app.shop.tirehotel.TireStorageService;
import app.shop.web.Htmx;

import jakarta.servlet.http.HttpServletRequest;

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
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Lastik oteli: liste ve arama, emanet sayfası, etiket, etiketteki QR adresi, düzenleme ve
 * teslim. Dükkân sahibi de çalışan da hepsini yapabilir.
 */
@Controller
@RequestMapping("/lastik-oteli")
class TireHotelController {

    /** Adresteki sekme değeri: teslim edilenler. */
    static final String RETURNED_TAB = "teslim";

    private final TireStorageService storages;
    private final StorageViews views;

    TireHotelController(TireStorageService storages, StorageViews views) {
        this.storages = storages;
        this.views = views;
    }

    /** Raftaki ya da teslim edilen takımlar; plaka, müşteri adı ya da raf koduyla aranır. */
    @GetMapping
    String list(@RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "sekme", required = false) String tab, HttpServletRequest request, Model model) {
        boolean returned = RETURNED_TAB.equals(tab);
        model.addAttribute("q", query);
        model.addAttribute("returnedTab", returned);
        model.addAttribute("page", views.search(returned ? StorageStatus.RETURNED : StorageStatus.STORED, query));
        return Htmx.wantsFragment(request) ? "lastik-oteli/liste :: sonuclar" : "lastik-oteli/liste";
    }

    @GetMapping("/{id:\\d+}")
    String detail(@PathVariable("id") long id, Model model) {
        model.addAttribute("storage", views.detail(id));
        return "lastik-oteli/ayrinti";
    }

    /**
     * Etiketteki QR'ın açtığı adres. Giriş ister; kayıt bu dükkânın değilse ya da kimlik
     * hiç yoksa 404 döner (kaydın başka dükkânda var olduğu belli edilmez).
     */
    @GetMapping("/e/{token}")
    String byLabel(@PathVariable("token") String token) {
        TireStorage storage = storages.findByLabelToken(token).orElseThrow(NotFoundException::new);
        return "redirect:/lastik-oteli/" + storage.getId();
    }

    /** Yazdırmaya uygun etiket: büyük raf kodu, plaka, müşteri, ebat, adet, tarih, emanet no ve QR. */
    @GetMapping("/{id:\\d+}/etiket")
    String label(@PathVariable("id") long id, Model model) {
        StorageViews.Detail storage = views.detail(id);
        String url = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/lastik-oteli/e/{token}")
                .buildAndExpand(storage.labelToken())
                .toUriString();
        model.addAttribute("storage", storage);
        model.addAttribute("labelUrl", url);
        model.addAttribute("qrSvg", QrSvg.render(url, "Emanet " + storage.storageNo() + " QR kodu"));
        return "lastik-oteli/etiket";
    }

    @GetMapping("/{id:\\d+}/duzenle")
    String editForm(@PathVariable("id") long id, Model model, RedirectAttributes redirect) {
        TireStorage storage = storages.get(id);
        if (storage.isReturned()) {
            return refuseReturned(id, redirect);
        }
        return showEdit(storage, StorageForm.from(storage), model);
    }

    /** Rafta duran takımın bilgilerini düzeltir; müşteri, araç ve etiket değişmez. */
    @PostMapping("/{id:\\d+}")
    String update(@PathVariable("id") long id, @ModelAttribute("form") StorageForm form, BindingResult errors,
            Model model, RedirectAttributes redirect) {
        // Önce kayıt: başka dükkânın kaydı için doğrulama iletisi değil 404 dönsün.
        TireStorage storage = storages.get(id);
        if (storage.isReturned()) {
            return refuseReturned(id, redirect);
        }
        if (errors.hasErrors()) {
            // Bağlama hatası: alanlardan biri okunamadı (elle bozulmuş ya da eksik gelen form).
            errors.reject("form.malformed", "Form okunamadı. Sayfayı yenileyip yeniden deneyin.");
        }
        form.validateDetails(errors);
        if (errors.hasErrors()) {
            return showEdit(storage, form, model);
        }
        String oldShelf = storage.getShelfCode();
        try {
            storages.update(id, form.toData());
        } catch (IllegalStateException returnedMeanwhile) {
            // Bu arada teslim edildi.
            return refuseReturned(id, redirect);
        }
        String newShelf = form.toData().shelfCode();
        redirect.addFlashAttribute("notice", newShelf.equals(oldShelf) ? "Emanet güncellendi."
                : "Emanet güncellendi. Raf kodu değişti; etiketi yeniden yazdırıp takıma yapıştırın.");
        return "redirect:/lastik-oteli/" + id;
    }

    @GetMapping("/{id:\\d+}/teslim")
    String checkOutForm(@PathVariable("id") long id, Model model, RedirectAttributes redirect) {
        StorageViews.Detail storage = views.detail(id);
        if (storage.returned()) {
            redirect.addFlashAttribute("warning", "Bu emanet zaten teslim edilmiş.");
            return "redirect:/lastik-oteli/" + id;
        }
        model.addAttribute("storage", storage);
        return "lastik-oteli/teslim";
    }

    /** Teslim kalıcıdır; tekrar gönderilirse ikinci kez işlenmez. */
    @PostMapping("/{id:\\d+}/teslim")
    String checkOut(@PathVariable("id") long id, @AuthenticationPrincipal AppUserPrincipal user,
            RedirectAttributes redirect) {
        boolean returned = storages.checkOut(id, user.id());
        if (returned) {
            redirect.addFlashAttribute("notice", "Emanet teslim edildi.");
        } else {
            redirect.addFlashAttribute("warning", "Bu emanet zaten teslim edilmiş.");
        }
        return "redirect:/lastik-oteli/" + id;
    }

    /** Raf kodu yazılırken: o rafta başka takım duruyorsa uyarır (kaydı engellemez). */
    @GetMapping("/denetim/raf")
    String shelfHint(@RequestParam(name = "shelfCode", required = false) String shelfCode,
            @RequestParam(name = "except", required = false) Long exceptId, Model model) {
        model.addAttribute("shelfMates", ShelfCodes.normalize(shelfCode)
                .map(code -> views.storedOnShelf(code, exceptId))
                .orElse(java.util.List.of()));
        return "lastik-oteli/alanlar :: raf-uyarisi";
    }

    private String showEdit(TireStorage storage, StorageForm form, Model model) {
        model.addAttribute("storage", views.detail(storage));
        model.addAttribute("form", form);
        model.addAttribute("shelfMates", ShelfCodes.normalize(form.getShelfCode())
                .map(code -> views.storedOnShelf(code, storage.getId()))
                .orElse(java.util.List.of()));
        return "lastik-oteli/duzenle";
    }

    private static String refuseReturned(long id, RedirectAttributes redirect) {
        redirect.addFlashAttribute("warning", "Teslim edilen emanet değiştirilemez.");
        return "redirect:/lastik-oteli/" + id;
    }

}
