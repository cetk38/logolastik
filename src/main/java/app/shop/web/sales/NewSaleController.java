package app.shop.web.sales;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import app.shop.auth.AppUserPrincipal;
import app.shop.common.Money;
import app.shop.common.PhoneNumbers;
import app.shop.customer.Customer;
import app.shop.customer.CustomerData;
import app.shop.customer.CustomerService;
import app.shop.customer.CustomerType;
import app.shop.payment.PaymentMethod;
import app.shop.product.Product;
import app.shop.product.ProductService;
import app.shop.sale.NewSale;
import app.shop.sale.SaleCalculator;
import app.shop.sale.SalePayment;
import app.shop.sale.SaleService;
import app.shop.vehicle.Plate;
import app.shop.vehicle.PlateAlreadyRegisteredException;
import app.shop.vehicle.VehicleData;
import app.shop.web.Htmx;
import app.shop.web.customers.CustomerPicker;
import app.shop.web.customers.PickerConfig;
import app.shop.web.sales.NewSaleForm.PaymentChoice;
import app.shop.web.stock.StockCatalog;
import app.shop.web.stock.StockQuery;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Yeni satış ekranı. Sepet formun içinde taşınır: ürün ekleme, artı, eksi ve müşteri seçimi
 * formu sunucuya gönderir ({@code /satis/yeni/guncelle}), form değiştirilip yeniden çizilir
 * ve veritabanına bir şey yazılmaz. Yalnızca "Kaydet" ({@code POST /satis}) satışı yazar.
 *
 * <p>Müşteri ve araç seçimi ortak parçadır ({@link CustomerPicker}, {@code fragments/musteri-secimi}).
 *
 * <p>Dükkân sahibi de çalışan da satış yapabilir ve satır fiyatını değiştirebilir.
 */
@Controller
class NewSaleController {

    private static final String VIEW = "satis/yeni";
    private static final int MAX_HITS = 20;

    /** Müşteri seçim parçasının bu forma bağlanışı; satışta araç zorunlu değildir. */
    private static final PickerConfig PICKER = new PickerConfig("satis-formu", "/satis/yeni/guncelle",
            "/satis/yeni/musteriler", false);

    private final SaleDrafts drafts;
    private final SaleCheckout checkout;
    private final SaleService sales;
    private final ProductService products;
    private final CustomerService customers;
    private final CustomerPicker picker;
    private final StockCatalog catalog;

    NewSaleController(SaleDrafts drafts, SaleCheckout checkout, SaleService sales, ProductService products,
            CustomerService customers, CustomerPicker picker, StockCatalog catalog) {
        this.drafts = drafts;
        this.checkout = checkout;
        this.sales = sales;
        this.products = products;
        this.customers = customers;
        this.picker = picker;
        this.catalog = catalog;
    }

    /**
     * Boş satış formu. Başka bir ekrandan müşteri ya da araç seçili açılabilir:
     * {@code ?arac={id}} aracı ve sahibini, {@code ?musteri={id}} müşteriyi araçsız seçer
     * (ör. lastik otelinde "bu teslimle satış başlat").
     *
     * @throws app.shop.common.NotFoundException araç ya da müşteri yoksa ya da başka dükkâna aitse
     */
    @GetMapping("/satis/yeni")
    String newSale(@RequestParam(name = "arac", required = false) Long vehicleId,
            @RequestParam(name = "musteri", required = false) Long customerId, Model model) {
        NewSaleForm form = newForm();
        if (vehicleId != null) {
            picker.apply(form, "vehicle:" + vehicleId, model);
        } else if (customerId != null) {
            picker.apply(form, "customer:" + customerId, model);
        }
        return fullPage(form, model);
    }

    /** Sepeti değiştiren düğmeler ve alanlar. Veritabanına yazmaz; formu yeniden çizer. */
    @PostMapping("/satis/yeni/guncelle")
    String update(@ModelAttribute("form") NewSaleForm form, BindingResult errors,
            @RequestParam(name = "op", required = false) String op, HttpServletRequest request, Model model) {
        form.dropEmptyLines();
        if (!picker.apply(form, op, model)) {
            apply(form, op, errors, model);
        }
        keepSearchResults(form, model);
        prepare(form, model);
        return Htmx.wantsFragment(request) ? VIEW + " :: form" : VIEW;
    }

