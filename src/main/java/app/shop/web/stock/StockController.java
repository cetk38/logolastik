package app.shop.web.stock;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import app.shop.auth.AppUserPrincipal;
import app.shop.auth.Role;
import app.shop.common.NotFoundException;
import app.shop.product.Product;
import app.shop.product.ProductKind;
import app.shop.product.ProductService;
import app.shop.product.StockMovement;
import app.shop.product.StockService;
import app.shop.tire.Season;
import app.shop.tire.TireService;
import app.shop.user.AppUser;
import app.shop.user.AppUserRepository;
import app.shop.web.Htmx;

import jakarta.servlet.http.HttpServletRequest;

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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Stok ekranları.
 *
 * <p>Yetki sunucuda denetlenir: ürün açma, düzenleme ve düzeltme yalnızca dükkân
 * sahibinindir; çalışan stok girişi yapar ama alış fiyatını göremez ve giremez. Şablonlara
 * ürün varlığı değil {@link ProductView} verilir; alış fiyatı çalışanın modeline hiç girmez.
 *
 * <p>Stok girişi ve yeni ürün formları bir istek kimliği taşır: aynı form iki kez
 * gönderilirse (çift dokunuş, yanıtı kaybolan isteğin yenilenmesi) kayıt bir kez yazılır.
 */
@Controller
@RequestMapping("/stok")
class StockController {

    private static final String OWNER_ONLY = "hasRole('OWNER')";
    private static final String DUPLICATE_NOTICE = "Bu kayıt zaten yapılmıştı; ikinci kez işlenmedi.";

    /** Ürün sayfasında gösterilen en çok hareket sayısı. */
    static final int HISTORY_SIZE = 50;

    private final StockCatalog catalog;
    private final ProductService products;
    private final TireService tires;
    private final StockService stock;
    private final AppUserRepository users;

    StockController(StockCatalog catalog, ProductService products, TireService tires, StockService stock,
            AppUserRepository users) {
        this.catalog = catalog;
        this.products = products;
        this.tires = tires;
        this.stock = stock;
        this.users = users;
    }

    @GetMapping
    String list(@RequestParam(name = "q", required = false) String text,
            @RequestParam(name = "tur", required = false) String kind,
            @RequestParam(name = "mevsim", required = false) String season,
            @RequestParam(name = "azalan", required = false) String lowOnly,
            @RequestParam(name = "pasif", required = false) String includeInactive,
            @AuthenticationPrincipal AppUserPrincipal user, HttpServletRequest request, Model model) {
        boolean owner = isOwner(user);
        ProductKind kindFilter = enumOf(ProductKind.class, kind);
        Season seasonFilter = enumOf(Season.class, season);
        boolean low = lowOnly != null;
        // Pasif ürünleri yalnızca dükkân sahibi görebilir.
        boolean inactive = owner && includeInactive != null;

        model.addAttribute("q", text);
        model.addAttribute("kind", kindFilter);
        model.addAttribute("season", seasonFilter);
        model.addAttribute("low", low);
        model.addAttribute("inactive", inactive);
        model.addAttribute("owner", owner);
        model.addAttribute("result", catalog.search(
                new StockCatalog.Criteria(StockQuery.parse(text), kindFilter, seasonFilter, low, inactive)));
        return Htmx.wantsFragment(request) ? "stok/liste :: sonuclar" : "stok/liste";
    }

    @GetMapping("/yeni")
    @PreAuthorize(OWNER_ONLY)
    String newForm(Model model) {
        ProductForm form = new ProductForm();
        form.setRequestId(UUID.randomUUID().toString());
        model.addAttribute("form", form);
        return "stok/form";
    }

    @PostMapping
    @PreAuthorize(OWNER_ONLY)
    String create(@ModelAttribute("form") ProductForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, RedirectAttributes redirect) {
        form.validate(errors, true);
        if (errors.hasErrors()) {
            return "stok/form";
        }
        UUID requestId = form.requestIdValue();
        StockCatalog.Created created;
        try {
            created = catalog.create(form.toProductData(), form.toTireData().orElse(null),
                    form.openingQuantityValue(), user.id(), requestId);
        } catch (DataIntegrityViolationException ex) {
            // Aynı anda gelen eş istek: ilki kaydı açtı, bu istek benzersizlik kuralına takıldı.
            long existing = catalog.findCreated(requestId).orElseThrow(() -> ex);
            created = new StockCatalog.Created(existing, true);
        }
        redirect.addFlashAttribute("notice", created.duplicate() ? DUPLICATE_NOTICE : "Ürün kaydedildi.");
        return "redirect:/stok/" + created.productId();
    }

    @GetMapping("/{id:\\d+}")
    String detail(@PathVariable("id") long id, @AuthenticationPrincipal AppUserPrincipal user, Model model) {
        Product product = products.get(id);
        boolean owner = isOwner(user);
        model.addAttribute("product", ProductView.of(product, owner));
        model.addAttribute("tire", tires.find(id).orElse(null));
        model.addAttribute("owner", owner);
        if (product.tracksStock()) {
            List<StockMovement> movements = stock.history(id, HISTORY_SIZE);
            Map<Long, String> names = userNames(movements);
            model.addAttribute("movements", movements.stream()
                    .map(movement -> MovementView.of(movement, names.get(movement.getCreatedBy()), owner))
                    .toList());
            model.addAttribute("historyLimited", movements.size() == HISTORY_SIZE);
        }
        return "stok/ayrinti";
    }