    /** Müşteri kutusuna yazdıkça: plaka, ad ya da telefonla eşleşen müşteri ve araçlar. */
    @GetMapping("/satis/yeni/musteriler")
    String customerHits(@RequestParam(name = "customerQuery", required = false) String query,
            HttpServletRequest request, Model model) {
        model.addAttribute("customerHits", picker.search(query));
        model.addAttribute("customerSearched", query != null);
        if (Htmx.wantsFragment(request)) {
            model.addAttribute("picker", PICKER);
            return "fragments/musteri-secimi :: musteri-sonuclari";
        }
        // htmx olmadan (ör. adres elle açıldı): sonuçlarla birlikte boş satış formu.
        NewSaleForm form = newForm();
        form.setCustomerQuery(query);
        return fullPage(form, model);
    }

    /** Ürün kutusuna yazdıkça: ebat, marka ya da adla eşleşen ürün ve hizmetler. */
    @GetMapping("/satis/yeni/urunler")
    String productHits(@RequestParam(name = "productQuery", required = false) String query,
            HttpServletRequest request, Model model) {
        model.addAttribute("productHits", searchProducts(query));
        model.addAttribute("productSearched", query != null);
        if (Htmx.wantsFragment(request)) {
            return VIEW + " :: urun-sonuclari";
        }
        NewSaleForm form = newForm();
        form.setProductQuery(query);
        return fullPage(form, model);
    }

    private static NewSaleForm newForm() {
        NewSaleForm form = new NewSaleForm();
        form.setRequestId(UUID.randomUUID().toString());
        return form;
    }

    private String fullPage(NewSaleForm form, Model model) {
        model.addAttribute("form", form);
        prepare(form, model);
        return VIEW;
    }

    /** Ekranın hesaplanan hâli: sepet, seçili müşteri ve müşteri seçim parçasının ayarı. */
    private void prepare(NewSaleForm form, Model model) {
        model.addAttribute("draft", drafts.view(form));
        model.addAttribute("chosen", picker.chosen(form));
        model.addAttribute("picker", PICKER);
    }

    /**
     * Form yeniden çizilince arama kutusundaki metnin sonuçları da yeniden gösterilir.
     * Yoksa arama kutusunda Enter'a ("Ara") basmak formu yeniden hesaplar ve sonuçlar kaybolur.
     */
    private void keepSearchResults(NewSaleForm form, Model model) {
        picker.keepSearchResults(form, model);
        if (form.getProductQuery() != null && !model.containsAttribute("productHits")) {
            model.addAttribute("productHits", searchProducts(form.getProductQuery()));
            model.addAttribute("productSearched", true);
        }
    }

    @PostMapping("/satis")
    String save(@ModelAttribute("form") NewSaleForm form, BindingResult errors,
            @AuthenticationPrincipal AppUserPrincipal user, Model model, RedirectAttributes redirect) {
        form.dropEmptyLines();
        if (errors.hasErrors()) {
            // Bağlama hatası: gizli alanlardan biri okunamadı (elle bozulmuş ya da eksik gelen form).
            errors.reject("form.malformed", "Form okunamadı. Sayfayı yenileyip satışı yeniden girin.");
        }
        SalePayment payment = validate(form, errors);
        if (!errors.hasErrors()) {
            UUID requestId = form.requestIdValue();
            try {
                SaleService.Created created = register(form, payment, requestId, user.id());
                redirect.addFlashAttribute("notice", created.duplicate()
                        ? "Bu satış zaten kaydedilmişti; ikinci kez işlenmedi."
                        : "Satış kaydedildi.");
                return "redirect:/satislar/" + created.saleId();
            } catch (PlateAlreadyRegisteredException ex) {
                // Aynı form aynı anda iki kez geldiyse ilki müşteriyi, aracı ve satışı açmıştır.
                Optional<Long> first = sales.findByRequestId(requestId);
                if (first.isPresent()) {
                    redirect.addFlashAttribute("notice", "Bu satış zaten kaydedilmişti; ikinci kez işlenmedi.");
                    return "redirect:/satislar/" + first.get();
                }
                Customer owner = customers.get(ex.existing().getCustomerId());
                errors.rejectValue("newPlate", "taken", "Bu plaka kayıtlı: %s (%s). Yeni müşteri yerine o kaydı seçin."
                        .formatted(Plate.format(ex.existing().getPlate()), owner.getFullName()));
            } catch (PlateTakenMeanwhileException ex) {
                errors.rejectValue("newPlate", "taken",
                        "Bu plaka az önce başka bir araca kaydedildi. Müşteri kutusunda plakayı arayıp o kaydı seçin.");
            }
        }
        prepare(form, model);
        return VIEW;
    }