    @GetMapping("/{id:\\d+}/duzenle")
    @PreAuthorize(OWNER_ONLY)
    String editForm(@PathVariable("id") long id, Model model) {
        Product product = products.get(id);
        model.addAttribute("product", ProductView.of(product, true));
        model.addAttribute("form", ProductForm.from(product, tires.find(id).orElse(null)));
        return "stok/form";
    }

    @PostMapping("/{id:\\d+}")
    @PreAuthorize(OWNER_ONLY)
    String update(@PathVariable("id") long id, @ModelAttribute("form") ProductForm form, BindingResult errors,
            Model model, RedirectAttributes redirect) {
        Product product = products.get(id);
        // Tür sonradan değişmez; istekten gelen değere bakılmaz.
        form.setKind(product.getKind());
        form.validate(errors, false);
        if (errors.hasErrors()) {
            model.addAttribute("product", ProductView.of(product, true));
            return "stok/form";
        }
        catalog.update(id, form.toProductData(), form.toTireData().orElse(null), form.isActive());
        redirect.addFlashAttribute("notice", "Ürün güncellendi.");
        return "redirect:/stok/" + id;
    }

    @GetMapping("/{id:\\d+}/giris")
    String entryForm(@PathVariable("id") long id, @AuthenticationPrincipal AppUserPrincipal user, Model model) {
        boolean owner = isOwner(user);
        StockEntryForm form = new StockEntryForm();
        form.setRequestId(UUID.randomUUID().toString());
        model.addAttribute("product", ProductView.of(stockTracked(id), owner));
        model.addAttribute("owner", owner);
        model.addAttribute("form", form);
        return "stok/giris";
    }

    @PostMapping("/{id:\\d+}/giris")
    String entry(@PathVariable("id") long id, @ModelAttribute("form") StockEntryForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, Model model, RedirectAttributes redirect) {
        Product product = stockTracked(id);
        boolean owner = isOwner(user);
        if (!owner) {
            // Çalışanın gönderdiği alış fiyatı yok sayılır; hata sayfasına da geri yazılmaz.
            form.setUnitCost(null);
        }
        form.validate(errors, owner);
        if (errors.hasErrors()) {
            model.addAttribute("product", ProductView.of(product, owner));
            model.addAttribute("owner", owner);
            return "stok/giris";
        }
        boolean recorded = stock.receive(id, form.quantityValue(), form.unitCostValue(owner), form.getNote(),
                user.id(), form.requestIdValue());
        redirect.addFlashAttribute("notice", recorded
                ? "Stok girişi kaydedildi: +" + form.quantityValue() + " adet."
                : DUPLICATE_NOTICE);
        return "redirect:/stok/" + id;
    }

    @GetMapping("/{id:\\d+}/duzeltme")
    @PreAuthorize(OWNER_ONLY)
    String adjustmentForm(@PathVariable("id") long id, Model model) {
        model.addAttribute("product", ProductView.of(stockTracked(id), true));
        model.addAttribute("form", new StockAdjustmentForm());
        return "stok/duzeltme";
    }

    /** Düzeltme stoğu hedef adede getirir; tekrar gönderilirse fark sıfır çıkar ve hareket yazılmaz. */
    @PostMapping("/{id:\\d+}/duzeltme")
    @PreAuthorize(OWNER_ONLY)
    String adjust(@PathVariable("id") long id, @ModelAttribute("form") StockAdjustmentForm form,
            BindingResult errors, @AuthenticationPrincipal AppUserPrincipal user, Model model,
            RedirectAttributes redirect) {
        Product product = stockTracked(id);
        form.validate(errors);
        if (errors.hasErrors()) {
            model.addAttribute("product", ProductView.of(product, true));
            return "stok/duzeltme";
        }
        int difference = stock.adjustTo(id, form.countedQuantityValue(), form.getReason(), user.id());
        redirect.addFlashAttribute("notice", difference == 0
                ? "Stok zaten " + form.countedQuantityValue() + " adet; değişiklik yapılmadı."
                : "Stok düzeltildi: " + (difference > 0 ? "+" : "") + difference + " adet.");
        return "redirect:/stok/" + id;
    }

    /** Stok tutulan ürün; hizmetse stok ekranı yoktur (404). */
    private Product stockTracked(long id) {
        Product product = products.get(id);
        if (!product.tracksStock()) {
            throw new NotFoundException();
        }
        return product;
    }

    private Map<Long, String> userNames(List<StockMovement> movements) {
        List<Long> ids = movements.stream().map(StockMovement::getCreatedBy).distinct().toList();
        return users.findAllById(ids).stream().collect(Collectors.toMap(AppUser::getId, AppUser::getFullName));
    }

    private static boolean isOwner(AppUserPrincipal user) {
        return user.role() == Role.OWNER;
    }

    /** Adres parametresindeki süzgeç değeri; tanınmayan değer yok sayılır. */
    private static <E extends Enum<E>> E enumOf(Class<E> type, String value) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

}