    private SaleService.Created register(NewSaleForm form, SalePayment payment, UUID requestId, long actorId) {
        List<NewSale.Line> lines = form.getLines().stream()
                .map(line -> new NewSale.Line(line.getProductId(), line.quantityValue().orElseThrow(),
                        Money.parse(line.getUnitPrice()).orElseThrow()))
                .toList();
        SaleCheckout.NewCustomer newCustomer = null;
        if (form.isNewCustomer()) {
            String phone = form.getNewCustomerPhone() == null ? null
                    : PhoneNumbers.normalize(form.getNewCustomerPhone()).orElseThrow();
            VehicleData vehicle = form.getNewPlate() == null ? null
                    : new VehicleData(Plate.normalize(form.getNewPlate()).orElseThrow(), null, null, null);
            newCustomer = new SaleCheckout.NewCustomer(
                    new CustomerData(form.getNewCustomerName(), phone, CustomerType.INDIVIDUAL, null, null), vehicle);
        }
        SaleCheckout.Checkout request = new SaleCheckout.Checkout(form.getCustomerId(), form.getVehicleId(),
                newCustomer, lines, payment, form.getNote(), requestId);
        try {
            return checkout.register(request, actorId);
        } catch (DataIntegrityViolationException ex) {
            // Aynı anda gelen eş istek: ilki satışı yazdı, bu istek benzersizlik kuralına takıldı.
            Optional<Long> existing = sales.findByRequestId(requestId);
            if (existing.isPresent()) {
                return new SaleService.Created(existing.get(), true);
            }
            // Başka bir form aynı anda aynı plakayla yeni araç açtı (ön denetimden kaçan yarış).
            String cause = ex.getMostSpecificCause().getMessage();
            if (cause != null && cause.contains(PLATE_UNIQUE_CONSTRAINT)) {
                throw new PlateTakenMeanwhileException();
            }
            throw ex;
        }
    }

    /** Araç plakasının veritabanındaki benzersizlik kuralı (V3). */
    private static final String PLATE_UNIQUE_CONSTRAINT = "vehicle_tenant_plate_key";

    private static final class PlateTakenMeanwhileException extends RuntimeException {
    }

    /**
     * Formu denetler ve hataları Türkçe iletilerle yazar.
     *
     * @return ödeme biçimi; hata varsa {@code null} olabilir
     */
    private SalePayment validate(NewSaleForm form, BindingResult errors) {
        List<NewSaleForm.Line> lines = form.getLines();
        if (lines.isEmpty()) {
            errors.reject("lines.empty", "Satılan ürün ya da hizmet ekleyin.");
        } else if (lines.size() > NewSaleForm.MAX_LINES) {
            errors.reject("lines.tooMany", "Bir satışta en fazla " + NewSaleForm.MAX_LINES + " satır olabilir.");
        }

        List<SaleCalculator.Line> calculatorLines = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            NewSaleForm.Line line = lines.get(i);
            Product product = products.get(line.getProductId());
            Optional<Integer> quantity = line.quantityValue();
            Optional<BigDecimal> unitPrice = Money.parse(line.getUnitPrice());
            if (quantity.isEmpty()) {
                errors.rejectValue("lines[" + i + "].quantity", "invalid", "Adet 1 ile 10.000 arasında bir sayı olmalı");
            }
            if (unitPrice.isEmpty()) {
                errors.rejectValue("lines[" + i + "].unitPrice", "invalid", "Fiyatı rakamla yazın, ör. 3.250");
            }
            if (!product.isActive()) {
                errors.reject("product.inactive", inactiveMessage(product));
            }
            if (quantity.isPresent() && unitPrice.isPresent()) {
                calculatorLines.add(new SaleCalculator.Line(quantity.get(), unitPrice.get(), product.getVatRate()));
            }
        }

        BigDecimal total = null;
        if (!errors.hasErrors()) {
            try {
                total = SaleCalculator.totals(calculatorLines).totalGross();
            } catch (IllegalArgumentException tooLarge) {
                errors.reject("total.tooLarge", "Satış tutarı çok büyük. Adetleri ve fiyatları kontrol edin.");
            }
        }

        CustomerPicker.validateNewCustomer(form, errors);
        if (form.getNote() != null && form.getNote().length() > 500) {
            errors.rejectValue("note", "tooLong", "Not en fazla 500 karakter olabilir");
        }
        return validatePayment(form, total, errors);
    }

    private static SalePayment validatePayment(NewSaleForm form, BigDecimal total, BindingResult errors) {
        PaymentChoice choice = PaymentChoice.of(form.getPayment()).orElse(null);
        if (choice == null) {
            errors.rejectValue("payment", "required", "Ödeme biçimini seçin: Nakit, Kart, Havale ya da Veresiye");
            return null;
        }
        if (choice != PaymentChoice.CREDIT) {
            return new SalePayment.Paid(PaymentMethod.valueOf(choice.name()));
        }

        boolean hasCustomer = form.getCustomerId() != null || form.getVehicleId() != null || form.isNewCustomer();
        if (!hasCustomer) {
            errors.rejectValue("payment", "customerRequired",
                    "Veresiye satış için müşteri seçin ya da yeni müşteri girin");
        }
        BigDecimal paidNow = BigDecimal.ZERO.setScale(2);
        if (form.getPaidNow() != null) {
            Optional<BigDecimal> parsed = Money.parse(form.getPaidNow());
            if (parsed.isEmpty()) {
                errors.rejectValue("paidNow", "invalid", "Şimdi alınan tutarı rakamla yazın, ör. 1.000");
            } else if (total != null && parsed.get().compareTo(total) > 0) {
                errors.rejectValue("paidNow", "tooLarge", "Şimdi alınan tutar satış tutarından büyük olamaz");
            } else {
                paidNow = parsed.get();
            }
        }
        PaymentMethod method = null;
        if (paidNow.signum() > 0) {
            method = PaymentChoice.of(form.getPaidNowMethod())
                    .filter(value -> value != PaymentChoice.CREDIT)
                    .map(value -> PaymentMethod.valueOf(value.name()))
                    .orElse(null);
            if (method == null) {
                errors.rejectValue("paidNowMethod", "required", "Alınan tutarın yöntemini seçin: Nakit, Kart ya da Havale");
            }
        }
        return new SalePayment.Credit(paidNow, method);
    }

    // --- Sepet işlemleri ---

    /** Sepet düğmeleri; müşteri seçimi düğmelerini {@link CustomerPicker} uygular. */
    private void apply(NewSaleForm form, String op, BindingResult errors, Model model) {
        if (op == null) {
            return;
        }
        String[] parts = op.split(":", 2);
        String argument = parts.length > 1 ? parts[1] : null;
        switch (parts[0]) {
            case "add" -> number(argument).ifPresent(productId -> addProduct(form, productId, errors));
            case "inc" -> line(form, argument).ifPresent(line -> changeQuantity(line, 1));
            case "dec" -> line(form, argument).ifPresent(line -> changeQuantity(line, -1));
            case "remove" -> line(form, argument).ifPresent(form.getLines()::remove);
            case "search-product" -> {
                model.addAttribute("productHits", searchProducts(form.getProductQuery()));
                model.addAttribute("productSearched", true);
            }
            default -> {
                // "recalc" ve tanınmayan işlemler: yalnızca yeniden hesaplanır.
            }
        }
    }

    /**
     * Ürünü sepete ekler; zaten varsa adedini bir artırır. Fiyat ürün kartındaki satış fiyatıdır.
     * Satıştan kaldırılmış (pasif) ürün eklenmez.
     */
    private void addProduct(NewSaleForm form, long productId, BindingResult errors) {
        Product product = products.get(productId);
        if (!product.isActive()) {
            errors.reject("product.inactive", inactiveMessage(product));
            return;
        }
        Optional<NewSaleForm.Line> existing = form.getLines().stream()
                .filter(line -> product.getId().equals(line.getProductId()))
                .findFirst();
        if (existing.isPresent()) {
            changeQuantity(existing.get(), 1);
        } else if (form.getLines().size() < NewSaleForm.MAX_LINES) {
            form.getLines().add(new NewSaleForm.Line(product.getId(), Money.formatPlain(product.getSalePriceGross())));
        }
        form.setProductQuery(null);
    }

    private static void changeQuantity(NewSaleForm.Line line, int change) {
        int current = line.quantityValue().orElse(1);
        int next = Math.max(1, Math.min(NewSaleForm.MAX_QUANTITY, current + change));
        line.setQuantity(Integer.toString(next));
    }

    private static String inactiveMessage(Product product) {
        return "%s satıştan kaldırılmış (pasif). Satırı silin ya da ürünü Stok ekranından yeniden etkinleştirin."
                .formatted(product.getName());
    }

    private static Optional<Long> number(String text) {
        try {
            return text == null ? Optional.empty() : Optional.of(Long.parseLong(text));
        } catch (NumberFormatException ex) {
            return Optional.empty();
        }
    }

    private static Optional<NewSaleForm.Line> line(NewSaleForm form, String index) {
        return number(index)
                .filter(value -> value >= 0 && value < form.getLines().size())
                .map(value -> form.getLines().get(value.intValue()));
    }

    // --- Ürün araması ---

    private List<StockCatalog.Item> searchProducts(String query) {
        if (query == null) {
            return List.of();
        }
        return catalog.search(new StockCatalog.Criteria(StockQuery.parse(query), null, null, false, false))
                .items().stream().limit(MAX_HITS).toList();
    }

}
